package dev.antigravity.shared.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * Maps to `exa.cortex_pb.CortexStepStatus` (binary field 4 on `gemini_coder.Step`).
 */
@Serializable(with = CortexStepStatusSerializer::class)
public enum class CortexStepStatus(public val rawValue: Int) {
    UNSPECIFIED(0),
    PENDING(1),
    IN_PROGRESS(2),
    DONE(3),
    ERROR(4),
    CANCELLED(5),
    BLOCKED(7),
    WAITING(9);

    public val jsonName: String
        get() = when (this) {
            UNSPECIFIED -> "CORTEX_STEP_STATUS_UNSPECIFIED"
            PENDING -> "CORTEX_STEP_STATUS_PENDING"
            IN_PROGRESS -> "CORTEX_STEP_STATUS_IN_PROGRESS"
            DONE -> "CORTEX_STEP_STATUS_DONE"
            ERROR -> "CORTEX_STEP_STATUS_ERROR"
            CANCELLED -> "CORTEX_STEP_STATUS_CANCELLED"
            BLOCKED -> "CORTEX_STEP_STATUS_BLOCKED"
            WAITING -> "CORTEX_STEP_STATUS_WAITING"
        }

    public val displayBadgeText: String
        get() = when (this) {
            UNSPECIFIED -> "IDLE"
            PENDING -> "QUEUED"
            IN_PROGRESS -> "RUNNING"
            DONE -> "DONE"
            ERROR -> "ERROR"
            CANCELLED -> "STOPPED"
            BLOCKED -> "BLOCKED"
            WAITING -> "WAITING"
        }

    public companion object {
        public fun fromRaw(raw: Int): CortexStepStatus =
            entries.firstOrNull { it.rawValue == raw } ?: UNSPECIFIED

        public fun fromJsonName(jsonName: String): CortexStepStatus {
            entries.firstOrNull { it.jsonName == jsonName }?.let { return it }
            val upper = jsonName.trim().uppercase()
            return when {
                upper.contains("WAITING") || upper.contains("NEEDS_USER") ||
                    upper.contains("APPROVAL") || upper.contains("PAUSED") -> WAITING
                upper.contains("BLOCKED") -> BLOCKED
                upper.contains("RUNNING") || upper.contains("IN_PROGRESS") ||
                    upper.contains("GENERAT") || upper.contains("THINK") ||
                    upper.contains("PROCESS") || upper.contains("WORK") ||
                    upper.contains("ACTIVE") || upper.contains("BUSY") ||
                    upper.contains("STREAMING") || upper.contains("EXECUTING") -> IN_PROGRESS
                upper.contains("PENDING") || upper.contains("QUEUED") -> PENDING
                upper.contains("ERROR") || upper.contains("FAIL") -> ERROR
                upper.contains("CANCEL") || upper.contains("ABORT") ||
                    upper.contains("STOP") || upper.contains("INTERRUPT") ||
                    upper.contains("SKIP") -> CANCELLED
                upper.contains("DONE") || upper.contains("COMPLETE") ||
                    upper.contains("FINISH") -> DONE
                else -> UNSPECIFIED
            }
        }

        /**
         * Maps upstream numeric `CascadeRunStatus` enum values (verified against Antigravity
         * Browser `v2.42.0` `M.CascadeRunStatus`):
         * `0 = UNSPECIFIED`, `1 = IDLE`, `2 = RUNNING`, `3 = CANCELING`, `4 = BUSY`.
         */
        public fun fromCascadeRunStatusCode(code: Int): CortexStepStatus = when (code) {
            2, 4 -> IN_PROGRESS
            3 -> CANCELLED
            else -> UNSPECIFIED
        }
    }
}

public object CortexStepStatusSerializer : ResilientEnumSerializer<CortexStepStatus>(
    serialName = "dev.antigravity.shared.model.CortexStepStatus",
    entriesProvider = { CortexStepStatus.entries },
    fallbackProvider = { CortexStepStatus.UNSPECIFIED },
    extraMatcher = { raw -> CortexStepStatus.fromJsonName(raw) },
)

/**
 * Maps to `exa.cortex_pb.CortexStepType` (binary field 1 on `gemini_coder.Step`).
 */
@Serializable(with = CortexStepTypeSerializer::class)
public enum class CortexStepType(public val rawValue: Int) {
    UNSPECIFIED(0),
    CODE_ACTION(5),
    VIEW_FILE(8),
    LIST_DIRECTORY(9),
    USER_INPUT(14),
    PLANNER_RESPONSE(15),
    GENERATE_IMAGE(17),
    RUN_COMMAND(21),
    CHECKPOINT(23),
    COMMAND_STATUS(28),
    READ_URL_CONTENT(31),
    VIEW_CONTENT_CHUNK(32),
    SEARCH(33),
    WORKSPACE_API(47),
    TASK_BOUNDARY(81),
    NOTIFY_USER(82),
    CODE_ACKNOWLEDGEMENT(83),
    BROWSER_SUBAGENT(85),
    EPHEMERAL_MESSAGE(90),
    CONVERSATION_HISTORY(98),
    KNOWLEDGE_ARTIFACTS(99),
    SEND_COMMAND_INPUT(100),
    SUBAGENT_INVOCATION(130),
    DYNAMIC_WORKFLOW(131),
    SWARM_BOARD(132),
    MCP_TOOL_CALL(133),
    BACKGROUND_TASK(134),
    SIDE_QUESTION(135),
    ERROR_MESSAGE(136),
    GENERIC(137);

    public val jsonName: String
        get() = "CORTEX_STEP_TYPE_$name"

    public val isGroupableEvidenceStep: Boolean
        get() = when (this) {
            CODE_ACTION, VIEW_FILE, LIST_DIRECTORY, SEARCH, VIEW_CONTENT_CHUNK,
            RUN_COMMAND, READ_URL_CONTENT, BROWSER_SUBAGENT, MCP_TOOL_CALL, SUBAGENT_INVOCATION, GENERIC -> true
            else -> false
        }

    public companion object {
        public fun fromRaw(raw: Int): CortexStepType =
            entries.firstOrNull { it.rawValue == raw } ?: UNSPECIFIED
    }
}

public object CortexStepTypeSerializer : ResilientEnumSerializer<CortexStepType>(
    serialName = "dev.antigravity.shared.model.CortexStepType",
    entriesProvider = { CortexStepType.entries },
    fallbackProvider = { CortexStepType.UNSPECIFIED },
    extraMatcher = { raw ->
        CortexStepType.entries.firstOrNull { it.jsonName.equals(raw, ignoreCase = true) }
    },
)

@Serializable(with = TaskChecklistStatusSerializer::class)
public enum class TaskChecklistStatus {
    DONE,
    IN_PROGRESS,
    WAITING,
    PENDING,
}

public object TaskChecklistStatusSerializer : ResilientEnumSerializer<TaskChecklistStatus>(
    serialName = "dev.antigravity.shared.model.TaskChecklistStatus",
    entriesProvider = { TaskChecklistStatus.entries },
    fallbackProvider = { TaskChecklistStatus.PENDING },
)

/**
 * Status of an individual checklist item emitted by Antigravity `update_steps`.
 */
@Serializable(with = StepPlanStatusSerializer::class)
public enum class StepPlanStatus(public val wireValue: String) {
    DONE("done"),
    IN_PROGRESS("in_progress"),
    PENDING("pending"),
    SKIPPED("skipped"),
    FAILED("failed");

    public companion object {
        public fun fromWireValue(raw: String?): StepPlanStatus =
            when (raw?.trim()?.lowercase()?.replace('-', '_')) {
                "done", "completed", "complete" -> DONE
                "in_progress", "inprogress", "running", "active" -> IN_PROGRESS
                "skipped", "skip", "cancelled", "canceled" -> SKIPPED
                "failed", "fail", "error" -> FAILED
                else -> PENDING
            }
    }
}

public object StepPlanStatusSerializer : ResilientEnumSerializer<StepPlanStatus>(
    serialName = "dev.antigravity.shared.model.StepPlanStatus",
    entriesProvider = { StepPlanStatus.entries },
    fallbackProvider = { StepPlanStatus.PENDING },
    extraMatcher = { raw -> StepPlanStatus.fromWireValue(raw) },
)

@Serializable
public data class StepPlanItem(
    public val title: String,
    public val status: StepPlanStatus = StepPlanStatus.PENDING,
)

public enum class StepPlanOverallStatus {
    COMPLETED,
    IN_PROGRESS,
    FAILED,
    PENDING,
}

@Serializable
public data class StepPlanPayload(
    public val steps: List<StepPlanItem> = emptyList(),
) {
    public val totalCount: Int get() = steps.size
    public val completedCount: Int get() = steps.count { it.status == StepPlanStatus.DONE }
    public val isAllDone: Boolean get() = totalCount > 0 && completedCount == totalCount
    public val progressFraction: Double
        get() = if (totalCount <= 0) 0.0 else (completedCount.toDouble() / totalCount.toDouble()).coerceIn(0.0, 1.0)
    public val overallStatus: StepPlanOverallStatus
        get() {
            if (steps.isEmpty()) return StepPlanOverallStatus.PENDING
            if (steps.any { it.status == StepPlanStatus.FAILED }) return StepPlanOverallStatus.FAILED
            val hasInProgress = steps.any { it.status == StepPlanStatus.IN_PROGRESS }
            val hasPending = steps.any { it.status == StepPlanStatus.PENDING }
            if (!hasInProgress && !hasPending && completedCount > 0) return StepPlanOverallStatus.COMPLETED
            if (hasInProgress || completedCount > 0) return StepPlanOverallStatus.IN_PROGRESS
            return StepPlanOverallStatus.PENDING
        }

    public companion object {
        /**
         * Parses Antigravity `stepRenderInfo.markdown` checklist lines emitted under
         * `CLIENT_TRAJECTORY_VERBOSITY_PROD_UI` (where `generic.args.steps` is stripped):
         * `- [x] Done`, `- [>] In progress`, `- [ ] Pending`, `- [-] Skipped`, `- [!] Failed`.
         */
        public fun parseFromMarkdown(raw: String?): StepPlanPayload? {
            if (raw.isNullOrBlank()) return null
            val items = mutableListOf<StepPlanItem>()
            for (line in raw.lineSequence()) {
                val trimmed = line.trim()
                if (trimmed.length < 6) continue
                if (!trimmed.startsWith("- [") && !trimmed.startsWith("* [")) continue
                val closeIdx = trimmed.indexOf(']', startIndex = 3)
                if (closeIdx < 3 || closeIdx > 4) continue
                val marker = trimmed.substring(3, closeIdx)
                val status = when (marker) {
                    "x", "X" -> StepPlanStatus.DONE
                    ">", "~" -> StepPlanStatus.IN_PROGRESS
                    " ", "" -> StepPlanStatus.PENDING
                    "-" -> StepPlanStatus.SKIPPED
                    "!" -> StepPlanStatus.FAILED
                    else -> continue
                }
                val title = trimmed.substring(closeIdx + 1).trim()
                if (title.isNotEmpty()) {
                    items.add(StepPlanItem(title = title, status = status))
                }
            }
            return if (items.isEmpty()) null else StepPlanPayload(steps = items)
        }
    }
}

/**
 * Thumbs up / thumbs down sentiment rating for an assistant response step,
 * matching Antigravity Browser's `FeedbackKind` (`"positive"` / `"negative"`).
 */
@Serializable(with = MessageFeedbackKindSerializer::class)
public enum class MessageFeedbackKind(public val wireValue: String) {
    POSITIVE("positive"),
    NEGATIVE("negative");

    public companion object {
        public fun fromWireValue(raw: String?): MessageFeedbackKind? =
            when (raw?.trim()?.lowercase()) {
                "positive", "up", "thumbs_up", "good" -> POSITIVE
                "negative", "down", "thumbs_down", "bad" -> NEGATIVE
                else -> null
            }
    }
}

public object MessageFeedbackKindSerializer : ResilientEnumSerializer<MessageFeedbackKind>(
    serialName = "dev.antigravity.shared.model.MessageFeedbackKind",
    entriesProvider = { MessageFeedbackKind.entries },
    fallbackProvider = { MessageFeedbackKind.POSITIVE },
    extraMatcher = { raw -> MessageFeedbackKind.fromWireValue(raw) },
)

@Serializable
public data class TaskChecklistItem(
    public val id: String,
    public val title: String,
    public val status: TaskChecklistStatus,
    public val trailingBadge: String? = null,
)

@Serializable
public data class TaskBoundaryPayload(
    public val taskName: String,
    public val taskStatus: String,
    public val taskSummary: String,
    public val completedCount: Int = 4,
    public val totalCount: Int = 7,
    public val elapsedLabel: String = "2m 41s",
    public val checklist: List<TaskChecklistItem> = emptyList(),
) {
    public val progressFraction: Double
        get() = if (totalCount <= 0) 0.0 else (completedCount.toDouble() / totalCount.toDouble()).coerceIn(0.0, 1.0)
}

@Serializable
public data class PlannerResponsePayload(
    public val response: String,
    public val thinking: String? = null,
    public val thinkingDurationSeconds: Double? = null,
    public val messageId: String? = null,
    public val referencedFiles: List<String> = emptyList(),
)

public data class CommandOutputTailPreview(
    public val totalLines: Int,
    public val hiddenAboveCount: Int,
    public val tailLines: List<String>,
)

@Serializable
public data class RunCommandPayload(
    public val commandId: String,
    public val commandLine: String,
    public val proposedCommandLine: String? = null,
    public val cwd: String,
    public val exitCode: Int? = null,
    public val outputPreview: String? = null,
    public val durationMs: Int? = null,
    public val summary: String? = null,
) {
    public val isFailedExit: Boolean
        get() = exitCode != null && exitCode != 0

    public companion object {
        public fun splitOutputLines(rawOutput: String): List<String> {
            val trimmed = rawOutput.trimEnd('\n', '\r')
            if (trimmed.isEmpty()) return emptyList()
            return trimmed.replace("\r\n", "\n").split('\n')
        }

        public fun tailOutputPreview(
            rawOutput: String,
            maxTailLines: Int = 7,
        ): CommandOutputTailPreview {
            val lines = splitOutputLines(rawOutput)
            if (lines.isEmpty()) {
                return CommandOutputTailPreview(
                    totalLines = 0,
                    hiddenAboveCount = 0,
                    tailLines = emptyList(),
                )
            }
            val limit = maxTailLines.coerceAtLeast(1)
            if (lines.size <= limit) {
                return CommandOutputTailPreview(
                    totalLines = lines.size,
                    hiddenAboveCount = 0,
                    tailLines = lines,
                )
            }
            return CommandOutputTailPreview(
                totalLines = lines.size,
                hiddenAboveCount = lines.size - limit,
                tailLines = lines.takeLast(limit),
            )
        }
    }
}

@Serializable
public data class CodeActionPayload(
    public val targetFileUri: String,
    public val description: String,
    public val additions: Int,
    public val deletions: Int,
    public val isArtifactFile: Boolean = false,
    public val startLine: Int? = null,
    public val endLine: Int? = null,
    public val diffPreviewLines: List<String> = emptyList(),
    public val fileContent: String? = null,
    public val isUserFacingArtifact: Boolean? = null,
) {
    public val hasResolvedFilePath: Boolean
        get() = !isPlaceholderUri(targetFileUri)

    public val fileName: String
        get() = if (hasResolvedFilePath) lastPathComponent(targetFileUri) else ""

    public val hasMeaningfulDescription: Boolean
        get() = !isPlaceholderDescription(description)

    public val isUrlArtifact: Boolean
        get() = hasResolvedFilePath && UrlArtifactBookmark.isUrlArtifactPath(targetFileUri)

    public val parsedUrlArtifact: UrlArtifactBookmark?
        get() = if (isUrlArtifact) {
            UrlArtifactBookmark.parse(content = fileContent, artifactPath = targetFileUri)
        } else {
            null
        }

    public companion object {
        public fun isPlaceholderUri(uri: String?): Boolean {
            val trimmed = uri?.trim().orEmpty()
            return trimmed.isEmpty() ||
                trimmed.equals("workspace/file", ignoreCase = true) ||
                trimmed.equals("file://workspace/file", ignoreCase = true)
        }

        public fun isPlaceholderDescription(description: String?): Boolean {
            val trimmed = description?.trim().orEmpty()
            return trimmed.isEmpty() ||
                trimmed.equals("Modified file", ignoreCase = true) ||
                trimmed.equals("Updated file", ignoreCase = true)
        }
    }
}

@Serializable
public data class ViewFilePayload(
    public val fileUri: String,
    public val startLine: Int = 1,
    public val endLine: Int = 120,
    public val totalLines: Int = 240,
    public val fileContent: String? = null,
) {
    public val fileName: String
        get() = lastPathComponent(fileUri)
}

@Serializable
public data class SearchPayload(
    public val query: String,
    public val scopeDirectory: String,
    public val matchCount: Int,
)

@Serializable
public data class ErrorMessagePayload(
    public val message: String = "",
    public val detail: String? = null,
    public val errorCode: String? = null,
)

/**
 * Structured, compact UI presentation derived from a [CascadeStep] error payload.
 *
 * Splits legacy ` · `-concatenated protobuf dumps and verbose multi-line diagnostic blocks
 * (`Sherlog:`, `TraceID:`, `Headers:`, HTTP/gRPC stack traces) into a concise 1–2 line summary
 * plus an expandable full diagnostic body, keeping collapsed mobile error cards compact like Desktop.
 */
public data class ErrorMessagePresentation(
    public val headline: String? = null,
    public val shortReason: String? = null,
    public val detail: String? = null,
    public val errorCode: String? = null,
    public val errorId: String? = null,
) {
    public val hasExpandableContent: Boolean
        get() = !detail.isNullOrBlank() ||
            !errorId.isNullOrBlank() ||
            !shortReason.isNullOrBlank() ||
            (headline?.length ?: 0) > 88
}

@Serializable
public data class StepMediaAttachment(
    public val id: String,
    public val label: String,
    public val mimeType: String = "image/jpeg",
    public val inlineBase64Data: String? = null,
    public val thumbnailBase64Data: String? = null,
    public val uri: String? = null,
) {
    public val isImage: Boolean
        get() = mimeType.startsWith("image/", ignoreCase = true) ||
            hasImageExtension(label) ||
            hasImageExtension(uri)

    public val hasInlineVisualData: Boolean
        get() = !inlineBase64Data.isNullOrBlank() || !thumbnailBase64Data.isNullOrBlank()

    public val hasFetchableRemoteUri: Boolean
        get() = uri?.trim()?.let { u ->
            u.startsWith("http://", ignoreCase = true) ||
                u.startsWith("https://", ignoreCase = true) ||
                u.startsWith("file://", ignoreCase = true) ||
                u.startsWith("/")
        } == true

    public fun compactedForDiskCache(maxInlineCharsWhenRemoteUri: Int = 128_000): StepMediaAttachment {
        if (hasFetchableRemoteUri &&
            !thumbnailBase64Data.isNullOrBlank() &&
            (inlineBase64Data?.length ?: 0) > maxInlineCharsWhenRemoteUri
        ) {
            return copy(inlineBase64Data = null)
        }
        return this
    }

    public companion object {
        private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "heic", "heif", "bmp", "svg")

        public fun hasImageExtension(pathOrName: String?): Boolean {
            if (pathOrName.isNullOrBlank()) return false
            val clean = pathOrName.substringBefore('?').substringBefore('#').trim()
            val dot = clean.lastIndexOf('.')
            if (dot < 0 || dot >= clean.length - 1) return false
            return clean.substring(dot + 1).lowercase() in IMAGE_EXTENSIONS
        }

        public fun inferMimeTypeFromPath(pathOrName: String?): String? {
            if (pathOrName.isNullOrBlank()) return null
            val clean = pathOrName.substringBefore('?').substringBefore('#').trim()
            val dot = clean.lastIndexOf('.')
            if (dot < 0 || dot >= clean.length - 1) return null
            return when (clean.substring(dot + 1).lowercase()) {
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "heic" -> "image/heic"
                "heif" -> "image/heif"
                "bmp" -> "image/bmp"
                "svg" -> "image/svg+xml"
                "pdf" -> "application/pdf"
                "mp4", "mov", "webm", "mkv" -> "video/mp4"
                "m4a", "mp3", "wav", "aac" -> "audio/m4a"
                else -> null
            }
        }

        private fun isGenericAutoLabel(label: String): Boolean {
            val lower = label.trim().lowercase()
            return lower.isEmpty() ||
                lower.startsWith("image-") ||
                lower.startsWith("media-") ||
                lower.startsWith("media_")
        }

        public fun fromComposerChip(chip: ComposerAttachmentChip, index: Int = 0): StepMediaAttachment? {
            if (chip.kind == ComposerAttachmentChip.Kind.PASTED_TEXT) return null
            val isImageChip = chip.kind == ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT ||
                chip.mimeType?.startsWith("image/", ignoreCase = true) == true ||
                hasImageExtension(chip.label)
            if (!isImageChip && chip.inlinePayload.isNullOrBlank()) return null
            val mime = chip.mimeType?.takeIf { it.isNotBlank() }
                ?: inferMimeTypeFromPath(chip.label)
                ?: when (chip.kind) {
                    ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT -> "image/jpeg"
                    ComposerAttachmentChip.Kind.PDF_DOCUMENT -> "application/pdf"
                    ComposerAttachmentChip.Kind.AUDIO_CLIP -> "audio/m4a"
                    ComposerAttachmentChip.Kind.VIDEO_CLIP -> "video/mp4"
                    else -> "application/octet-stream"
                }
            val safeUri = chip.targetUri?.takeIf {
                it.startsWith("http://", ignoreCase = true) ||
                    it.startsWith("https://", ignoreCase = true) ||
                    it.startsWith("file://", ignoreCase = true) ||
                    it.startsWith("data:", ignoreCase = true)
            }
            return StepMediaAttachment(
                id = chip.id.ifBlank { "media-$index-${chip.label}" },
                label = chip.label.ifBlank { "image-${index + 1}" },
                mimeType = mime,
                inlineBase64Data = chip.inlinePayload?.takeIf { it.isNotBlank() },
                thumbnailBase64Data = null,
                uri = safeUri,
            )
        }

        /**
         * Merges remote and local [StepMediaAttachment] lists without dropping items or stripping
         * local inline image data when the server omits `inlineData` or renames uploaded files.
         */
        public fun mergeAttachmentLists(
            remote: List<StepMediaAttachment>,
            local: List<StepMediaAttachment>,
        ): List<StepMediaAttachment> {
            if (local.isEmpty()) return remote
            if (remote.isEmpty()) return local
            val consumedLocalIndices = mutableSetOf<Int>()
            val merged = remote.mapIndexed { idx, r ->
                val matchedLocalIdx = local.indices.firstOrNull { li ->
                    li !in consumedLocalIndices &&
                        local[li].label.equals(r.label, ignoreCase = true) &&
                        (local[li].hasInlineVisualData || !r.hasInlineVisualData)
                } ?: local.indices.firstOrNull { li ->
                    li !in consumedLocalIndices &&
                        !r.uri.isNullOrBlank() &&
                        !local[li].uri.isNullOrBlank() &&
                        local[li].uri.equals(r.uri, ignoreCase = true)
                } ?: if (idx < local.size && idx !in consumedLocalIndices) idx else null

                if (matchedLocalIdx != null) {
                    consumedLocalIndices.add(matchedLocalIdx)
                    val l = local[matchedLocalIdx]
                    val preferredLabel = if (isGenericAutoLabel(r.label) && !isGenericAutoLabel(l.label)) {
                        l.label
                    } else {
                        r.label.ifBlank { l.label }
                    }
                    r.copy(
                        id = if (l.hasInlineVisualData) l.id else r.id,
                        label = preferredLabel,
                        mimeType = r.mimeType.ifBlank { l.mimeType },
                        inlineBase64Data = r.inlineBase64Data ?: l.inlineBase64Data,
                        thumbnailBase64Data = r.thumbnailBase64Data ?: l.thumbnailBase64Data,
                        uri = r.uri ?: l.uri,
                    )
                } else {
                    r
                }
            }.toMutableList()

            for (li in local.indices) {
                if (li in consumedLocalIndices) continue
                val extra = local[li]
                val alreadyPresent = merged.any { existing ->
                    existing.id == extra.id ||
                        (existing.label.equals(extra.label, ignoreCase = true) && existing.uri == extra.uri)
                }
                if (!alreadyPresent) {
                    merged.add(extra)
                }
            }
            return merged
        }

        /**
         * Carries both [CascadeStep.attachedMedia] and any missing attachment labels in
         * [CascadeStep.attachedMentions] from a local optimistic/cached user step onto a confirmed remote step.
         */
        public fun mergeUserStepAttachments(
            remote: CascadeStep,
            local: CascadeStep,
        ): CascadeStep {
            val mergedMedia = mergeAttachmentLists(remote.attachedMedia, local.attachedMedia)
            val mergedMentions = remote.attachedMentions.toMutableList()
            fun appendMentionIfMissing(candidate: String) {
                val clean = candidate.trim()
                if (clean.isNotEmpty() && mergedMentions.none { it.equals(clean, ignoreCase = true) }) {
                    mergedMentions.add(clean)
                }
            }
            for (media in mergedMedia) {
                appendMentionIfMissing(media.label)
            }
            if (remote.attachedMentions.isEmpty()) {
                for (mention in local.attachedMentions) {
                    appendMentionIfMissing(mention)
                }
            } else {
                for (mention in local.attachedMentions) {
                    if (hasImageExtension(mention)) {
                        appendMentionIfMissing(mention)
                    }
                }
            }
            val mergedItems = if (remote.userInputItems.isNotEmpty()) remote.userInputItems else local.userInputItems
            return if (mergedMedia == remote.attachedMedia && mergedMentions == remote.attachedMentions && mergedItems == remote.userInputItems) {
                remote
            } else {
                remote.copy(
                    attachedMedia = mergedMedia,
                    attachedMentions = mergedMentions,
                    userInputItems = mergedItems,
                )
            }
        }

        private fun normalizeUserPrompt(text: String?): String =
            text.orEmpty()
                .trim()
                .lines()
                .joinToString(" ") { it.trim() }
                .trim()
                .lowercase()

        private fun isSyntheticAttachmentPrompt(normalized: String): Boolean =
            normalized.startsWith("inspect attached context:")

        private fun promptsCompatible(localText: String?, remoteText: String?): Boolean {
            val localNorm = normalizeUserPrompt(localText)
            val remoteNorm = normalizeUserPrompt(remoteText)
            if (localNorm.isEmpty() && remoteNorm.isEmpty()) return true
            if (remoteNorm.isEmpty() && isSyntheticAttachmentPrompt(localNorm)) return true
            if (localNorm.isEmpty() || remoteNorm.isEmpty()) return false
            return localNorm == remoteNorm || remoteNorm.contains(localNorm) || localNorm.contains(remoteNorm)
        }

        private fun hasOverlappingAttachmentLabel(local: CascadeStep, remote: CascadeStep): Boolean {
            val localLabels = buildSet {
                local.attachedMedia.forEach { if (it.label.isNotBlank()) add(it.label.lowercase()) }
                local.attachedMentions.forEach { if (it.isNotBlank()) add(it.lowercase()) }
            }
            if (localLabels.isEmpty()) return false
            return remote.attachedMedia.any { it.label.lowercase() in localLabels } ||
                remote.attachedMentions.any { it.lowercase() in localLabels }
        }

        /**
         * Preserves local/cached user-turn media attachments across remote trajectory refreshes
         * using strict 1-to-1 consumption so shifted step indices and image-only turns retain
         * their photos while repeated identical prompts never bleed photos across turns.
         */
        public fun preserveLocalMediaAcrossSync(
            previous: List<CascadeStep>,
            incoming: List<CascadeStep>,
        ): List<CascadeStep> {
            if (previous.isEmpty() || incoming.isEmpty()) return incoming
            val prevUserSteps = previous.filter { it.type == CortexStepType.USER_INPUT }
            val prevRichSteps = prevUserSteps.filter { step ->
                step.attachedMedia.isNotEmpty() || step.attachedMentions.any { hasImageExtension(it) }
            }
            if (prevRichSteps.isEmpty()) return incoming

            val incomingUserSteps = incoming.filter { it.type == CortexStepType.USER_INPUT }
            if (incomingUserSteps.isEmpty()) return incoming

            val prevRichByIndex = prevRichSteps.associateBy { it.stepIndex }
            val consumedLocalIndices = mutableSetOf<Int>()
            val matchedByRemoteIndex = mutableMapOf<Int, CascadeStep>()

            // Pass 1: Exact stepIndex match when prompt text is compatible or attachment labels overlap.
            for (remote in incomingUserSteps) {
                val local = prevRichByIndex[remote.stepIndex] ?: continue
                if (local.stepIndex in consumedLocalIndices) continue
                if (promptsCompatible(local.userInput, remote.userInput) || hasOverlappingAttachmentLabel(local, remote)) {
                    consumedLocalIndices.add(local.stepIndex)
                    matchedByRemoteIndex[remote.stepIndex] = local
                }
            }

            // Pass 2: USER_INPUT turn ordinal match (handles server inserting CHECKPOINT / housekeeping steps).
            if (consumedLocalIndices.size < prevRichSteps.size) {
                for ((ordinal, remote) in incomingUserSteps.withIndex()) {
                    if (remote.stepIndex in matchedByRemoteIndex) continue
                    val local = prevUserSteps.getOrNull(ordinal) ?: continue
                    if (local.stepIndex !in prevRichByIndex || local.stepIndex in consumedLocalIndices) continue
                    if (promptsCompatible(local.userInput, remote.userInput) || hasOverlappingAttachmentLabel(local, remote)) {
                        consumedLocalIndices.add(local.stepIndex)
                        matchedByRemoteIndex[remote.stepIndex] = local
                    }
                }
            }

            // Pass 3: Partial-slice fallback via overlapping media label or unique normalized prompt.
            if (consumedLocalIndices.size < prevRichSteps.size) {
                val remainingRemote = incomingUserSteps.filter { it.stepIndex !in matchedByRemoteIndex }
                val remainingLocal = prevRichSteps.filter { it.stepIndex !in consumedLocalIndices }
                val remotePromptCounts = remainingRemote
                    .map { normalizeUserPrompt(it.userInput) }
                    .filter { it.isNotEmpty() }
                    .groupingBy { it }
                    .eachCount()
                val localPromptCounts = remainingLocal
                    .map { normalizeUserPrompt(it.userInput) }
                    .filter { it.isNotEmpty() }
                    .groupingBy { it }
                    .eachCount()

                for (remote in remainingRemote) {
                    val byLabel = remainingLocal.firstOrNull { local ->
                        local.stepIndex !in consumedLocalIndices && hasOverlappingAttachmentLabel(local, remote)
                    }
                    if (byLabel != null) {
                        consumedLocalIndices.add(byLabel.stepIndex)
                        matchedByRemoteIndex[remote.stepIndex] = byLabel
                        continue
                    }
                    val remoteNorm = normalizeUserPrompt(remote.userInput)
                    if (remoteNorm.isNotEmpty() &&
                        remotePromptCounts[remoteNorm] == 1 &&
                        localPromptCounts[remoteNorm] == 1
                    ) {
                        val byUniquePrompt = remainingLocal.firstOrNull { local ->
                            local.stepIndex !in consumedLocalIndices &&
                                normalizeUserPrompt(local.userInput) == remoteNorm
                        }
                        if (byUniquePrompt != null) {
                            consumedLocalIndices.add(byUniquePrompt.stepIndex)
                            matchedByRemoteIndex[remote.stepIndex] = byUniquePrompt
                        }
                    }
                }
            }

            if (matchedByRemoteIndex.isEmpty()) return incoming
            return incoming.map { step ->
                val matchedLocal = matchedByRemoteIndex[step.stepIndex]
                if (matchedLocal != null) {
                    mergeUserStepAttachments(remote = step, local = matchedLocal)
                } else {
                    step
                }
            }
        }
    }
}

/**
 * Half-open `[startIndex, endIndexExclusive)` server step range used by bounded pagination
 * and disjoint range-cache tracking.
 */
@Serializable
public data class StepInterval(
    val startIndex: Int,
    val endIndexExclusive: Int,
) {
    public val count: Int get() = (endIndexExclusive - startIndex).coerceAtLeast(0)
    public fun contains(stepIndex: Int): Boolean = stepIndex in startIndex until endIndexExclusive
}

/**
 * Explicit write authority for every trajectory step mutation.
 *
 * Merge logic MUST NEVER infer deletion or truncation authority from `incoming.first().stepIndex`,
 * list count, or a stale `totalLengthHint`. Only [ROLLBACK] may truncate confirmed steps.
 */
@Serializable(with = StepWriteSemanticsSerializer::class)
public enum class StepWriteSemantics {
    /** Bounded earlier-history page: may ONLY supplement `[approvedInterval]`; ZERO delete/rollback authority outside it. */
    EARLIER_PAGE,
    /** Latest tail refresh / incremental catch-up: updates/appends tail while preserving earlier prefix. */
    TAIL_REFRESH,
    /** Live stream delta frame (`StreamAgentStateUpdates`): updates/appends changed indices without truncating. */
    LIVE_DELTA,
    /** Single-step or narrow tool-detail repair: upgrades matching existing step(s) without deleting or downgrading. */
    DETAIL_REPAIR,
    /** Authoritative snapshot (cold full load or clean newer tail adoption across a large stale-cache gap). */
    AUTHORITATIVE_SNAPSHOT,
    /** Authoritative rollback / revert / regeneration: truncates `stepIndex >= totalLengthHint` and invalidates old pages. */
    ROLLBACK,
}

public object StepWriteSemanticsSerializer : ResilientEnumSerializer<StepWriteSemantics>(
    serialName = "dev.antigravity.shared.model.StepWriteSemantics",
    entriesProvider = { StepWriteSemantics.entries },
    fallbackProvider = { StepWriteSemantics.EARLIER_PAGE },
)

/**
 * Result of a semantics-aware trajectory step merge, reporting the merged list, exact changed
 * indices/interval for incremental UI invalidation, and covered intervals.
 */
public data class StepSliceMergeResult(
    public val steps: List<CascadeStep>,
    public val changedIndices: Set<Int>,
    public val changedInterval: StepInterval?,
    public val coveredIntervals: List<StepInterval>,
    public val truncatedStepsCount: Int = 0,
    public val writeSemantics: StepWriteSemantics,
)

/**
 * Separated timeline completeness predicates distinguishing any displayed row (including
 * process/tool evidence groups) from readable prose body, current-turn agent reply, terminal
 * outcome, pending approval/question interaction, and remote caught-up state.
 */
public data class CascadeTimelineCompleteness(
    public val hasAnyDisplayRow: Boolean,
    public val hasReadableBody: Boolean,
    public val hasCurrentTurnAgentReply: Boolean,
    public val hasTerminalOutcome: Boolean,
    public val hasPendingInteraction: Boolean,
    public val isRemoteCaughtUp: Boolean,
    public val isProcessOnly: Boolean,
    public val isLatestTurnProcessOnly: Boolean = false,
    public val lastConfirmedStepIndex: Int? = null,
    public val latestReadableBodyStepIndex: Int? = null,
    public val coveredIntervals: List<StepInterval> = emptyList(),
    public val missingGaps: List<StepInterval> = emptyList(),
)

/**
 * Unified logical identity of a user-initiated message spanning Composer -> Optimistic -> Outbox ->
 * Network -> Server Echo -> UI Display. Scoped by account, host, and cascade to prevent cross-device
 * or cross-session collisions.
 */
@Serializable
public data class MessageIdentity(
    public val clientMessageId: String,
    public val accountScope: String = "",
    public val hostId: String = "",
    public val cascadeId: String,
    public val serverStepIndex: Int? = null,
    public val serverMessageId: String? = null,
    public val createdAtMs: Long,
    public val sendSequence: Long,
    public val localDisplayId: String = clientMessageId,
)

/**
 * Format-resilient attachment matching signature captured on send so image compression/re-encoding
 * or omitted server inline bytes never prevent 1-to-1 echo reconciliation.
 */
@Serializable
public data class AttachmentMatchSignature(
    public val count: Int = 0,
    public val mimeTypes: List<String> = emptyList(),
    public val normalizedLabels: List<String> = emptyList(),
    public val normalizedUris: List<String> = emptyList(),
    public val localAttachmentIds: List<String> = emptyList(),
) {
    public val isEmpty: Boolean get() = count <= 0 && normalizedLabels.isEmpty() && normalizedUris.isEmpty()

    public companion object {
        public fun fromStep(step: CascadeStep): AttachmentMatchSignature {
            val media = step.attachedMedia
            val imageMentions = step.attachedMentions
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() && StepMediaAttachment.hasImageExtension(it) }
            val labels = buildList {
                for (m in media) {
                    val clean = m.label.trim().lowercase()
                    if (clean.isNotEmpty()) add(clean)
                }
                for (m in imageMentions) {
                    if (m !in this) add(m)
                }
            }
            val mimes = media.map { it.mimeType.trim().lowercase() }.filter { it.isNotEmpty() }
            val uris = media.mapNotNull { it.uri?.trim()?.lowercase()?.takeIf { u -> u.isNotEmpty() } }
            val ids = media.mapNotNull { it.id.trim().takeIf { id -> id.isNotEmpty() } }
            val effectiveCount = maxOf(media.size, imageMentions.size)
            return AttachmentMatchSignature(
                count = effectiveCount,
                mimeTypes = mimes,
                normalizedLabels = labels,
                normalizedUris = uris,
                localAttachmentIds = ids,
            )
        }
    }
}

/** Source classification governing merge semantics in `MessageEchoReconciler`. */
public enum class StepMergeSource(public val wireTag: String) {
    HISTORY_PAGE("history-page"),
    TAIL_PAGE("tail-page"),
    STREAM_DELTA("stream-delta"),
    RECONNECT_CATCHUP("reconnect-catchup"),
    DISK_CACHE("disk-cache"),
    SEND_ECHO("send-echo"),
    FULL_SNAPSHOT("full-snapshot"),
}

@Serializable
public data class CascadeStep(
    public val cascadeId: String,
    public val stepIndex: Int,
    public val type: CortexStepType,
    public val status: CortexStepStatus,
    public val createdAtEpochMs: Long = 0L,
    public val userInput: String? = null,
    public val userInputItems: List<UserInputItem> = emptyList(),
    public val attachedMentions: List<String> = emptyList(),
    public val attachedMedia: List<StepMediaAttachment> = emptyList(),
    public val isQueuedInOutbox: Boolean = false,
    public val deliveryStrategy: MessageDeliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
    public val plannerResponse: PlannerResponsePayload? = null,
    public val taskBoundary: TaskBoundaryPayload? = null,
    public val runCommand: RunCommandPayload? = null,
    public val codeAction: CodeActionPayload? = null,
    public val viewFile: ViewFilePayload? = null,
    public val search: SearchPayload? = null,
    public val errorMessage: ErrorMessagePayload? = null,
    public val errorIsBenign: Boolean = false,
    public val executionId: String? = null,
    public val completedAtEpochMs: Long = 0,
    public val movedToBackgroundAtEpochMs: Long = 0,
    public val toolSummary: String? = null,
    public val toolAction: String? = null,
    public val requestedInteraction: RequestedInteraction? = null,
    public val recordedExecutionMode: CascadeExecutionMode? = null,
    public val recordedModelId: String? = null,
    public val subagent: SubagentPayload? = null,
    public val dynamicWorkflow: DynamicWorkflowPayload? = null,
    public val swarmBoard: SwarmBoardPayload? = null,
    public val mcpToolCall: McpToolCallPayload? = null,
    public val voiceSummary: VoiceCallTranscriptSummary? = null,
    public val rawTypeName: String? = null,
    public val fallbackSummary: String? = null,
    public val sourceTrajectoryId: String? = null,
    public val sourceStepIndex: Int? = null,
    public val sourceCascadeId: String? = null,
    public val subagentRole: String? = null,
    public val subagentTypeName: String? = null,
    public val focusUpdate: String? = null,
    public val stepPlan: StepPlanPayload? = null,
    public val clientMessageId: String? = null,
    public val serverMessageId: String? = null,
    public val localDisplayId: String? = null,
    public val isOptimisticLocal: Boolean = false,
) {
    public val showsStepError: Boolean get() = status == CortexStepStatus.ERROR && !errorIsBenign
    public val isRailFailed: Boolean
        get() = showsStepError || (isErrorMessageStep && !errorIsBenign) || runCommand?.isFailedExit == true || mcpToolCall?.isError == true
    public val isSkippedStep: Boolean
        get() = status == CortexStepStatus.CANCELLED &&
            !showsStepError &&
            requestedInteraction == null &&
            type != CortexStepType.USER_INPUT &&
            type != CortexStepType.PLANNER_RESPONSE &&
            type != CortexStepType.NOTIFY_USER
    public val id: String get() = "$cascadeId-$stepIndex"

    /** Stable UI identity preserved across optimistic send -> server confirmation -> draft migration. */
    public val displayId: String
        get() = localDisplayId?.takeIf { it.isNotEmpty() } ?: id

    public val isWaitingForUser: Boolean
        get() = status == CortexStepStatus.WAITING || status == CortexStepStatus.BLOCKED

    public val effectiveApprovalTargetCascadeId: String
        get() = sourceCascadeId?.trim()?.takeIf { it.isNotEmpty() } ?: cascadeId

    public val waitingInteractionKey: String
        get() {
            val tid = if (isSubagentWaitingStep) sourceTrajectoryId?.trim().orEmpty() else ""
            return "$effectiveApprovalTargetCascadeId|$tid|${sourceStepIndex ?: stepIndex}"
        }

    public val isSubagentWaitingStep: Boolean
        get() = !subagentRole.isNullOrBlank() ||
            !subagentTypeName.isNullOrBlank() ||
            (!sourceCascadeId.isNullOrBlank() && sourceCascadeId != cascadeId)

    /**
     * Authoritative [requestedInteraction] if provided by the server, or a deterministic fallback
     * synthesized from the step type & payload when [isWaitingForUser] is true so approval UI
     * and `HandleCascadeUserInteraction` dispatch can never be missing on a waiting step.
     */
    public val effectiveRequestedInteraction: RequestedInteraction?
        get() {
            if (requestedInteraction != null) return requestedInteraction
            if (!isWaitingForUser) return null
            runCommand?.let { cmd ->
                val proposed = cmd.proposedCommandLine?.trim()?.takeIf { it.isNotEmpty() }
                    ?: cmd.commandLine.trim()
                return RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                    runCommand = RunCommandInteractionSpec(
                        proposedCommandLine = proposed,
                        cwd = cmd.cwd.ifBlank { "~" },
                    ),
                    rawMemberKey = "runCommand",
                )
            }
            if (type == CortexStepType.RUN_COMMAND) {
                return RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                    runCommand = RunCommandInteractionSpec(
                        proposedCommandLine = "",
                        cwd = "~",
                    ),
                    rawMemberKey = "runCommand",
                )
            }
            if (type == CortexStepType.SEND_COMMAND_INPUT) {
                return RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.SEND_COMMAND_INPUT,
                    rawMemberKey = "sendCommandInput",
                    rawSummary = plannerResponse?.response,
                )
            }
            mcpToolCall?.let { mcp ->
                return RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.MCP,
                    mcpServerName = mcp.serverName,
                    mcpToolName = mcp.toolName,
                    pluginName = mcp.pluginName,
                    rawMemberKey = "mcp",
                    rawSummary = mcp.argumentsPreview,
                )
            }
            if (type == CortexStepType.MCP_TOOL_CALL) {
                return RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.MCP,
                    rawMemberKey = "mcp",
                )
            }
            dynamicWorkflow?.let { wf ->
                return RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.WORKFLOW_SCRIPT,
                    workflowScript = WorkflowScriptInteractionSpec(
                        title = wf.description,
                        pythonScript = wf.pythonScript,
                        phaseNames = wf.phases.map { it.name },
                    ),
                    rawMemberKey = "workflowScript",
                )
            }
            viewFile?.let { vf ->
                return RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.FILE_PERMISSION,
                    filePermission = FilePermissionInteractionSpec(
                        absolutePathUri = vf.fileUri,
                        isDirectory = type == CortexStepType.LIST_DIRECTORY,
                    ),
                    rawMemberKey = "filePermission",
                    rawSummary = vf.fileUri,
                )
            }
            codeAction?.let { ca ->
                return RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.FILE_PERMISSION,
                    filePermission = FilePermissionInteractionSpec(
                        absolutePathUri = ca.targetFileUri,
                        isDirectory = false,
                    ),
                    rawMemberKey = "filePermission",
                    rawSummary = ca.targetFileUri,
                )
            }
            search?.let { search ->
                return RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.PERMISSION,
                    permission = PermissionInteractionSpec(
                        action = "search",
                        target = search.scopeDirectory,
                        reason = search.query,
                    ),
                    rawMemberKey = "permission",
                    rawSummary = "${search.query} in ${search.scopeDirectory}",
                )
            }
            return RequestedInteraction(
                kind = RequestedInteraction.MemberKind.APPROVAL_INTERACTION,
                rawMemberKey = "approvalInteraction",
                rawSummary = fallbackSummary ?: plannerResponse?.response,
            )
        }

    /** Waits for a go-ahead on something written and names no action, so approving it runs nothing else. */
    public val asksOnlyForReview: Boolean
        get() {
            val request = effectiveRequestedInteraction ?: return false
            val isMessageStep = type == CortexStepType.PLANNER_RESPONSE ||
                type == CortexStepType.NOTIFY_USER ||
                type == CortexStepType.TASK_BOUNDARY
            return isWaitingForUser && isMessageStep && runCommand == null && mcpToolCall == null &&
                request.kind == RequestedInteraction.MemberKind.APPROVAL_INTERACTION &&
                !request.isUnrecognizedWireMember &&
                (request.rawMemberKey.isNullOrEmpty() || request.rawMemberKey == request.kind.wireKey) &&
                request.permission == null
        }

    public val isErrorMessageStep: Boolean
        get() = type == CortexStepType.ERROR_MESSAGE ||
            errorMessage != null ||
            (type == CortexStepType.UNSPECIFIED &&
                rawTypeName?.uppercase()?.contains("ERROR_MESSAGE") == true)

    public val isGenericToolStep: Boolean
        get() = type == CortexStepType.GENERIC ||
            (type == CortexStepType.UNSPECIFIED && isGenericRawTypeName(rawTypeName))

    public val isInternalHousekeepingStep: Boolean
        get() {
            if (status == CortexStepStatus.WAITING ||
                status == CortexStepStatus.BLOCKED ||
                requestedInteraction != null ||
                isErrorMessageStep
            ) {
                return false
            }
            if (type == CortexStepType.CHECKPOINT ||
                type == CortexStepType.EPHEMERAL_MESSAGE ||
                type == CortexStepType.CONVERSATION_HISTORY ||
                type == CortexStepType.CODE_ACKNOWLEDGEMENT ||
                type == CortexStepType.KNOWLEDGE_ARTIFACTS
            ) {
                return true
            }
            if (type == CortexStepType.UNSPECIFIED || type == CortexStepType.GENERIC) {
                if (isInternalHousekeepingRawTypeName(rawTypeName)) return true
                if (isInternalSystemMessageEnvelope(fallbackSummary)) return true
                if (isInternalUiControlToolSummary(fallbackSummary)) return true
            }
            return false
        }

    public val isUnrecognizedForwardStep: Boolean
        get() = type == CortexStepType.UNSPECIFIED &&
            !isErrorMessageStep &&
            !isInternalHousekeepingStep &&
            !isGenericToolStep &&
            (!rawTypeName.isNullOrBlank() || !fallbackSummary.isNullOrBlank())

    /**
     * Clean, human-readable one-line tool summary for `GENERIC` and unrecognized non-waiting
     * tool steps rendered inside the collapsed `Working` / `Worked for` evidence group.
     * Strips timestamp boilerplate and self-heals legacy cached raw parameter-key dumps
     * (e.g. `WaitMsBeforeAsync · 10000 · toolSummary`).
     */
    public val activityLabel: String?
        get() = if (status == CortexStepStatus.IN_PROGRESS || status == CortexStepStatus.PENDING) {
            toolAction ?: toolSummary
        } else toolSummary ?: toolAction

    public val displayToolSummary: String?
        get() = sanitizeToolFallbackSummary(activityLabel ?: fallbackSummary)

    /**
     * Returns `true` ONLY when this step carries genuine human-readable user/agent text
     * (non-blank user input/attachments, non-blank planner/agent response or thinking text, or
     * non-blank error text). Empty in-progress placeholders, tool-only execution groups, and
     * internal housekeeping steps return `false`.
     */
    public val hasReadableConversationText: Boolean
        get() {
            if (isInternalHousekeepingStep) return false
            if (isErrorMessageStep) {
                return !errorMessage?.message.isNullOrBlank() || !fallbackSummary.isNullOrBlank()
            }
            return when (type) {
                CortexStepType.USER_INPUT ->
                    !userInput.isNullOrBlank() || userInputItems.isNotEmpty() || attachedMentions.isNotEmpty() || attachedMedia.isNotEmpty()
                CortexStepType.PLANNER_RESPONSE, CortexStepType.NOTIFY_USER ->
                    !plannerResponse?.response.isNullOrBlank() || !plannerResponse?.thinking.isNullOrBlank()
                else -> !plannerResponse?.response.isNullOrBlank()
            }
        }

    internal val isExploration: Boolean
        get() = !showsStepError && (type == CortexStepType.VIEW_FILE ||
            type == CortexStepType.VIEW_CONTENT_CHUNK || type == CortexStepType.SEARCH)

    public val hasRenderableChatContent: Boolean
        get() {
            if ((isGenericToolStep || isUnrecognizedForwardStep) && !isWaitingForUser && requestedInteraction == null &&
                !showsStepError && fallbackSummary?.trimStart()?.let {
                    it.startsWith("[quota]") || it.startsWith("[board]") || it.startsWith("[message]")
                } == true) return false
            if (isWaitingForUser || requestedInteraction != null) return true
            if (isErrorMessageStep) return true
            if (isInternalHousekeepingStep) return false
            if (isUnrecognizedForwardStep) {
                return !displayToolSummary.isNullOrBlank() ||
                    status == CortexStepStatus.IN_PROGRESS ||
                    status == CortexStepStatus.PENDING
            }
            if (voiceSummary != null || subagent != null || dynamicWorkflow != null ||
                swarmBoard != null || mcpToolCall != null
            ) {
                return true
            }
            if (isGenericToolStep) {
                return !displayToolSummary.isNullOrBlank() ||
                    search != null ||
                    runCommand != null ||
                    viewFile != null ||
                    codeAction != null ||
                    status == CortexStepStatus.IN_PROGRESS ||
                    status == CortexStepStatus.PENDING
            }
            return when (type) {
                CortexStepType.USER_INPUT ->
                    !userInput.isNullOrBlank() || userInputItems.isNotEmpty() || attachedMentions.isNotEmpty() || attachedMedia.isNotEmpty()
                CortexStepType.PLANNER_RESPONSE, CortexStepType.NOTIFY_USER ->
                    !plannerResponse?.response.isNullOrBlank() ||
                        !plannerResponse?.thinking.isNullOrBlank() ||
                        status == CortexStepStatus.IN_PROGRESS ||
                        status == CortexStepStatus.PENDING
                CortexStepType.ERROR_MESSAGE -> true
                CortexStepType.TASK_BOUNDARY -> taskBoundary != null
                CortexStepType.RUN_COMMAND -> runCommand != null
                CortexStepType.CODE_ACTION -> codeAction != null
                CortexStepType.VIEW_FILE, CortexStepType.VIEW_CONTENT_CHUNK -> viewFile != null
                CortexStepType.SEARCH, CortexStepType.LIST_DIRECTORY -> search != null || viewFile != null
                CortexStepType.SUBAGENT_INVOCATION,
                CortexStepType.DYNAMIC_WORKFLOW,
                CortexStepType.SWARM_BOARD,
                CortexStepType.MCP_TOOL_CALL -> false
                CortexStepType.GENERATE_IMAGE,
                CortexStepType.READ_URL_CONTENT,
                CortexStepType.BROWSER_SUBAGENT ->
                    !plannerResponse?.response.isNullOrBlank() ||
                        (plannerResponse?.referencedFiles?.isNotEmpty() == true) ||
                        viewFile != null || search != null ||
                        status == CortexStepStatus.IN_PROGRESS
                else -> !plannerResponse?.response.isNullOrBlank()
            }
        }

    /**
     * `true` when this step writes an actionable `.url.json` URL artifact (for example a GitHub PR
     * or shared document bookmark) that should surface as a standalone link card in the chat
     * timeline rather than folding into `Worked for … · 1 edit`.
     */
    public val isStandaloneUrlArtifactCard: Boolean
        get() {
            val ca = codeAction ?: return false
            return type == CortexStepType.CODE_ACTION &&
                !showsStepError &&
                status != CortexStepStatus.CANCELLED &&
                ca.isUrlArtifact &&
                ca.isUserFacingArtifact != false
        }

    public fun resolveErrorPresentation(): ErrorMessagePresentation {
        val rawPrimary = listOf(errorMessage?.message, fallbackSummary, plannerResponse?.response)
            .firstNotNullOfOrNull { candidate ->
                candidate?.trim()?.removePrefix("⚠️")?.trim()?.takeIf(String::isNotEmpty)
            }
        val rawDetail = errorMessage?.detail?.trim()?.takeIf(String::isNotEmpty)
        val explicitCode = errorMessage?.errorCode?.trim()?.takeIf { raw ->
            if (raw.isEmpty()) return@takeIf false
            val upper = raw.uppercase()
            raw != "0" && upper != "OK" && upper != "ERROR" && upper != "UNKNOWN" && !upper.endsWith("_UNSPECIFIED")
        }

        var headline: String? = rawPrimary
        val detailSections = mutableListOf<String>()

        if (headline != null) {
            val dotSegments = headline.split(" · ").map { it.trim() }.filter { it.isNotEmpty() }
            val shouldSplitDotDump = dotSegments.size >= 2 && (
                dotSegments.size >= 3 ||
                    dotSegments.drop(1).any { isDiagnosticErrorChunk(it) }
                )
            if (shouldSplitDotDump) {
                headline = dotSegments.first()
                detailSections.addAll(dotSegments.drop(1))
            }

            val currentHeadline = headline
            if (currentHeadline != null && currentHeadline.contains('\n')) {
                val lines = currentHeadline.replace("\r\n", "\n").split('\n')
                var diagnosticStartIdx = -1
                for (i in 1 until lines.size) {
                    val trimmedLine = lines[i].trim()
                    if (trimmedLine.isNotEmpty() && isDiagnosticBoundaryLine(trimmedLine)) {
                        diagnosticStartIdx = i
                        break
                    }
                }
                if (diagnosticStartIdx > 0) {
                    val headPart = lines.subList(0, diagnosticStartIdx).joinToString("\n").trim()
                    val tailPart = lines.subList(diagnosticStartIdx, lines.size).joinToString("\n").trim()
                    if (headPart.isNotEmpty() && tailPart.isNotEmpty()) {
                        headline = headPart
                        detailSections.add(0, tailPart)
                    }
                } else {
                    val nonEmptyLines = lines.map { it.trim() }.filter { it.isNotEmpty() }
                    if (nonEmptyLines.size >= 3 || (nonEmptyLines.size >= 2 && currentHeadline.length > 160)) {
                        headline = nonEmptyLines.first()
                        val rest = lines.dropWhile { it.trim().isEmpty() }.drop(1).joinToString("\n").trim()
                        if (rest.isNotEmpty()) {
                            detailSections.add(0, rest)
                        }
                    }
                }
            }
        }

        if (rawDetail != null && rawDetail != headline) {
            if (detailSections.none { it == rawDetail || it.contains(rawDetail) }) {
                detailSections.add(rawDetail)
            }
        }

        val mergedDetail = detailSections
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != headline }
            .distinct()
            .joinToString("\n\n")
            .ifEmpty { null }

        val resolvedCode = explicitCode
            ?: extractConciseStatusCode(headline)
            ?: extractConciseStatusCode(mergedDetail)

        var shortReason: String? = null
        if (headline != null && isGenericErrorHeadline(headline) && mergedDetail != null) {
            val candidateLine = mergedDetail
                .replace("\r\n", "\n")
                .split('\n')
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() && !isPureNoiseDiagnosticLine(it) }
            if (candidateLine != null) {
                val cleaned = cleanHumanReadableErrorReason(candidateLine)
                if (cleaned != null && !cleaned.equals(headline, ignoreCase = true)) {
                    shortReason = cleaned
                }
            }
        }

        val errorId = cascadeId.trim().takeIf { it.isNotEmpty() }?.let { "$it-$stepIndex" }

        return ErrorMessagePresentation(
            headline = headline,
            shortReason = shortReason,
            detail = mergedDetail,
            errorCode = resolvedCode,
            errorId = errorId,
        )
    }

    public fun formatErrorDebugInfo(): String = buildString {
        val presentation = resolveErrorPresentation()
        if (cascadeId.isNotBlank()) {
            append("Trajectory ID: ").append(cascadeId).append('\n')
            append("Error ID: ").append(cascadeId).append('-').append(stepIndex).append('\n')
        }
        presentation.errorCode?.let { code ->
            append("Error Code: ").append(code).append('\n')
        }
        presentation.headline?.let { primary ->
            append("Message: ").append(primary).append('\n')
        }
        presentation.detail?.takeIf { it != presentation.headline }?.let { detail ->
            append("\n").append(detail)
        }
    }.trim()

    /**
     * Self-heals legacy disk-cached steps that were mis-decoded before field 133 / binary string
     * validation hardened `ProtobufStepCodec` — covering both:
     * 1. Empty synthetic placeholder cards (`mcp · call` / `mcp · tool` with empty `{}` args and no
     *    result/plugin, generated when pre-hardening field 133 or empty JSON `mcp` objects fell back to defaults).
     * 2. Raw UTF-8 wire bytes dumped into `mcpToolCall.toolName` / `serverName` (e.g. `execute_url` / `github.com`).
     */
    public fun sanitizingLegacyCorruptedMcpStep(): CascadeStep {
        val mcp = mcpToolCall ?: return this
        if (status != CortexStepStatus.WAITING &&
            requestedInteraction == null &&
            isSyntheticPlaceholderMcp(mcp)
        ) {
            return copy(
                type = if (type == CortexStepType.MCP_TOOL_CALL) CortexStepType.UNSPECIFIED else type,
                mcpToolCall = null,
            )
        }
        val corrupted = hasBinaryWireControlChars(mcp.toolName) || hasBinaryWireControlChars(mcp.serverName)
        if (!corrupted) return this
        val tokens = extractCleanTokensFromCorruptedWireText(mcp.toolName, mcp.serverName)
        val browserIdx = tokens.indexOfFirst { isBrowserActionToken(it) }
        if (browserIdx >= 0) {
            val action = tokens[browserIdx]
            val target = tokens.drop(browserIdx + 1).firstOrNull { !isBrowserActionToken(it) }
            val summary = listOfNotNull(action, target).joinToString(" · ").take(240)
            return copy(
                type = CortexStepType.BROWSER_SUBAGENT,
                mcpToolCall = null,
                plannerResponse = plannerResponse ?: PlannerResponsePayload(response = summary),
                rawTypeName = null,
                fallbackSummary = null,
            )
        }
        val fallback = tokens.take(3).joinToString(" · ").take(240).ifEmpty { null }
        return copy(
            type = if (type == CortexStepType.MCP_TOOL_CALL) CortexStepType.UNSPECIFIED else type,
            mcpToolCall = null,
            rawTypeName = rawTypeName ?: "STEP_TYPE_133",
            fallbackSummary = fallbackSummary ?: fallback,
        )
    }

    public companion object {
        /**
         * Returns `true` when a main-trajectory `WAITING`/`BLOCKED` step has already been superseded
         * by a subsequent server-confirmed conversational or terminal step (for example, an
         * `askQuestion` gate that timed out or advanced on the server and was followed by a newer
         * `PLANNER_RESPONSE` or confirmed `USER_INPUT`), so the client never traps the user with a
         * stale `Question Pending` card or `HTTP 500: input not registered for step N`.
         *
         * Locally queued outbox items, mid-turn steered messages (`NEXT_INVOCATION`), and unconfirmed
         * optimistic turns in [ignoringStepIndices] never supersede an active server waiting gate.
         */
        public fun isSupersededWaitingStep(
            step: CascadeStep,
            steps: List<CascadeStep>,
            ignoringStepIndices: Set<Int> = emptySet(),
        ): Boolean {
            if (!step.isWaitingForUser || step.isSubagentWaitingStep) return false
            return steps.any { later ->
                later.stepIndex > step.stepIndex &&
                    !later.isQueuedInOutbox &&
                    later.stepIndex !in ignoringStepIndices &&
                    !(later.type == CortexStepType.USER_INPUT && later.deliveryStrategy.isSteer) &&
                    (
                        later.type == CortexStepType.USER_INPUT ||
                            later.type == CortexStepType.PLANNER_RESPONSE ||
                            later.type == CortexStepType.NOTIFY_USER ||
                            later.type == CortexStepType.ERROR_MESSAGE
                        )
            }
        }

        /**
         * Returns `true` when a main-trajectory `WAITING`/`BLOCKED` step (including fallback copies
         * stored in `pendingWaitingSteps` / `pendingSubagentWaitingStepsByCascadeId`) is already
         * proven resolved or superseded by authoritative main-trajectory [steps].
         *
         * Subagent waiting steps live in their own trajectory index space and always return `false`.
         */
        public fun isResolvedOrSupersededMainWaitingStep(
            step: CascadeStep,
            steps: List<CascadeStep>,
            ignoringStepIndices: Set<Int> = emptySet(),
        ): Boolean {
            if (step.isSubagentWaitingStep) return false
            if (!step.isWaitingForUser) return true
            if (steps.any { candidate ->
                    candidate.stepIndex == step.stepIndex &&
                        !candidate.isQueuedInOutbox &&
                        candidate.stepIndex !in ignoringStepIndices &&
                        !candidate.isWaitingForUser
                }
            ) {
                return true
            }
            return isSupersededWaitingStep(step, steps, ignoringStepIndices)
        }

        /**
         * Returns main-trajectory steps that are genuinely still waiting for user input, excluding
         * stale waiting steps already superseded by later turns or responses.
         */
        public fun activeMainWaitingSteps(
            steps: List<CascadeStep>,
            ignoringStepIndices: Set<Int> = emptySet(),
        ): List<CascadeStep> {
            var hasWaiting = false
            for (i in steps.indices) {
                if (steps[i].isWaitingForUser) {
                    hasWaiting = true
                    break
                }
            }
            if (!hasWaiting) return emptyList()
            val out = ArrayList<CascadeStep>(2)
            for (i in steps.indices) {
                val step = steps[i]
                if (step.isWaitingForUser && !isSupersededWaitingStep(step, steps, ignoringStepIndices)) {
                    out.add(step)
                }
            }
            return out
        }

        private val HTTP_STATUS_CODE_REGEX = Regex("""\bHTTP\s+([45]\d{2})\b""", RegexOption.IGNORE_CASE)
        private val PAREN_STATUS_CODE_REGEX = Regex("""\(\s*code\s+([45]\d{2})\s*\)""", RegexOption.IGNORE_CASE)
        private val KEY_STATUS_CODE_REGEX = Regex("""\bcode\s*=\s*([45]\d{2})\b""", RegexOption.IGNORE_CASE)
        private val GRPC_PREFIX_REGEX = Regex("""^[A-Z][A-Z0-9_]{2,}(?:\s*\([^)]*\))?:\s*(.+)$""")
        private val HTTP_PREFIX_REGEX = Regex("""^HTTP\s+\d{3}[^:]*:\s*(.+)$""", RegexOption.IGNORE_CASE)
        private val HTTP_ONLY_LINE_REGEX = Regex("""^HTTP\s+\d{3}(?:\s+[A-Za-z][A-Za-z\s-]{1,32})?$""", RegexOption.IGNORE_CASE)
        private val RPC_DESC_REGEX = Regex("""\bdesc\s*=\s*(.+)$""", RegexOption.IGNORE_CASE)

        private fun isDiagnosticErrorChunk(chunk: String): Boolean {
            val trimmed = chunk.trim()
            if (trimmed.isEmpty()) return false
            if (trimmed.contains('\n')) return true
            return isDiagnosticBoundaryLine(trimmed) ||
                GRPC_PREFIX_REGEX.containsMatchIn(trimmed) ||
                PAREN_STATUS_CODE_REGEX.containsMatchIn(trimmed)
        }

        private fun isDiagnosticBoundaryLine(trimmedLine: String): Boolean {
            val lower = trimmedLine.lowercase()
            return lower.startsWith("sherlog:") ||
                lower.startsWith("traceid:") ||
                lower.startsWith("trace id:") ||
                lower.startsWith("headers:") ||
                lower.startsWith("rpc error:") ||
                lower.startsWith("stack trace:") ||
                lower.startsWith("stacktrace:") ||
                lower.startsWith("traceback") ||
                lower.startsWith("caused by:") ||
                lower.startsWith("request id:") ||
                lower.startsWith("{") ||
                HTTP_STATUS_CODE_REGEX.containsMatchIn(trimmedLine)
        }

        private fun isPureNoiseDiagnosticLine(trimmedLine: String): Boolean {
            val lower = trimmedLine.lowercase()
            if (lower.startsWith("sherlog:") ||
                lower.startsWith("traceid:") ||
                lower.startsWith("trace id:") ||
                lower.startsWith("headers:") ||
                lower.startsWith("stack trace:") ||
                lower.startsWith("stacktrace:") ||
                lower.startsWith("traceback") ||
                lower.startsWith("request id:") ||
                lower.startsWith("{") ||
                lower.startsWith("[") ||
                HTTP_ONLY_LINE_REGEX.matches(trimmedLine)
            ) {
                return true
            }
            if (lower.startsWith("rpc error:") && !RPC_DESC_REGEX.containsMatchIn(trimmedLine)) {
                return true
            }
            return false
        }

        private fun isGenericErrorHeadline(headline: String): Boolean {
            val normalized = headline.trim().trimEnd('.', '!', '。', '！').lowercase()
            return normalized == "agent execution terminated due to error" ||
                normalized.startsWith("agent execution terminated") ||
                normalized == "an error occurred" ||
                normalized == "an unknown error occurred" ||
                normalized == "unknown error" ||
                normalized == "error" ||
                normalized == "internal error" ||
                normalized == "execution failed" ||
                normalized == "request failed" ||
                normalized == "turn failed"
        }

        private fun cleanHumanReadableErrorReason(line: String): String? {
            var cleaned = line.trim()
            if (cleaned.isEmpty()) return null
            if (cleaned.lowercase().startsWith("rpc error:")) {
                cleaned = RPC_DESC_REGEX.find(cleaned)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            } else {
                GRPC_PREFIX_REGEX.matchEntire(cleaned)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    cleaned = it
                }
                HTTP_PREFIX_REGEX.matchEntire(cleaned)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    cleaned = it
                }
            }
            return cleaned.takeIf { it.isNotEmpty() && !isPureNoiseDiagnosticLine(it) }
        }

        private fun extractConciseStatusCode(text: String?): String? {
            if (text.isNullOrBlank()) return null
            val httpMatch = HTTP_STATUS_CODE_REGEX.find(text)?.groupValues?.getOrNull(1)
            if (httpMatch != null) return "HTTP $httpMatch"
            val parenMatch = PAREN_STATUS_CODE_REGEX.find(text)?.groupValues?.getOrNull(1)
            if (parenMatch != null) return "HTTP $parenMatch"
            val keyMatch = KEY_STATUS_CODE_REGEX.find(text)?.groupValues?.getOrNull(1)
            if (keyMatch != null) return "HTTP $keyMatch"
            return null
        }

        private fun isSyntheticPlaceholderMcp(mcp: McpToolCallPayload): Boolean {
            val server = mcp.serverName.trim().lowercase()
            val tool = mcp.toolName.trim().lowercase()
            val args = mcp.argumentsPreview.trim()
            val result = mcp.resultPreview?.trim().orEmpty()
            val plugin = mcp.pluginName?.trim().orEmpty()
            val placeholderServer = server.isEmpty() || server == "mcp"
            val placeholderTool = tool.isEmpty() || tool == "call" || tool == "tool"
            val emptyPayload = (args.isEmpty() || args == "{}") && result.isEmpty() && plugin.isEmpty()
            return placeholderServer && placeholderTool && emptyPayload
        }

        private fun hasBinaryWireControlChars(text: String): Boolean {
            for (ch in text) {
                val code = ch.code
                if (code < 0x20 || code == 0x7F || code == 0xFFFD) return true
            }
            return false
        }

        private fun isBrowserActionToken(token: String): Boolean {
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

        private fun extractProtoReadableStrings(bytes: ByteArray, depth: Int = 3): List<String> {
            if (bytes.isEmpty() || bytes.size > 65_536) return emptyList()
            var offset = 0
            val found = mutableListOf<Pair<Int, String>>()
            fun readVarint(): ULong? {
                var result = 0UL
                var shift = 0
                while (offset < bytes.size) {
                    val b = bytes[offset].toInt() and 0xFF
                    offset += 1
                    result = result or ((b and 0x7F).toULong() shl shift)
                    if ((b and 0x80) == 0) return result
                    shift += 7
                    if (shift >= 64) return null
                }
                return null
            }
            while (offset < bytes.size) {
                val tag = readVarint() ?: return emptyList()
                val fieldNumber = (tag shr 3).toInt()
                val wireType = (tag and 0x07UL).toInt()
                if (fieldNumber <= 0 || fieldNumber > 536_870_911) return emptyList()
                when (wireType) {
                    0 -> readVarint() ?: return emptyList()
                    1 -> {
                        if (offset + 8 > bytes.size) return emptyList()
                        offset += 8
                    }
                    2 -> {
                        val len = readVarint()?.toInt() ?: return emptyList()
                        if (len < 0 || offset + len > bytes.size) return emptyList()
                        val slice = bytes.copyOfRange(offset, offset + len)
                        offset += len
                        if (fieldNumber in 1..32 && slice.isNotEmpty()) {
                            val str = try {
                                slice.decodeToString(throwOnInvalidSequence = true)
                            } catch (_: Throwable) {
                                null
                            }?.trim()
                            if (str != null && str.length >= 2 && !hasBinaryWireControlChars(str)) {
                                found.add(fieldNumber to str)
                            } else if (depth > 0) {
                                for (sub in extractProtoReadableStrings(slice, depth - 1)) {
                                    found.add(fieldNumber to sub)
                                }
                            }
                        }
                    }
                    5 -> {
                        if (offset + 4 > bytes.size) return emptyList()
                        offset += 4
                    }
                    else -> return emptyList()
                }
            }
            return found.sortedBy { it.first }.map { it.second }.distinct()
        }

        private fun extractCleanTokensFromCorruptedWireText(toolName: String, serverName: String): List<String> {
            val protoTokens = extractProtoReadableStrings(toolName.encodeToByteArray(), depth = 3)
            if (protoTokens.isNotEmpty()) return protoTokens
            val fallback = mutableListOf<String>()
            val combined = buildString {
                if (serverName.isNotBlank() && !serverName.equals("mcp", ignoreCase = true)) {
                    append(serverName).append('\n')
                }
                append(toolName)
            }
            val current = StringBuilder()
            fun flush() {
                val token = current.toString().trim()
                if (token.length >= 2) fallback.add(token)
                current.clear()
            }
            for (ch in combined) {
                val code = ch.code
                if (code < 0x20 || code == 0x7F || code == 0xFFFD) {
                    flush()
                } else {
                    current.append(ch)
                }
            }
            flush()
            return fallback.distinct()
        }

        public fun isGenericRawTypeName(rawTypeName: String?): Boolean {
            val upper = rawTypeName?.trim()?.uppercase().orEmpty()
            return upper == "CORTEX_STEP_TYPE_GENERIC" ||
                upper == "GENERIC" ||
                upper == "CORTEX_STEP_TYPE_GENERIC_TOOL" ||
                upper == "GENERIC_TOOL"
        }

        public fun isInternalHousekeepingRawTypeName(rawTypeName: String?): Boolean {
            val upper = rawTypeName?.trim()?.uppercase().orEmpty()
            if (upper.isEmpty()) return false
            return upper.contains("CHECKPOINT") ||
                upper.contains("EPHEMERAL_MESSAGE") ||
                upper.contains("SYSTEM_MESSAGE") ||
                upper.contains("SYSTEM_PROMPT") ||
                upper.contains("INTERNAL_MESSAGE") ||
                upper.contains("CONVERSATION_HISTORY") ||
                upper.contains("CODE_ACKNOWLEDGEMENT") ||
                upper.contains("COMMAND_STATUS") ||
                upper.contains("KNOWLEDGE_ARTIFACTS") ||
                upper.contains("METADATA") ||
                upper.contains("UPDATE_FOCUS") ||
                upper.contains("UPDATE_STEPS")
        }

        public fun isInternalSystemMessageEnvelope(summary: String?): Boolean {
            val trimmed = summary?.trim().orEmpty()
            if (trimmed.isEmpty()) return false
            val lower = trimmed.lowercase()
            return lower.startsWith("[message]") &&
                (lower.contains("sender=system") || lower.contains("priority=message_priority_"))
        }

        /**
         * Canonicalizes a trajectory step list by deduplicating by `stepIndex` (preserving valid
         * timestamps when a newer update omits `createdAtEpochMs`) and sorting strictly ascending
         * by `stepIndex`. Guarantees deterministic message order and prevents duplicate-key crashes
         * or view reuse glitches in Compose/SwiftUI lists.
         */
        public fun canonicalizeSteps(steps: List<CascadeStep>): List<CascadeStep> {
            if (steps.size <= 1) return steps
            var alreadyCanonical = true
            for (i in 1 until steps.size) {
                if (steps[i].stepIndex <= steps[i - 1].stepIndex) {
                    alreadyCanonical = false
                    break
                }
            }
            if (alreadyCanonical) return steps
            val byIndex = LinkedHashMap<Int, CascadeStep>(steps.size)
            for (step in steps) {
                val prev = byIndex[step.stepIndex]
                byIndex[step.stepIndex] = if (step.createdAtEpochMs <= 0L && prev != null && prev.createdAtEpochMs > 0L) {
                    step.copy(createdAtEpochMs = prev.createdAtEpochMs)
                } else {
                    step
                }
            }
            return byIndex.values.sortedBy { it.stepIndex }
        }

        /**
         * Detects corrupted/mis-indexed cached trajectories (duplicate or non-ascending `stepIndex`,
         * or a >5-minute backward timestamp jump between consecutive user/assistant turns) so the
         * sync layer can automatically self-heal with a clean full fetch instead of trusting stale cache.
         */
        public fun hasSuspiciousStepOrdering(steps: List<CascadeStep>): Boolean {
            if (steps.size <= 1) return false
            for (i in 1 until steps.size) {
                if (steps[i].stepIndex <= steps[i - 1].stepIndex) return true
            }
            var maxSeenTurnTs = 0L
            for (step in steps) {
                val ts = step.createdAtEpochMs
                if (ts <= 1_000_000_000_000L) continue
                val isMajorTurnStep = step.type == CortexStepType.USER_INPUT ||
                    ((step.type == CortexStepType.PLANNER_RESPONSE || step.type == CortexStepType.NOTIFY_USER) &&
                        !step.plannerResponse?.response.isNullOrBlank())
                if (!isMajorTurnStep) continue
                if (maxSeenTurnTs > 0L && ts + 300_000L < maxSeenTurnTs) {
                    return true
                }
                if (ts > maxSeenTurnTs) {
                    maxSeenTurnTs = ts
                }
            }
            return false
        }

        /**
         * Returns `true` when [steps] contains at least 2 steps with strictly consecutive server
         * indices `base, base + 1, ..., base + size - 1` (`base >= 0`), whether starting at step 0
         * or a server-hydrated tail slice (`base > 0`).
         */
        public fun hasContiguousStepRange(steps: List<CascadeStep>): Boolean {
            if (steps.size < 2) return false
            val base = steps.first().stepIndex
            if (base < 0) return false
            if (steps.last().stepIndex != base + steps.size - 1) return false
            for (i in 1 until steps.size) {
                if (steps[i].stepIndex != base + i) return false
            }
            return true
        }

        /** Only ignore older holes if the entire recent window is ordered and already present. */
        public fun sparseTailStart(steps: List<CascadeStep>, knownCount: Int): Int? {
            val start = steps.size - 20
            if (start <= 0 || knownCount <= 0 || knownCount < steps.last().stepIndex + 1) return null
            if (!hasContiguousStepRange(steps.subList(start, steps.size))) return null
            for (i in 0 until start) {
                if (steps[i].stepIndex < 0 || steps[i].stepIndex >= steps[i + 1].stepIndex) return null
            }
            return start
        }

        /**
         * Returns the highest server step count covered by [steps] (`max(size, last.stepIndex + 1)`),
         * so tail-cached slices (`790..837`) accurately compare against `summary.stepCount` (`838`).
         */
        public fun coveredStepExtent(steps: List<CascadeStep>): Int {
            if (steps.isEmpty()) return 0
            val lastIdx = steps.last().stepIndex
            return if (lastIdx >= 0) maxOf(steps.size, lastIdx + 1) else steps.size
        }

        /**
         * Returns `true` when [steps] is a healthy server-hydrated contiguous tail slice
         * (`first.stepIndex > 0`, `size >= 2`, renderable chat content, not an optimistic-only
         * `USER_INPUT` stub). Used to distinguish on-demand earlier history from incomplete stubs.
         */
        public fun isHydratedTailSlice(steps: List<CascadeStep>): Boolean {
            if (!hasContiguousStepRange(steps)) return false
            if (steps.first().stepIndex <= 0) return false
            if (steps.all { it.type == CortexStepType.USER_INPUT }) return false
            return steps.any { it.hasRenderableChatContent }
        }

        /**
         * Returns the genuinely active trailing step in the latest turn, if any.
         *
         * Historical mid-turn steps occasionally retain `IN_PROGRESS` / `PENDING` on Desktop even
         * after subsequent tool calls or a completed assistant reply have landed. This helper inspects
         * ONLY the trailing edge (the final meaningful step, or the trailing contiguous groupable
         * evidence block when tools execute in parallel) so buried zombie steps never hijack UI state.
         */
        public fun activeTrailingStep(steps: List<CascadeStep>): CascadeStep? {
            if (steps.isEmpty()) return null
            val lastUserIdx = steps.indexOfLast { it.type == CortexStepType.USER_INPUT }
            val turnTail = if (lastUserIdx >= 0) steps.subList(lastUserIdx + 1, steps.size) else steps
            val meaningfulTail = turnTail.filter { !it.isInternalHousekeepingStep }
            val lastMeaningful = meaningfulTail.lastOrNull() ?: return null
            if (lastMeaningful.isErrorMessageStep ||
                lastMeaningful.status == CortexStepStatus.CANCELLED
            ) {
                return null
            }
            if ((lastMeaningful.type == CortexStepType.PLANNER_RESPONSE ||
                    lastMeaningful.type == CortexStepType.NOTIFY_USER) &&
                lastMeaningful.status == CortexStepStatus.DONE &&
                !lastMeaningful.plannerResponse?.response.isNullOrBlank()
            ) {
                return null
            }
            fun isStepActive(step: CascadeStep): Boolean =
                step.status == CortexStepStatus.IN_PROGRESS ||
                    (step.status == CortexStepStatus.PENDING && !step.isQueuedInOutbox)

            if (isStepActive(lastMeaningful)) {
                return lastMeaningful
            }
            val isTrailingEvidence = (lastMeaningful.type.isGroupableEvidenceStep || lastMeaningful.isGenericToolStep) &&
                !lastMeaningful.isWaitingForUser &&
                lastMeaningful.requestedInteraction == null
            if (!isTrailingEvidence) return null
            for (idx in meaningfulTail.lastIndex - 1 downTo 0) {
                val candidate = meaningfulTail[idx]
                val sameEvidenceBlock = (candidate.type.isGroupableEvidenceStep || candidate.isGenericToolStep) &&
                    !candidate.isWaitingForUser &&
                    candidate.requestedInteraction == null
                if (!sameEvidenceBlock) break
                if (isStepActive(candidate)) return candidate
            }
            return null
        }

        public fun hasActiveTrailingStep(steps: List<CascadeStep>): Boolean =
            activeTrailingStep(steps) != null

        /**
         * Returns `true` when [steps] has an active trailing step that is NOT obviously stale
         * compared to [nowEpochMs] (default threshold 120s). Used when an authoritative server
         * summary already reports `IDLE`/`DONE` so a 90-minute-old zombie step cannot flip an
         * idle conversation back into `Running`.
         */
        public fun hasFreshActiveTrailingStep(
            steps: List<CascadeStep>,
            nowEpochMs: Long,
            maxStaleAgeMs: Long = 120_000L,
        ): Boolean {
            val active = activeTrailingStep(steps) ?: return false
            val ts = active.createdAtEpochMs
            if (ts <= 1_000_000_000_000L) return true
            return (nowEpochMs - ts) <= maxStaleAgeMs
        }

        /**
         * Returns the 0-based list index of the earliest non-outbox step that is still in a
         * non-terminal state (`IN_PROGRESS`, `PENDING`, `WAITING`, or `BLOCKED`), or `-1` if all
         * steps have settled. Incremental delta sync and tail-window stream subscriptions backtrack
         * to this index so async/background steps that finish after newer steps are appended never
         * stay stuck at `IN_PROGRESS` in memory or cache.
         */
        public fun earliestNonTerminalStepIndex(steps: List<CascadeStep>): Int =
            steps.indexOfFirst { step ->
                !step.isQueuedInOutbox && (
                    step.status == CortexStepStatus.IN_PROGRESS ||
                        step.status == CortexStepStatus.PENDING ||
                        step.status == CortexStepStatus.WAITING ||
                        step.status == CortexStepStatus.BLOCKED
                    )
            }

        /**
         * Returns the **server absolute `stepIndex`** of the earliest non-outbox step that is still
         * non-terminal (`IN_PROGRESS`, `PENDING`, `WAITING`, or `BLOCKED`), or `null` if all steps
         * have settled. Unlike [earliestNonTerminalStepIndex] (which returns the 0-based local list
         * position for array indexing), this value is safe to pass directly to server RPC page bounds
         * (`initialStepsPageBounds.startIndex`, `stepOffset`) even when `steps` is a tail slice
         * starting at `stepIndex > 0` or contains disjoint cached intervals.
         */
        public fun earliestNonTerminalServerStepIndex(steps: List<CascadeStep>): Int? =
            steps.asSequence()
                .filter { step ->
                    !step.isQueuedInOutbox && (
                        step.status == CortexStepStatus.IN_PROGRESS ||
                            step.status == CortexStepStatus.PENDING ||
                            step.status == CortexStepStatus.WAITING ||
                            step.status == CortexStepStatus.BLOCKED
                        )
                }
                .minOfOrNull { it.stepIndex }

        /**
         * Computes the safe **absolute server `stepIndex`** to anchor incremental delta sync from,
         * even when [steps] is a tail cache starting at `stepIndex > 0` (e.g. `[3601..3700]`) or
         * contains gaps. Never returns a 0-based array offset (`50`) in place of an absolute
         * server index (`3651`).
         */
        public fun incrementalSyncAnchorServerStepIndex(
            steps: List<CascadeStep>,
            defaultBacktrackSteps: Int = 1,
            maxNonTerminalBacktrack: Int = 200,
        ): Int? {
            val confirmed = steps.filter { !it.isQueuedInOutbox && it.stepIndex >= 0 }
            if (confirmed.isEmpty()) return null
            val minIndex = confirmed.minOf { it.stepIndex }
            val maxIndex = confirmed.maxOf { it.stepIndex }
            val defaultAnchor = maxOf(minIndex, maxIndex - defaultBacktrackSteps.coerceAtLeast(0))
            val earliestNonTerminal = earliestNonTerminalServerStepIndex(confirmed)
            if (earliestNonTerminal != null && earliestNonTerminal < defaultAnchor) {
                val boundedFloor = maxOf(minIndex, maxIndex - maxNonTerminalBacktrack.coerceAtLeast(1))
                return maxOf(earliestNonTerminal, boundedFloor)
            }
            return defaultAnchor
        }

        /**
         * Computes maximal contiguous `[startIndex, endIndexExclusive)` intervals covered by
         * confirmed server steps (`stepIndex >= 0 && !isQueuedInOutbox`).
         *
         * Fast-paths already-sorted step lists in a single O(N) pass with zero intermediate
         * collections/sorting; falls back to distinct+sort only if an out-of-order index is seen.
         */
        public fun coveredStepIntervals(steps: List<CascadeStep>): List<StepInterval> {
            if (steps.isEmpty()) return emptyList()
            val fastOut = mutableListOf<StepInterval>()
            var start = -1
            var prev = -1
            var outOfOrder = false
            for (i in steps.indices) {
                val step = steps[i]
                if (step.isQueuedInOutbox || step.stepIndex < 0) continue
                val cur = step.stepIndex
                if (start < 0) {
                    start = cur
                    prev = cur
                } else if (cur == prev) {
                    continue
                } else if (cur == prev + 1) {
                    prev = cur
                } else if (cur > prev + 1) {
                    fastOut.add(StepInterval(start, prev + 1))
                    start = cur
                    prev = cur
                } else {
                    outOfOrder = true
                    break
                }
            }
            if (!outOfOrder) {
                if (start >= 0) {
                    fastOut.add(StepInterval(start, prev + 1))
                }
                return fastOut
            }
            val indices = steps
                .asSequence()
                .filter { !it.isQueuedInOutbox && it.stepIndex >= 0 }
                .map { it.stepIndex }
                .distinct()
                .sorted()
                .toList()
            if (indices.isEmpty()) return emptyList()
            val out = mutableListOf<StepInterval>()
            var s = indices[0]
            var p = indices[0]
            for (i in 1 until indices.size) {
                val cur = indices[i]
                if (cur == p + 1) {
                    p = cur
                } else {
                    out.add(StepInterval(s, p + 1))
                    s = cur
                    p = cur
                }
            }
            out.add(StepInterval(s, p + 1))
            return out
        }

        /**
         * Computes missing `[startIndex, endIndexExclusive)` gaps within `[0, totalStepCount)`.
         */
        public fun missingStepIntervals(
            steps: List<CascadeStep>,
            totalStepCount: Int,
        ): List<StepInterval> {
            if (totalStepCount <= 0) return emptyList()
            val covered = coveredStepIntervals(steps)
            if (covered.isEmpty()) return listOf(StepInterval(0, totalStepCount))
            val gaps = mutableListOf<StepInterval>()
            var cursor = 0
            for (interval in covered) {
                if (interval.startIndex >= totalStepCount) break
                val clampedStart = interval.startIndex.coerceAtLeast(0)
                val clampedEnd = interval.endIndexExclusive.coerceAtMost(totalStepCount)
                if (clampedStart > cursor) {
                    gaps.add(StepInterval(cursor, clampedStart))
                }
                if (clampedEnd > cursor) {
                    cursor = clampedEnd
                }
            }
            if (cursor < totalStepCount) {
                gaps.add(StepInterval(cursor, totalStepCount))
            }
            return gaps
        }

        /**
         * Returns `true` when every server index in `[startIndex, endIndexExclusive)` is already
         * covered by confirmed server steps in [steps].
         */
        public fun isStepRangeCovered(
            steps: List<CascadeStep>,
            startIndex: Int,
            endIndexExclusive: Int,
        ): Boolean {
            if (endIndexExclusive <= startIndex) return true
            val safeStart = startIndex.coerceAtLeast(0)
            return coveredStepIntervals(steps).any { it.startIndex <= safeStart && it.endIndexExclusive >= endIndexExclusive }
        }

        /**
         * Returns the oldest absolute server step index contiguously covered by [steps] walking
         * backward from [beforeStepIndex], stopping immediately at the first uncached gap.
         *
         * Example: if [steps] covers `[3500, 3574)` and `[3601, 3701)`, then:
         * - `contiguousFloorBefore(steps, 3651) == 3601` (stops at gap `[3574, 3601)`)
         * - `contiguousFloorBefore(steps, 3601) == 3601` (gap immediately before `3601`)
         */
        public fun contiguousFloorBefore(
            steps: List<CascadeStep>,
            beforeStepIndex: Int,
        ): Int {
            val safeBefore = beforeStepIndex.coerceAtLeast(0)
            if (safeBefore <= 0) return 0
            val covered = coveredStepIntervals(steps)
            val containing = covered.lastOrNull {
                it.startIndex < safeBefore && it.endIndexExclusive >= safeBefore
            } ?: return safeBefore
            return containing.startIndex.coerceAtLeast(0)
        }

        /**
         * Computes the highest missing `[startIndex, endIndexExclusive)` interval within the
         * requested window `[max(0, beforeStepIndex - pageSize), beforeStepIndex)`.
         * Returns `null` when that entire window is already covered by [steps] (0-RTT cache hit).
         */
        public fun nextMissingRangeBefore(
            steps: List<CascadeStep>,
            beforeStepIndex: Int,
            pageSize: Int,
        ): StepInterval? {
            if (beforeStepIndex <= 0) return null
            val boundedSize = pageSize.coerceAtLeast(1)
            val windowStart = (beforeStepIndex - boundedSize).coerceAtLeast(0)
            val missing = missingStepIntervals(steps, totalStepCount = beforeStepIndex)
            val highestGapInWindow = missing.lastOrNull { it.endIndexExclusive > windowStart } ?: return null
            val endExclusive = highestGapInWindow.endIndexExclusive.coerceAtMost(beforeStepIndex)
            val start = maxOf(windowStart, highestGapInWindow.startIndex)
            if (endExclusive <= start) return null
            return StepInterval(startIndex = start, endIndexExclusive = endExclusive)
        }

        private fun statusProgressionRank(status: CortexStepStatus): Int = when (status) {
            CortexStepStatus.UNSPECIFIED -> 0
            CortexStepStatus.PENDING -> 1
            CortexStepStatus.IN_PROGRESS -> 2
            CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> 3
            CortexStepStatus.DONE, CortexStepStatus.ERROR, CortexStepStatus.CANCELLED -> 4
        }

        private fun pickRicherText(existing: String?, incoming: String?, allowReplace: Boolean): String? {
            val existingTrim = existing?.trim().orEmpty()
            val incomingTrim = incoming?.trim().orEmpty()
            if (existingTrim.isEmpty()) return incoming
            if (incomingTrim.isEmpty()) return existing
            if (allowReplace) return incoming
            if (existingTrim == incomingTrim) return incoming
            if (incomingTrim.length > existingTrim.length) return incoming
            if (existingTrim.startsWith(incomingTrim) || existingTrim.contains(incomingTrim)) return existing
            return existing
        }

        private fun mergePlannerPayload(
            existing: PlannerResponsePayload?,
            incoming: PlannerResponsePayload?,
            allowReplace: Boolean,
        ): PlannerResponsePayload? {
            if (existing == null) return incoming
            if (incoming == null) return existing
            val mergedResponse = pickRicherText(existing.response, incoming.response, allowReplace).orEmpty()
            val mergedThinking = pickRicherText(existing.thinking, incoming.thinking, allowReplace)
            val mergedDuration = incoming.thinkingDurationSeconds ?: existing.thinkingDurationSeconds
            val mergedMessageId = incoming.messageId?.takeIf { it.isNotBlank() } ?: existing.messageId
            val mergedFiles = when {
                incoming.referencedFiles.size >= existing.referencedFiles.size && incoming.referencedFiles.isNotEmpty() ->
                    incoming.referencedFiles
                existing.referencedFiles.isNotEmpty() -> existing.referencedFiles
                else -> incoming.referencedFiles
            }
            return incoming.copy(
                response = mergedResponse,
                thinking = mergedThinking,
                thinkingDurationSeconds = mergedDuration,
                messageId = mergedMessageId,
                referencedFiles = mergedFiles,
            )
        }

        private fun mergeRunCommandPayload(
            existing: RunCommandPayload?,
            incoming: RunCommandPayload?,
            allowReplace: Boolean,
        ): RunCommandPayload? {
            if (existing == null) return incoming
            if (incoming == null) return existing
            val sameCommand = existing.commandId == incoming.commandId ||
                existing.commandLine.trim() == incoming.commandLine.trim()
            if (allowReplace && !sameCommand) return incoming
            val output = pickRicherText(existing.outputPreview, incoming.outputPreview, allowReplace = allowReplace && !incoming.outputPreview.isNullOrBlank())
            val summary = pickRicherText(existing.summary, incoming.summary, allowReplace = allowReplace && !incoming.summary.isNullOrBlank())
            return incoming.copy(
                commandId = incoming.commandId.ifBlank { existing.commandId },
                commandLine = incoming.commandLine.ifBlank { existing.commandLine },
                proposedCommandLine = incoming.proposedCommandLine?.takeIf { it.isNotBlank() } ?: existing.proposedCommandLine,
                cwd = incoming.cwd.ifBlank { existing.cwd },
                exitCode = incoming.exitCode ?: existing.exitCode,
                outputPreview = output,
                durationMs = incoming.durationMs ?: existing.durationMs,
                summary = summary,
            )
        }

        private fun mergeCodeActionPayload(
            existing: CodeActionPayload?,
            incoming: CodeActionPayload?,
            allowReplace: Boolean,
        ): CodeActionPayload? {
            if (existing == null) return incoming
            if (incoming == null) return existing
            val targetUri = when {
                incoming.hasResolvedFilePath -> incoming.targetFileUri
                existing.hasResolvedFilePath -> existing.targetFileUri
                else -> incoming.targetFileUri.ifBlank { existing.targetFileUri }
            }
            val desc = when {
                incoming.hasMeaningfulDescription && (allowReplace || incoming.description.length >= existing.description.length || !existing.hasMeaningfulDescription) ->
                    incoming.description
                existing.hasMeaningfulDescription -> existing.description
                else -> incoming.description.ifBlank { existing.description }
            }
            val diffLines = when {
                incoming.diffPreviewLines.isNotEmpty() && (allowReplace || incoming.diffPreviewLines.size >= existing.diffPreviewLines.size) ->
                    incoming.diffPreviewLines
                existing.diffPreviewLines.isNotEmpty() -> existing.diffPreviewLines
                else -> incoming.diffPreviewLines
            }
            val fileContent = pickRicherText(
                existing.fileContent,
                incoming.fileContent,
                allowReplace = allowReplace && !incoming.fileContent.isNullOrBlank(),
            )
            return incoming.copy(
                targetFileUri = targetUri,
                description = desc,
                additions = if (incoming.additions == 0 && existing.additions > 0 && incoming.diffPreviewLines.isEmpty()) existing.additions else incoming.additions,
                deletions = if (incoming.deletions == 0 && existing.deletions > 0 && incoming.diffPreviewLines.isEmpty()) existing.deletions else incoming.deletions,
                isArtifactFile = incoming.isArtifactFile || existing.isArtifactFile,
                startLine = incoming.startLine ?: existing.startLine,
                endLine = incoming.endLine ?: existing.endLine,
                diffPreviewLines = diffLines,
                fileContent = fileContent,
                isUserFacingArtifact = incoming.isUserFacingArtifact ?: existing.isUserFacingArtifact,
            )
        }

        private fun mergeViewFilePayload(
            existing: ViewFilePayload?,
            incoming: ViewFilePayload?,
            allowReplace: Boolean,
        ): ViewFilePayload? {
            if (existing == null) return incoming
            if (incoming == null) return existing
            return incoming.copy(
                fileUri = incoming.fileUri.ifBlank { existing.fileUri },
                fileContent = pickRicherText(
                    existing.fileContent,
                    incoming.fileContent,
                    allowReplace = allowReplace && !incoming.fileContent.isNullOrBlank(),
                ),
            )
        }

        /**
         * Resolves a step-level conflict for the same `stepIndex` without losing timestamps, local
         * media attachments, repaired tool details, or in-place body growth.
         *
         * When [allowOverwriteSameOrLowerRichness] is `false` (used for `EARLIER_PAGE` and
         * `DETAIL_REPAIR`), existing richer text, higher status progression, interactions, and
         * repaired payloads are NEVER downgraded to older or empty values.
         */
        public fun selectRicherStep(
            existing: CascadeStep,
            incoming: CascadeStep,
            allowOverwriteSameOrLowerRichness: Boolean = false,
        ): CascadeStep {
            val timestamp = if (incoming.createdAtEpochMs <= 0L && existing.createdAtEpochMs > 0L) {
                existing.createdAtEpochMs
            } else {
                incoming.createdAtEpochMs
            }
            val mediaMerged = if (existing.type == CortexStepType.USER_INPUT || incoming.type == CortexStepType.USER_INPUT) {
                StepMediaAttachment.mergeUserStepAttachments(remote = incoming, local = existing)
            } else {
                incoming
            }
            val sameExecution = incoming.type == existing.type && incoming.cascadeId == existing.cascadeId &&
                incoming.stepIndex == existing.stepIndex &&
                (incoming.executionId == null || existing.executionId == null || incoming.executionId == existing.executionId)
            if (allowOverwriteSameOrLowerRichness) {
                val preservePlannerIfEmpty = existing.plannerResponse != null &&
                    !existing.plannerResponse.response.isBlank() &&
                    mediaMerged.type == existing.type &&
                    mediaMerged.status == existing.status &&
                    mediaMerged.plannerResponse?.response.isNullOrBlank()
                val mergedPlanner = if (preservePlannerIfEmpty) {
                    mergePlannerPayload(existing.plannerResponse, mediaMerged.plannerResponse, allowReplace = false)
                } else {
                    mediaMerged.plannerResponse
                }
                val mergedRunCmd = if (mediaMerged.type == existing.type) {
                    mergeRunCommandPayload(existing.runCommand, mediaMerged.runCommand, allowReplace = true)
                } else {
                    mediaMerged.runCommand
                }
                val mergedCodeAct = if (mediaMerged.type == existing.type) {
                    mergeCodeActionPayload(existing.codeAction, mediaMerged.codeAction, allowReplace = true)
                } else {
                    mediaMerged.codeAction
                }
                val mergedView = if (mediaMerged.type == existing.type) {
                    mergeViewFilePayload(existing.viewFile, mediaMerged.viewFile, allowReplace = true)
                } else {
                    mediaMerged.viewFile
                }
                val mergedMcp = if (mediaMerged.type == existing.type && existing.mcpToolCall != null && mediaMerged.mcpToolCall != null) {
                    mediaMerged.mcpToolCall.copy(
                        resultPreview = mediaMerged.mcpToolCall.resultPreview?.takeIf { it.isNotBlank() }
                            ?: existing.mcpToolCall.resultPreview,
                        pluginName = mediaMerged.mcpToolCall.pluginName?.takeIf { it.isNotBlank() }
                            ?: existing.mcpToolCall.pluginName,
                    )
                } else {
                    mediaMerged.mcpToolCall
                }
                return mediaMerged.copy(
                    executionId = incoming.executionId ?: existing.executionId.takeIf { sameExecution },
                    toolSummary = incoming.toolSummary ?: existing.toolSummary.takeIf { sameExecution },
                    toolAction = incoming.toolAction ?: existing.toolAction.takeIf { sameExecution },
                    completedAtEpochMs = if (sameExecution && incoming.completedAtEpochMs == 0L) existing.completedAtEpochMs else incoming.completedAtEpochMs,
                    movedToBackgroundAtEpochMs = if (sameExecution && incoming.movedToBackgroundAtEpochMs == 0L) existing.movedToBackgroundAtEpochMs else incoming.movedToBackgroundAtEpochMs,
                    createdAtEpochMs = timestamp,
                    plannerResponse = mergedPlanner,
                    runCommand = mergedRunCmd,
                    codeAction = mergedCodeAct,
                    viewFile = mergedView,
                    mcpToolCall = mergedMcp,
                )
            }

            // Strict non-downgrading upgrade path (EARLIER_PAGE / DETAIL_REPAIR):
            val resolvedType = if (mediaMerged.type == CortexStepType.UNSPECIFIED && existing.type != CortexStepType.UNSPECIFIED) {
                existing.type
            } else {
                mediaMerged.type
            }
            val resolvedStatus = if (statusProgressionRank(existing.status) > statusProgressionRank(mediaMerged.status)) {
                existing.status
            } else {
                mediaMerged.status
            }
            val resolvedUserInput = pickRicherText(existing.userInput, mediaMerged.userInput, allowReplace = false)
            val resolvedUserInputItems = when {
                mediaMerged.userInputItems.size >= existing.userInputItems.size && mediaMerged.userInputItems.isNotEmpty() ->
                    mediaMerged.userInputItems
                existing.userInputItems.isNotEmpty() -> existing.userInputItems
                else -> mediaMerged.userInputItems
            }
            val resolvedPlanner = mergePlannerPayload(existing.plannerResponse, mediaMerged.plannerResponse, allowReplace = false)
            val resolvedRunCmd = mergeRunCommandPayload(existing.runCommand, mediaMerged.runCommand, allowReplace = false)
            val resolvedCodeAct = mergeCodeActionPayload(existing.codeAction, mediaMerged.codeAction, allowReplace = false)
            val resolvedView = mergeViewFilePayload(existing.viewFile, mediaMerged.viewFile, allowReplace = false)
            val resolvedError = when {
                existing.errorMessage == null -> mediaMerged.errorMessage
                mediaMerged.errorMessage == null -> existing.errorMessage
                else -> mediaMerged.errorMessage.copy(
                    message = pickRicherText(existing.errorMessage.message, mediaMerged.errorMessage.message, allowReplace = false).orEmpty(),
                    detail = pickRicherText(existing.errorMessage.detail, mediaMerged.errorMessage.detail, allowReplace = false),
                    errorCode = mediaMerged.errorMessage.errorCode?.takeIf { it.isNotBlank() } ?: existing.errorMessage.errorCode,
                )
            }
            val resolvedInteraction = when {
                existing.requestedInteraction != null && mediaMerged.requestedInteraction == null -> existing.requestedInteraction
                else -> mediaMerged.requestedInteraction ?: existing.requestedInteraction
            }
            val resolvedMcp = when {
                existing.mcpToolCall == null -> mediaMerged.mcpToolCall
                mediaMerged.mcpToolCall == null -> existing.mcpToolCall
                else -> mediaMerged.mcpToolCall.copy(
                    resultPreview = pickRicherText(existing.mcpToolCall.resultPreview, mediaMerged.mcpToolCall.resultPreview, allowReplace = false),
                    pluginName = mediaMerged.mcpToolCall.pluginName?.takeIf { it.isNotBlank() } ?: existing.mcpToolCall.pluginName,
                    argumentsPreview = pickRicherText(existing.mcpToolCall.argumentsPreview, mediaMerged.mcpToolCall.argumentsPreview, allowReplace = false).orEmpty(),
                )
            }
            return mediaMerged.copy(
                type = resolvedType,
                status = resolvedStatus,
                executionId = incoming.executionId ?: existing.executionId.takeIf { sameExecution },
                toolSummary = incoming.toolSummary ?: existing.toolSummary.takeIf { sameExecution },
                toolAction = incoming.toolAction ?: existing.toolAction.takeIf { sameExecution },
                completedAtEpochMs = if (sameExecution && incoming.completedAtEpochMs == 0L) existing.completedAtEpochMs else incoming.completedAtEpochMs,
                movedToBackgroundAtEpochMs = if (sameExecution && incoming.movedToBackgroundAtEpochMs == 0L) existing.movedToBackgroundAtEpochMs else incoming.movedToBackgroundAtEpochMs,
                createdAtEpochMs = timestamp,
                userInput = resolvedUserInput,
                userInputItems = resolvedUserInputItems,
                plannerResponse = resolvedPlanner,
                taskBoundary = mediaMerged.taskBoundary ?: existing.taskBoundary,
                runCommand = resolvedRunCmd,
                codeAction = resolvedCodeAct,
                viewFile = resolvedView,
                search = mediaMerged.search ?: existing.search,
                errorMessage = resolvedError,
                requestedInteraction = resolvedInteraction,
                recordedExecutionMode = mediaMerged.recordedExecutionMode ?: existing.recordedExecutionMode,
                recordedModelId = mediaMerged.recordedModelId ?: existing.recordedModelId,
                subagent = mediaMerged.subagent ?: existing.subagent,
                dynamicWorkflow = mediaMerged.dynamicWorkflow ?: existing.dynamicWorkflow,
                swarmBoard = mediaMerged.swarmBoard ?: existing.swarmBoard,
                mcpToolCall = resolvedMcp,
                voiceSummary = mediaMerged.voiceSummary ?: existing.voiceSummary,
                rawTypeName = mediaMerged.rawTypeName?.takeIf { it.isNotBlank() } ?: existing.rawTypeName,
                fallbackSummary = pickRicherText(existing.fallbackSummary, mediaMerged.fallbackSummary, allowReplace = false),
                sourceTrajectoryId = mediaMerged.sourceTrajectoryId ?: existing.sourceTrajectoryId,
                sourceStepIndex = mediaMerged.sourceStepIndex ?: existing.sourceStepIndex,
                sourceCascadeId = mediaMerged.sourceCascadeId ?: existing.sourceCascadeId,
                subagentRole = mediaMerged.subagentRole ?: existing.subagentRole,
                subagentTypeName = mediaMerged.subagentTypeName ?: existing.subagentTypeName,
                focusUpdate = mediaMerged.focusUpdate?.takeIf { it.isNotBlank() } ?: existing.focusUpdate,
                stepPlan = mediaMerged.stepPlan ?: existing.stepPlan,
            )
        }

        /**
         * Returns the maximal contiguous trailing segment of [steps] ending at `steps.last().stepIndex`
         * so visible chat timelines never fake contiguity across uncached historical gaps.
         */
        public fun contiguousTailSegment(steps: List<CascadeStep>): List<CascadeStep> {
            val canonical = canonicalizeSteps(steps)
            if (canonical.size <= 1) return canonical
            var cutIdx = canonical.lastIndex
            while (cutIdx > 0 && canonical[cutIdx].stepIndex == canonical[cutIdx - 1].stepIndex + 1) {
                cutIdx -= 1
            }
            return if (cutIdx == 0) canonical else canonical.subList(cutIdx, canonical.size)
        }

        /**
         * Explicit, write-semantics-governed trajectory merge.
         *
         * Enforces the P0 data-consistency invariant:
         * - [StepWriteSemantics.EARLIER_PAGE] may ONLY supplement [approvedInterval] (fills holes
         *   and upgrades richer content); it has ZERO authority to delete, rollback, or truncate
         *   steps outside [approvedInterval] even if [totalLengthHint] is smaller.
         * - [StepWriteSemantics.DETAIL_REPAIR] only upgrades matching existing indices inside
         *   [approvedInterval] and never deletes or downgrades.
         * - [StepWriteSemantics.TAIL_REFRESH] / [StepWriteSemantics.LIVE_DELTA] never truncate
         *   confirmed steps and preserve repaired details and earlier prefix.
         * - [StepWriteSemantics.AUTHORITATIVE_SNAPSHOT] adopts a clean newer tail across a large
         *   stale-cache gap without middle holes, but never wipes a newer tail with an older slice.
         * - [StepWriteSemantics.ROLLBACK] authoritatively truncates indices `>= totalLengthHint`.
         */
        public fun mergeStepSlicesWithSemantics(
            existing: List<CascadeStep>,
            incoming: List<CascadeStep>,
            writeSemantics: StepWriteSemantics,
            approvedInterval: StepInterval? = null,
            totalLengthHint: Int? = null,
        ): StepSliceMergeResult {
            val canonicalExisting = canonicalizeSteps(existing)
            val canonicalIncoming = canonicalizeSteps(incoming)

            fun buildResult(
                merged: List<CascadeStep>,
                changed: Set<Int>,
                truncatedCount: Int = 0,
            ): StepSliceMergeResult {
                val interval = if (changed.isEmpty()) {
                    null
                } else {
                    StepInterval(changed.min(), changed.max() + 1)
                }
                return StepSliceMergeResult(
                    steps = merged,
                    changedIndices = changed,
                    changedInterval = interval,
                    coveredIntervals = coveredStepIntervals(merged),
                    truncatedStepsCount = truncatedCount,
                    writeSemantics = writeSemantics,
                )
            }

            if (writeSemantics == StepWriteSemantics.ROLLBACK) {
                val upperBound = totalLengthHint?.takeIf { it >= 0 } ?: coveredStepExtent(canonicalIncoming)
                val truncatedCount = canonicalExisting.count { it.stepIndex >= upperBound }
                val byIndex = LinkedHashMap<Int, CascadeStep>(canonicalExisting.size + canonicalIncoming.size)
                val changed = linkedSetOf<Int>()
                for (step in canonicalExisting) {
                    if (step.stepIndex < upperBound) {
                        byIndex[step.stepIndex] = step
                    } else {
                        changed.add(step.stepIndex)
                    }
                }
                for (step in canonicalIncoming) {
                    if (step.stepIndex >= upperBound) continue
                    val prev = byIndex[step.stepIndex]
                    val next = if (prev == null) {
                        step
                    } else {
                        selectRicherStep(prev, step, allowOverwriteSameOrLowerRichness = true)
                    }
                    if (next != prev) changed.add(step.stepIndex)
                    byIndex[step.stepIndex] = next
                }
                val merged = canonicalizeSteps(byIndex.values.sortedBy { it.stepIndex })
                return buildResult(merged, changed, truncatedCount)
            }

            if (canonicalIncoming.isEmpty()) {
                return buildResult(canonicalExisting, emptySet())
            }

            if (writeSemantics == StepWriteSemantics.EARLIER_PAGE) {
                val scopedIncoming = if (approvedInterval != null) {
                    canonicalIncoming.filter { approvedInterval.contains(it.stepIndex) }
                } else {
                    canonicalIncoming
                }
                if (scopedIncoming.isEmpty()) {
                    return buildResult(canonicalExisting, emptySet())
                }
                val byIndex = LinkedHashMap<Int, CascadeStep>(canonicalExisting.size + scopedIncoming.size)
                for (step in canonicalExisting) {
                    byIndex[step.stepIndex] = step
                }
                val changed = linkedSetOf<Int>()
                for (step in scopedIncoming) {
                    val prev = byIndex[step.stepIndex]
                    val next = if (prev == null) {
                        step
                    } else {
                        selectRicherStep(prev, step, allowOverwriteSameOrLowerRichness = false)
                    }
                    if (next != prev) {
                        changed.add(step.stepIndex)
                        byIndex[step.stepIndex] = next
                    }
                }
                val merged = canonicalizeSteps(byIndex.values.sortedBy { it.stepIndex })
                return buildResult(merged, changed)
            }

            if (writeSemantics == StepWriteSemantics.DETAIL_REPAIR) {
                if (canonicalExisting.isEmpty()) {
                    return buildResult(emptyList(), emptySet())
                }
                val scopedIncoming = if (approvedInterval != null) {
                    canonicalIncoming.filter { approvedInterval.contains(it.stepIndex) }
                } else {
                    canonicalIncoming
                }
                val byIndex = LinkedHashMap<Int, CascadeStep>(canonicalExisting.size)
                for (step in canonicalExisting) {
                    byIndex[step.stepIndex] = step
                }
                val changed = linkedSetOf<Int>()
                for (step in scopedIncoming) {
                    val prev = byIndex[step.stepIndex] ?: continue
                    val next = selectRicherStep(prev, step, allowOverwriteSameOrLowerRichness = false)
                    if (next != prev) {
                        changed.add(step.stepIndex)
                        byIndex[step.stepIndex] = next
                    }
                }
                val merged = canonicalizeSteps(byIndex.values.sortedBy { it.stepIndex })
                return buildResult(merged, changed)
            }

            if (canonicalExisting.isEmpty()) {
                val changed = canonicalIncoming.mapTo(linkedSetOf()) { it.stepIndex }
                return buildResult(canonicalIncoming, changed)
            }

            val firstIncoming = canonicalIncoming.first().stepIndex
            val lastIncoming = canonicalIncoming.last().stepIndex
            val firstExisting = canonicalExisting.first().stepIndex
            val lastExisting = canonicalExisting.last().stepIndex

            // Stale-cache large-gap clean-tail adoption: e.g. stale [0, 16) + fresh tail [272, 320).
            // Applies to authoritative snapshots, tail refreshes, and contiguous live-stream tail windows
            // (>= 2 consecutive steps) while preserving single-step sparse live frames.
            val adoptDisjointFreshTail = firstIncoming > lastExisting + 1 && (
                writeSemantics == StepWriteSemantics.AUTHORITATIVE_SNAPSHOT ||
                    writeSemantics == StepWriteSemantics.TAIL_REFRESH ||
                    (writeSemantics == StepWriteSemantics.LIVE_DELTA && hasContiguousStepRange(canonicalIncoming))
                )
            if (adoptDisjointFreshTail) {
                val mediaPreserved = StepMediaAttachment.preserveLocalMediaAcrossSync(canonicalExisting, canonicalIncoming)
                val changed = mediaPreserved.mapTo(linkedSetOf()) { it.stepIndex }
                return buildResult(mediaPreserved, changed)
            }

            // Disjoint older slice arriving through TAIL_REFRESH / LIVE_DELTA / AUTHORITATIVE_SNAPSHOT:
            // NEVER wipe the newer existing tail; merge non-destructively with non-downgrading upgrade.
            val allowOverwrite = lastIncoming + 1 >= firstExisting
            val byIndex = LinkedHashMap<Int, CascadeStep>(canonicalExisting.size + canonicalIncoming.size)
            for (step in canonicalExisting) {
                byIndex[step.stepIndex] = step
            }
            val changed = linkedSetOf<Int>()
            for (step in canonicalIncoming) {
                val prev = byIndex[step.stepIndex]
                val next = if (prev == null) {
                    step
                } else {
                    selectRicherStep(prev, step, allowOverwriteSameOrLowerRichness = allowOverwrite)
                }
                if (next != prev) {
                    changed.add(step.stepIndex)
                    byIndex[step.stepIndex] = next
                }
            }
            val merged = canonicalizeSteps(byIndex.values.sortedBy { it.stepIndex })
            return buildResult(merged, changed)
        }

        /**
         * Interval-preserving non-truncating merge of server steps by absolute `stepIndex`.
         *
         * Preserves disjoint cached intervals, never downgrades richer content on non-authoritative
         * overlap, and NEVER silently truncates confirmed steps based on [totalLengthHint].
         * For explicit rollback/truncation, call [mergeStepSlicesWithSemantics] with
         * [StepWriteSemantics.ROLLBACK].
         */
        public fun mergeStepSlices(
            existing: List<CascadeStep>,
            incoming: List<CascadeStep>,
            totalLengthHint: Int? = null,
        ): List<CascadeStep> {
            @Suppress("UNUSED_VARIABLE")
            val ignoredHint = totalLengthHint
            return mergeStepSlicesWithSemantics(
                existing = existing,
                incoming = incoming,
                writeSemantics = StepWriteSemantics.EARLIER_PAGE,
                approvedInterval = null,
                totalLengthHint = null,
            ).steps
        }

        /** Returns `true` when [step] carries human-readable message/reply/error body content (not tool/process-only). */
        public fun hasReadableBodyStep(step: CascadeStep): Boolean {
            if (step.isInternalHousekeepingStep) return false
            if (step.isErrorMessageStep) return true
            if (step.voiceSummary != null) return true
            return when (step.type) {
                CortexStepType.USER_INPUT ->
                    !step.userInput.isNullOrBlank() ||
                        step.userInputItems.isNotEmpty() ||
                        step.attachedMentions.isNotEmpty() ||
                        step.attachedMedia.isNotEmpty()
                CortexStepType.PLANNER_RESPONSE,
                CortexStepType.NOTIFY_USER,
                CortexStepType.GENERATE_IMAGE,
                CortexStepType.READ_URL_CONTENT,
                CortexStepType.BROWSER_SUBAGENT ->
                    !step.plannerResponse?.response.isNullOrBlank()
                else -> !step.plannerResponse?.response.isNullOrBlank()
            }
        }

        /** Returns `true` when [step] is a confirmed assistant prose reply (not thinking/tool-only). */
        public fun isCurrentTurnAgentReplyStep(step: CascadeStep): Boolean =
            !step.isInternalHousekeepingStep &&
                !step.isQueuedInOutbox &&
                (step.type == CortexStepType.PLANNER_RESPONSE || step.type == CortexStepType.NOTIFY_USER) &&
                !step.plannerResponse?.response.isNullOrBlank()

        /**
         * Evaluates separated timeline completeness predicates so UI and telemetry never conflate
         * a process-group header row with readable body text or the latest agent reply.
         */
        public fun evaluateTimelineCompleteness(
            steps: List<CascadeStep>,
            displayItems: List<CascadeDisplayItem> = CascadeDisplayItem.buildDisplayItems(steps),
            knownTotalStepCount: Int = 0,
            isRemoteSyncSettled: Boolean = false,
            pendingOptimisticStepIndices: Set<Int> = emptySet(),
            subagentWaitingSteps: List<CascadeStep> = emptyList(),
        ): CascadeTimelineCompleteness {
            val hasAnyDisplayRow = displayItems.isNotEmpty()
            val hasReadableBody = steps.any { hasReadableBodyStep(it) }
            val lastUserPos = steps.indexOfLast {
                it.type == CortexStepType.USER_INPUT &&
                    !it.isQueuedInOutbox &&
                    it.stepIndex !in pendingOptimisticStepIndices
            }
            val latestTurnSteps = if (lastUserPos >= 0) {
                steps.subList(lastUserPos + 1, steps.size)
            } else {
                steps
            }
            val hasCurrentTurnAgentReply = latestTurnSteps.any { isCurrentTurnAgentReplyStep(it) }
            val hasTerminalOutcome = hasTerminalTurnOutcome(steps)
            val hasPendingInteraction = activeMainWaitingSteps(steps, pendingOptimisticStepIndices).isNotEmpty() ||
                subagentWaitingSteps.any { it.isWaitingForUser }
            val lastConfirmed = steps.asSequence()
                .filter { !it.isQueuedInOutbox && it.stepIndex >= 0 && it.stepIndex !in pendingOptimisticStepIndices }
                .maxOfOrNull { it.stepIndex }
            val latestReadableBodyIdx = steps.asSequence()
                .filter { !it.isQueuedInOutbox && hasReadableBodyStep(it) }
                .maxOfOrNull { it.stepIndex }
            val covered = coveredStepIntervals(steps)
            val extent = coveredStepExtent(steps)
            val effectiveTotal = maxOf(knownTotalStepCount, extent)
            val gaps = if (effectiveTotal > 0) missingStepIntervals(steps, effectiveTotal) else emptyList()
            val caughtUp = isRemoteSyncSettled && (knownTotalStepCount <= 0 || extent >= knownTotalStepCount)
            val isProcessOnly = hasAnyDisplayRow && !hasReadableBody && !hasPendingInteraction && !hasTerminalOutcome
            val hasLatestTurnProcessRows = latestTurnSteps.any {
                !it.isInternalHousekeepingStep && !hasReadableBodyStep(it) && it.hasRenderableChatContent
            }
            val isLatestTurnProcessOnly = hasLatestTurnProcessRows &&
                !hasCurrentTurnAgentReply &&
                !hasPendingInteraction &&
                !hasTerminalOutcome
            return CascadeTimelineCompleteness(
                hasAnyDisplayRow = hasAnyDisplayRow,
                hasReadableBody = hasReadableBody,
                hasCurrentTurnAgentReply = hasCurrentTurnAgentReply,
                hasTerminalOutcome = hasTerminalOutcome,
                hasPendingInteraction = hasPendingInteraction,
                isRemoteCaughtUp = caughtUp,
                isProcessOnly = isProcessOnly,
                isLatestTurnProcessOnly = isLatestTurnProcessOnly,
                lastConfirmedStepIndex = lastConfirmed,
                latestReadableBodyStepIndex = latestReadableBodyIdx,
                coveredIntervals = covered,
                missingGaps = gaps,
            )
        }

        /**
         * Returns `true` when the active trailing segment of the latest turn (non-housekeeping
         * steps after the last `USER_INPUT` AND after the last completed assistant reply) still
         * contains an `IN_PROGRESS` or non-outbox `PENDING` step.
         */
        public fun hasTrailingActiveStep(steps: List<CascadeStep>): Boolean =
            hasActiveTrailingStep(steps)

        /**
         * Detects Antigravity UI-control tools (`update_focus`, `update_steps`) whose raw payloads
         * drive live status/checklist state in Antigravity Web and must never render as chat cards
         * or noise rows (including legacy disk-cached steps).
         */
        public fun isInternalUiControlToolSummary(summary: String?): Boolean {
            val trimmed = summary?.trim().orEmpty()
            if (trimmed.isEmpty()) return false
            val lower = trimmed.lowercase()
            if (lower == "update_focus" || lower == "update_steps" ||
                lower.startsWith("update_focus · ") || lower.startsWith("update_steps · ")
            ) {
                return true
            }
            if (lower.startsWith("focus · ")) return true
            if (lower.startsWith("steps · [") && (lower.contains("\"status\"") || lower.contains("\"title\""))) {
                return true
            }
            if (lower.startsWith("[{") && lower.contains("\"status\"") && lower.contains("\"title\"")) {
                return true
            }
            return false
        }

        private val BOILERPLATE_TOOL_ARG_KEYS: Set<String> = setOf(
            "waitmsbeforeasync",
            "toolsummary",
            "bypasssandbox",
            "isdaemon",
            "notificationtimeoutseconds",
            "commandline",
            "cwd",
            "startline",
            "endline",
            "byteoffset",
            "overwrite",
            "append",
            "exacttiming",
            "maxiterations",
            "timercondition",
            "durationseconds",
            "path",
            "content",
            "target",
            "replacement",
            "edits",
            "model",
            "workspace",
            "typename",
            "taskid",
            "recipient",
            "conversationids",
            "action",
        )

        private val COMMAND_ARG_KEYS: Set<String> = setOf(
            "waitmsbeforeasync",
            "commandline",
            "bypasssandbox",
            "isdaemon",
            "notificationtimeoutseconds",
            "toolsummary",
        )

        private val FILE_ARG_KEYS: Set<String> = setOf(
            "path",
            "startline",
            "endline",
            "byteoffset",
            "overwrite",
            "append",
            "target",
            "replacement",
            "edits",
        )

        public fun sanitizeToolFallbackSummary(rawSummary: String?): String? {
            val trimmed = rawSummary?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            val withoutTimestampTail = trimmed
                .substringBefore(" · Created At:")
                .substringBefore("\nCreated At:")
                .trim()
            if (withoutTimestampTail.isEmpty()) return null
            val lowerHead = withoutTimestampTail.lowercase()
            if (lowerHead.startsWith("created at:") &&
                (lowerHead.contains("completed at:") || lowerHead.endsWith("ok"))
            ) {
                return null
            }
            val parts = withoutTimestampTail.split(" · ").map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size >= 2) {
                val allBoilerplate = parts.all { token ->
                    val lt = token.lowercase()
                    lt in BOILERPLATE_TOOL_ARG_KEYS ||
                        lt == "true" ||
                        lt == "false" ||
                        token.all { it.isDigit() }
                }
                if (allBoilerplate) {
                    val lowerParts = parts.map { it.lowercase() }
                    return when {
                        lowerParts.any { it in COMMAND_ARG_KEYS } -> "Ran command"
                        lowerParts.any { it in FILE_ARG_KEYS } -> "File operation"
                        else -> null
                    }
                }
            }
            return withoutTimestampTail
        }

        /**
         * Returns the terminal status (`.ERROR`, `.CANCELLED`, or `.DONE`) of the latest turn
         * (steps after the last `USER_INPUT`), ignoring trailing internal housekeeping steps.
         * A trailing `ERROR_MESSAGE`, `CANCELLED`, or completed assistant reply terminates execution
         * even if an earlier buried step (such as a `TASK_BOUNDARY`, thinking step, or pre-restart
         * tool step) still carries `IN_PROGRESS`.
         */
        public fun latestTurnTerminalStatus(steps: List<CascadeStep>): CortexStepStatus? {
            if (steps.isEmpty()) return null
            val lastUserIdx = steps.indexOfLast { it.type == CortexStepType.USER_INPUT }
            val turnTail = if (lastUserIdx >= 0) steps.subList(lastUserIdx + 1, steps.size) else steps
            val meaningfulTail = turnTail.filter { !it.isInternalHousekeepingStep }
            val lastMeaningful = meaningfulTail.lastOrNull() ?: return null
            if (lastMeaningful.isErrorMessageStep) {
                return CortexStepStatus.ERROR
            }
            if (lastMeaningful.status == CortexStepStatus.CANCELLED) {
                return CortexStepStatus.CANCELLED
            }
            if (meaningfulTail.any {
                    it.status == CortexStepStatus.WAITING ||
                        it.status == CortexStepStatus.BLOCKED
                }
            ) {
                return null
            }
            if ((lastMeaningful.type == CortexStepType.PLANNER_RESPONSE ||
                    lastMeaningful.type == CortexStepType.NOTIFY_USER) &&
                lastMeaningful.status == CortexStepStatus.DONE &&
                !lastMeaningful.plannerResponse?.response.isNullOrBlank()
            ) {
                return CortexStepStatus.DONE
            }
            if (hasActiveTrailingStep(steps)) {
                return null
            }
            return null
        }

        public fun hasTerminalTurnOutcome(steps: List<CascadeStep>): Boolean =
            latestTurnTerminalStatus(steps) != null

        /**
         * Returns `true` when the latest turn in [steps] ends on a completed non-waiting
         * tool/evidence step (or a thinking-only prelude without assistant response text), with
         * no terminal reply/error/cancellation and no pending waiting approval/question.
         * Used to absorb brief transient `running -> idle` summary blips between consecutive tool calls.
         */
        public fun endsOnCompletedMidTurnEvidenceStep(steps: List<CascadeStep>): Boolean {
            if (steps.isEmpty()) return false
            if (latestTurnTerminalStatus(steps) != null) return false
            val lastUserIdx = steps.indexOfLast { it.type == CortexStepType.USER_INPUT }
            val turnTail = if (lastUserIdx >= 0) steps.subList(lastUserIdx + 1, steps.size) else steps
            val meaningfulTail = turnTail.filter { !it.isInternalHousekeepingStep }
            val lastMeaningful = meaningfulTail.lastOrNull() ?: return false
            if (meaningfulTail.any {
                    it.isWaitingForUser ||
                        it.requestedInteraction != null ||
                        it.status == CortexStepStatus.WAITING ||
                        it.status == CortexStepStatus.BLOCKED
                }
            ) {
                return false
            }
            if (lastMeaningful.isErrorMessageStep || lastMeaningful.status == CortexStepStatus.CANCELLED) {
                return false
            }
            if (lastMeaningful.type == CortexStepType.PLANNER_RESPONSE ||
                lastMeaningful.type == CortexStepType.NOTIFY_USER
            ) {
                val hasResponseText = !lastMeaningful.plannerResponse?.response.isNullOrBlank()
                if (hasResponseText) return false
                return lastMeaningful.status == CortexStepStatus.DONE
            }
            val isToolOrEvidence = lastMeaningful.type.isGroupableEvidenceStep ||
                lastMeaningful.isGenericToolStep ||
                lastMeaningful.type == CortexStepType.TASK_BOUNDARY
            return isToolOrEvidence &&
                (lastMeaningful.status == CortexStepStatus.DONE || lastMeaningful.status == CortexStepStatus.ERROR)
        }

        /**
         * Returns `true` when [steps] contains a non-queued `USER_INPUT` step with no subsequent
         * non-housekeeping step (such as a reply, tool call, error, or cancellation).
         * Cached trajectories ending on an unanswered user prompt must never skip remote refresh
         * via the 0-RTT idle cache fast-path and must keep the loading indicator visible while
         * fetching the missing assistant turn.
         */
        public fun hasUnansweredLatestUserTurn(steps: List<CascadeStep>): Boolean {
            val lastUserIdx = steps.indexOfLast { it.type == CortexStepType.USER_INPUT }
            if (lastUserIdx < 0) return false
            val lastUser = steps[lastUserIdx]
            if (lastUser.isQueuedInOutbox ||
                lastUser.status == CortexStepStatus.ERROR ||
                lastUser.status == CortexStepStatus.CANCELLED
            ) {
                return false
            }
            return steps.subList(lastUserIdx + 1, steps.size).none { !it.isInternalHousekeepingStep }
        }

        /**
         * Returns the step IDs of mid-turn steered (`NEXT_INVOCATION`) user messages that are still
         * waiting for the agent's next step and should display the transient `Steered · Next step`
         * badge.
         *
         * Once any subsequent non-housekeeping agent/tool/reply step (or normal non-steer user turn)
         * appears after a steered step, or once the session finishes/stops streaming for an already
         * server-committed steer (`!isOptimisticLocal`), the badge clears automatically while
         * keeping `step.deliveryStrategy` intact for internal revert and waiting-gate checks.
         */
        public fun pendingSteerBadgeStepIds(
            steps: List<CascadeStep>,
            isSessionStreaming: Boolean,
        ): Set<String> {
            if (steps.isEmpty()) return emptySet()
            var pendingIds: LinkedHashSet<String>? = null
            for (i in steps.lastIndex downTo 0) {
                val step = steps[i]
                if (step.isInternalHousekeepingStep) continue
                if (step.type == CortexStepType.USER_INPUT) {
                    if (step.isQueuedInOutbox) continue
                    if (step.deliveryStrategy == MessageDeliveryStrategy.NEXT_INVOCATION) {
                        val isFailedOrCancelled =
                            step.status == CortexStepStatus.ERROR || step.status == CortexStepStatus.CANCELLED
                        if (!isFailedOrCancelled && (isSessionStreaming || step.isOptimisticLocal)) {
                            (pendingIds ?: LinkedHashSet<String>().also { pendingIds = it }).add(step.id)
                        }
                        continue
                    }
                    // Any normal delivered user turn supersedes earlier steers.
                    break
                }
                // Any non-housekeeping agent/tool/reply/error step means earlier steers have already
                // reached the next step and been consumed.
                break
            }
            return pendingIds ?: emptySet()
        }

        /**
         * Returns `true` only when [errorStepIndex] is the latest renderable non-housekeeping step
         * in [steps] and represents an error step — i.e., this error actually terminated the active
         * turn. Earlier, superseded, or auto-retried errors (such as `API error (attempt 1)` followed
         * by a subsequent retry step or newer turn) return `false` so the UI can collapse them into
         * a subtle single-line gray disclosure row instead of a prominent red error card.
         */
        public fun isTerminalErrorStep(steps: List<CascadeStep>, errorStepIndex: Int): Boolean {
            val lastRenderable = steps.lastOrNull { it.hasRenderableChatContent } ?: return false
            return lastRenderable.stepIndex == errorStepIndex &&
                (lastRenderable.isErrorMessageStep || lastRenderable.status == CortexStepStatus.ERROR)
        }

        /**
         * Returns `true` only when [errorStepIndex] is the latest renderable non-housekeeping step
         * in [steps] and represents an error step, so only the trailing error card displays a Retry CTA.
         */
        public fun canRetryErrorStep(steps: List<CascadeStep>, errorStepIndex: Int): Boolean =
            isTerminalErrorStep(steps, errorStepIndex)

        /**
         * Resolves the retry prompt to send via `SendUserCascadeMessage` when retrying a terminated error turn:
         * - If the error occurred immediately after a `USER_INPUT` with no substantive agent work in between,
         *   re-sends the user's exact prompt so the model directly answers the failed turn.
         * - If the agent had already executed substantive steps/prose before failing mid-turn (or no user
         *   prompt exists), sends `"Continue"` so the agent resumes without restarting from scratch.
         */
        public fun resolveErrorTurnRetryPrompt(steps: List<CascadeStep>, errorStepIndex: Int): String {
            val errorPos = steps.indexOfLast { it.stepIndex == errorStepIndex }
            val searchLimit = if (errorPos >= 0) errorPos else steps.size
            val prefix = steps.subList(0, searchLimit)
            val lastUserIdx = prefix.indexOfLast { it.type == CortexStepType.USER_INPUT }
            if (lastUserIdx < 0) return "Continue"
            val userText = prefix[lastUserIdx].userInput?.trim().orEmpty()
            if (userText.isEmpty()) return "Continue"
            val between = prefix.subList(lastUserIdx + 1, prefix.size)
            val hasSubstantiveProgress = between.any { step ->
                if (step.isInternalHousekeepingStep || step.isErrorMessageStep) return@any false
                when (step.type) {
                    CortexStepType.PLANNER_RESPONSE, CortexStepType.NOTIFY_USER ->
                        !step.plannerResponse?.response.isNullOrBlank()
                    CortexStepType.CODE_ACTION,
                    CortexStepType.RUN_COMMAND,
                    CortexStepType.VIEW_FILE,
                    CortexStepType.VIEW_CONTENT_CHUNK,
                    CortexStepType.SEARCH,
                    CortexStepType.LIST_DIRECTORY,
                    CortexStepType.SUBAGENT_INVOCATION,
                    CortexStepType.DYNAMIC_WORKFLOW,
                    CortexStepType.SWARM_BOARD,
                    CortexStepType.MCP_TOOL_CALL,
                    CortexStepType.BROWSER_SUBAGENT,
                    CortexStepType.READ_URL_CONTENT,
                    CortexStepType.GENERATE_IMAGE,
                    CortexStepType.GENERIC,
                    -> true
                    else -> step.isGenericToolStep || step.isUnrecognizedForwardStep
                }
            }
            return if (hasSubstantiveProgress) "Continue" else userText
        }
    }
}

public sealed interface CascadeDisplayItem {
    public val id: String

    /**
     * Returns `true` when this display item is the trailing item in the chat timeline and is
     * already rendering an active inline progress indicator (`<focus> Xs` or `Working… Xs`),
     * so the chat screen can suppress a redundant bottom `Working…` footer underneath it.
     *
     * A trailing [EvidenceGroup] while the session is still streaming stays merged in its live
     * running state across inter-step gaps (after a tool completes and before the next step or
     * prose reply arrives), preventing a jarring `Worked for Xs ›` + separate `Working…` split.
     */
    public fun isActivelyShowingInlineProgress(
        isTrailingItem: Boolean,
        isSessionStreaming: Boolean,
    ): Boolean = when (this) {
        is EvidenceGroup -> isTrailingItem && isSessionStreaming
        is Single -> isTrailingItem && isSessionStreaming &&
            (step.type == CortexStepType.PLANNER_RESPONSE || step.type == CortexStepType.NOTIFY_USER) &&
            (step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING) &&
            !step.plannerResponse?.thinking.isNullOrBlank() &&
            step.plannerResponse?.response.isNullOrBlank()
    }

    /** Index of the first step this item stands for, a folded note included; `null` for a plan without steps. */
    public val firstStepIndex: Int?
        get() = when (this) {
            is Single -> step.stepIndex
            is EvidenceGroup -> (segments.firstOrNull()?.firstStep ?: steps.firstOrNull())?.stepIndex
        }

    /** Index of the last step this item stands for; see [firstStepIndex]. */
    public val lastStepIndex: Int?
        get() = when (this) {
            is Single -> step.stepIndex
            is EvidenceGroup -> (segments.lastOrNull()?.lastStep ?: steps.lastOrNull())?.stepIndex
        }

    /**
     * Returns `true` when this item shows the step at [stepIndex]: itself, as a work step, or as a note that
     * [TurnFoldPolicy.fold] moved into the turn's line.
     */
    public fun containsStepIndex(stepIndex: Int): Boolean = when (this) {
        is Single -> step.stepIndex == stepIndex
        is EvidenceGroup -> steps.any { it.stepIndex == stepIndex } ||
            segments.any { it is EvidenceSegment.Note && it.step.stepIndex == stepIndex }
    }

    public data class Single(public val step: CascadeStep) : CascadeDisplayItem {
        override val id: String get() = "${step.displayId}-${step.type.rawValue}"
    }

    public enum class EvidenceGroupOutcome {
        COMPLETED,
        STOPPED,
        FAILED,
    }

    public enum class TrailingLiveStatusKind {
        SENDING,
        WORKING,
        THINKING,
        FOCUS,
        SUBAGENTS_RUNNING,
        BACKGROUND_WORKING,
    }

    public data class TrailingLiveStatus(
        public val kind: TrailingLiveStatusKind,
        public val focusText: String? = null,
    ) {
        public val showsClock: Boolean
            get() = kind != TrailingLiveStatusKind.SENDING &&
                kind != TrailingLiveStatusKind.SUBAGENTS_RUNNING &&
                kind != TrailingLiveStatusKind.BACKGROUND_WORKING
    }

    public data class EvidenceGroup(
        override val id: String,
        public val steps: List<CascadeStep>,
        public val absorbedThinkingSeconds: Int = 0,
        public val startedAtEpochMs: Long = 0L,
        public val endedAtEpochMs: Long = 0L,
        public val latestFocus: String? = null,
        public val stepPlan: StepPlanPayload? = null,
        public val hasActiveWork: Boolean = false,
        public val cachedWorkedDurationSeconds: Int? = null,
        public val filesChangedCount: Int = countDistinctChangedFiles(steps),
        public val outcome: EvidenceGroupOutcome = EvidenceGroupOutcome.COMPLETED,
        public val commandsCount: Int = countCommands(steps),
        public val filesReadCount: Int = countFilesRead(steps),
        public val searchesCount: Int = countSearches(steps),
        public val subagentsCount: Int = countSubagents(steps),
        public val failedStepsCount: Int = countFailedSteps(steps),
        /** The turn in order (notes and the work between them). Empty unless [TurnFoldPolicy.fold] merged the group. */
        public val segments: List<EvidenceSegment> = emptyList(),
    ) : CascadeDisplayItem {
        /** `true` when a tap on the line opens rows under it. */
        public val hasExpandableRows: Boolean
            get() = steps.isNotEmpty() || segments.isNotEmpty()

        public val isRunningWork: Boolean
            get() = hasActiveWork || steps.any {
                it.status == CortexStepStatus.IN_PROGRESS || it.status == CortexStepStatus.PENDING
            }

        public val changedFileCount: Int
            get() = filesChangedCount

        public val failedCommandCount: Int
            get() = steps.count { it.runCommand?.isFailedExit == true }

        public val currentStep: CascadeStep?
            get() = steps.lastOrNull {
                !it.isErrorMessageStep &&
                    (it.status == CortexStepStatus.IN_PROGRESS || it.status == CortexStepStatus.PENDING)
            } ?: steps.lastOrNull { !it.isErrorMessageStep }

        public fun resolveWorkedDurationSeconds(): Int {
            cachedWorkedDurationSeconds?.takeIf { it > 0 }?.let { return it }
            return computeWorkedDurationSeconds(
                steps = steps,
                absorbedThinkingSeconds = absorbedThinkingSeconds,
                startedAtEpochMs = startedAtEpochMs,
                endedAtEpochMs = endedAtEpochMs,
            )
        }

        /**
         * Steps v4 fold summary counts (`"6 edits, 12 commands"` / zh `"编辑 6 个文件，运行 12 条命令"`):
         * picks up to the two biggest kinds, prioritizing edits and commands before subagents/reads/searches.
         */
        public fun formatFoldCountsSummary(isChinese: Boolean = false): String? =
            formatFoldCountsSummary(
                edits = filesChangedCount,
                commands = commandsCount,
                subagents = subagentsCount,
                reads = filesReadCount,
                searches = searchesCount,
                isChinese = isChinese,
            )

        /**
         * The work line: `"Worked for 6m · 1 edit, 14 commands"`. Time, then the two biggest kinds of work, never a
         * failed count: a step that failed and was retried is counted inside the line ([CascadeTimelineRow.EvidenceWorkRow]).
         */
        public fun formatFoldTitle(
            resolvedOutcome: EvidenceGroupOutcome = outcome,
            overrideSeconds: Int? = null,
            isChinese: Boolean = false,
        ): String {
            val sec = overrideSeconds ?: resolveWorkedDurationSeconds()
            val dur = UeTime.took(maxOf(1, sec).toLong(), if (isChinese) AppLanguage.ZH_HANS else AppLanguage.ENGLISH)
            val base = when (resolvedOutcome) {
                EvidenceGroupOutcome.COMPLETED ->
                    if (isChinese) "工作了 $dur" else "Worked for $dur"
                EvidenceGroupOutcome.STOPPED ->
                    if (isChinese) "已停止 · 用时 $dur" else "Stopped after $dur"
                EvidenceGroupOutcome.FAILED ->
                    if (isChinese) "运行失败 · 用时 $dur" else "Failed after $dur"
            }
            val counts = formatFoldCountsSummary(isChinese = isChinese)
            return if (counts != null) "$base · $counts" else base
        }

        /** Only for a turn that failed itself ([EvidenceGroupOutcome.FAILED]); a finished turn's line never shows it. */
        public fun formatFoldFailedSuffix(isChinese: Boolean = false): String? =
            formatFailedCountSuffix(failedStepsCount, isChinese)

        public companion object {
            public fun countCommands(steps: List<CascadeStep>): Int =
                steps.count { it.runCommand != null || it.type == CortexStepType.RUN_COMMAND }

            public fun countFilesRead(steps: List<CascadeStep>): Int =
                steps.count {
                    it.type == CortexStepType.VIEW_FILE ||
                        it.type == CortexStepType.LIST_DIRECTORY ||
                        it.type == CortexStepType.VIEW_CONTENT_CHUNK ||
                        it.type == CortexStepType.READ_URL_CONTENT
                }

            public fun countSearches(steps: List<CascadeStep>): Int =
                steps.count { it.type == CortexStepType.SEARCH || it.search != null }

            public fun countSubagents(steps: List<CascadeStep>): Int =
                steps.count { it.type == CortexStepType.SUBAGENT_INVOCATION || it.subagent != null }

            public fun countFailedSteps(steps: List<CascadeStep>): Int =
                steps.count { it.isRailFailed }

            /** `" · 1 failed"` / `" · 1 项失败"`, or `null` when nothing failed. */
            public fun formatFailedCountSuffix(failed: Int, isChinese: Boolean = false): String? = when {
                failed <= 0 -> null
                isChinese -> " · $failed 项失败"
                else -> " · $failed failed"
            }

            public fun formatFoldCountsSummary(
                edits: Int,
                commands: Int,
                subagents: Int,
                reads: Int,
                searches: Int,
                isChinese: Boolean = false,
            ): String? {
                val primary = mutableListOf<String>()
                if (edits > 0) {
                    primary.add(
                        if (isChinese) "编辑 $edits 个文件"
                        else if (edits == 1) "1 edit" else "$edits edits",
                    )
                }
                if (commands > 0) {
                    primary.add(
                        if (isChinese) "运行 $commands 条命令"
                        else if (commands == 1) "1 command" else "$commands commands",
                    )
                }
                if (primary.size >= 2) {
                    return primary.take(2).joinToString(if (isChinese) "，" else ", ")
                }
                val secondary = mutableListOf<Pair<Int, String>>()
                if (subagents > 0) {
                    secondary.add(
                        subagents to (
                            if (isChinese) "运行 $subagents 个子 Agent"
                            else if (subagents == 1) "1 subagent" else "$subagents subagents"
                        ),
                    )
                }
                if (reads > 0) {
                    secondary.add(
                        reads to (
                            if (isChinese) "读取 $reads 个文件"
                            else if (reads == 1) "1 file read" else "$reads files read"
                        ),
                    )
                }
                if (searches > 0) {
                    secondary.add(
                        searches to (
                            if (isChinese) "搜索 $searches 次"
                            else if (searches == 1) "1 search" else "$searches searches"
                        ),
                    )
                }
                secondary.sortByDescending { it.first }
                val combined = (primary + secondary.map { it.second }).take(2)
                if (combined.isEmpty()) return null
                return combined.joinToString(if (isChinese) "，" else ", ")
            }

            public fun computeWorkedDurationSeconds(
                steps: List<CascadeStep>,
                absorbedThinkingSeconds: Int = 0,
                startedAtEpochMs: Long = 0L,
                endedAtEpochMs: Long = 0L,
            ): Int {
                var totalMs = 0L
                var stepThinkSec = 0L
                var firstValidTs = 0L
                var lastValidTs = 0L
                for (step in steps) {
                    totalMs += step.runCommand?.durationMs?.toLong() ?: 0L
                    stepThinkSec += (step.plannerResponse?.thinkingDurationSeconds ?: 0.0).toLong()
                    val ts = step.createdAtEpochMs
                    if (ts > 1_000_000_000_000L) {
                        if (firstValidTs == 0L) firstValidTs = ts
                        lastValidTs = ts
                    }
                }
                val sumSec = ((totalMs / 1000L) + stepThinkSec + absorbedThinkingSeconds.toLong()).toInt()
                val spanStart = if (startedAtEpochMs > 1_000_000_000_000L) startedAtEpochMs else firstValidTs
                val spanEnd = if (endedAtEpochMs > 1_000_000_000_000L) endedAtEpochMs else lastValidTs
                val timeDiffSec = if (spanStart > 0L && spanEnd > spanStart) {
                    ((spanEnd - spanStart) / 1000L).toInt().coerceAtLeast(0)
                } else 0
                return maxOf(1, maxOf(sumSec, timeDiffSec))
            }

            public fun countDistinctChangedFiles(steps: List<CascadeStep>): Int {
                val uniqueKeys = HashSet<String>()
                var anonymousCount = 0
                for (step in steps) {
                    val ca = step.codeAction ?: continue
                    if (ca.isUrlArtifact) continue
                    val uri = ca.targetFileUri.trim()
                    val name = ca.fileName.trim()
                    val key = uri.ifEmpty { name }
                    if (key.isNotEmpty()) {
                        uniqueKeys.add(key)
                    } else {
                        anonymousCount += 1
                    }
                }
                return uniqueKeys.size + anonymousCount
            }
        }
    }

    public companion object {
        private fun isThinkingOnlyPlannerStep(step: CascadeStep): Boolean {
            if (step.type != CortexStepType.PLANNER_RESPONSE && step.type != CortexStepType.NOTIFY_USER) {
                return false
            }
            if (step.isWaitingForUser || step.requestedInteraction != null || step.status == CortexStepStatus.ERROR) {
                return false
            }
            if (step.voiceSummary != null) return false
            val prose = step.plannerResponse?.response?.trim().orEmpty()
            return prose.isEmpty()
        }

        public fun buildDisplayItems(steps: List<CascadeStep>): List<CascadeDisplayItem> {
            // Precompute per-turn recovery: an ERROR_MESSAGE step followed later in the SAME turn
            // (before the next confirmed non-queued USER_INPUT) by non-error agent progress
            // (any non-error renderable agent step, or an EPHEMERAL_MESSAGE carrying focus/plan)
            // was auto-retried and recovered in-turn, so it folds into the turn's work group
            // instead of splitting the timeline or marking preceding work `Failed after`.
            val recoveredTransientErrorIndices = BooleanArray(steps.size)
            var hasAgentProgressAhead = false
            for (idx in steps.lastIndex downTo 0) {
                val rawStep = steps[idx]
                if (rawStep.type == CortexStepType.USER_INPUT && !rawStep.isQueuedInOutbox) {
                    hasAgentProgressAhead = false
                    continue
                }
                if (rawStep.isErrorMessageStep) {
                    if (hasAgentProgressAhead) {
                        recoveredTransientErrorIndices[idx] = true
                    }
                    continue
                }
                if (!rawStep.focusUpdate.isNullOrBlank() || rawStep.stepPlan?.steps?.isNotEmpty() == true) {
                    hasAgentProgressAhead = true
                    continue
                }
                val sanitized = rawStep.sanitizingLegacyCorruptedMcpStep()
                if (sanitized.hasRenderableChatContent &&
                    sanitized.type != CortexStepType.USER_INPUT &&
                    !sanitized.isErrorMessageStep
                ) {
                    hasAgentProgressAhead = true
                }
            }

            val result = mutableListOf<CascadeDisplayItem>()
            val bufferSteps = mutableListOf<CascadeStep>()
            var bufferFirstIdx: Int? = null
            var bufferCascadeId: String? = null
            var bufferAbsorbedThinkingSec = 0
            // Web measures contiguous executions separately, excluding idle gaps and background work.
            var execution: String? = null
            var executionStart = 0L
            var executionEnd = 0L
            var precedingMs = 0L
            var hasWireTiming = false
            var bufferStartMs = 0L
            var bufferEndMs = 0L
            var bufferFocus: String? = null
            var bufferStepPlan: StepPlanPayload? = null
            var bufferHasActiveWork = false
            var latestPlanGroupResultIdxInTurn: Int? = null
            val urlCardResultIdxByPathInTurn = HashMap<String, Int>()

            fun recordMeta(step: CascadeStep, markActiveWork: Boolean = true) {
                if (bufferFirstIdx == null) bufferFirstIdx = step.stepIndex
                if (bufferCascadeId == null) bufferCascadeId = step.cascadeId
                val ts = step.createdAtEpochMs
                if (ts > 1_000_000_000_000L) {
                    if (executionStart == 0L || execution != step.executionId) {
                        precedingMs += (executionEnd - executionStart).coerceAtLeast(0L)
                        executionStart = ts
                        execution = step.executionId
                    }
                    executionEnd = step.movedToBackgroundAtEpochMs.takeIf { it >= ts }
                        ?: step.completedAtEpochMs.takeIf { it >= ts } ?: ts
                    hasWireTiming = hasWireTiming || execution != null || executionEnd > ts
                    if (bufferStartMs == 0L || ts < bufferStartMs) bufferStartMs = ts
                    if (ts > bufferEndMs) bufferEndMs = ts
                }
                if (markActiveWork && (step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING)) {
                    bufferHasActiveWork = true
                }
            }

            fun resetBuffer() {
                bufferSteps.clear()
                bufferFirstIdx = null
                bufferCascadeId = null
                bufferAbsorbedThinkingSec = 0
                execution = null
                executionStart = 0L
                executionEnd = 0L
                precedingMs = 0L
                hasWireTiming = false
                bufferStartMs = 0L
                bufferEndMs = 0L
                bufferFocus = null
                bufferStepPlan = null
                bufferHasActiveWork = false
            }

            fun flushBuffer(followingStandaloneStep: CascadeStep? = null) {
                val shouldEmit = bufferSteps.isNotEmpty() ||
                    (bufferStepPlan != null && bufferStepPlan!!.steps.isNotEmpty()) ||
                    bufferHasActiveWork
                if (!shouldEmit) {
                    resetBuffer()
                    return
                }
                val firstIdx = bufferFirstIdx ?: bufferSteps.firstOrNull()?.stepIndex ?: 0
                val cid = bufferCascadeId ?: bufferSteps.firstOrNull()?.cascadeId ?: "cas"
                var effectivePlan = bufferStepPlan?.takeIf { it.steps.isNotEmpty() }
                if (effectivePlan != null) {
                    latestPlanGroupResultIdxInTurn?.let { prevIdx ->
                        val prev = result.getOrNull(prevIdx) as? EvidenceGroup
                        if (prev != null && prev.stepPlan != null) {
                            result[prevIdx] = prev.copy(stepPlan = null)
                        }
                    }
                    latestPlanGroupResultIdxInTurn = result.size
                } else {
                    latestPlanGroupResultIdxInTurn?.let { prevIdx ->
                        val prev = result.getOrNull(prevIdx) as? EvidenceGroup
                        val carriedPlan = prev?.stepPlan?.takeIf { it.steps.isNotEmpty() }
                        if (prev != null && carriedPlan != null) {
                            result[prevIdx] = prev.copy(stepPlan = null)
                            effectivePlan = carriedPlan
                            latestPlanGroupResultIdxInTurn = result.size
                        }
                    }
                }
                val snapshotSteps = bufferSteps.toList()
                val groupOutcome = when {
                    followingStandaloneStep != null &&
                        (followingStandaloneStep.isErrorMessageStep || followingStandaloneStep.showsStepError) ->
                        EvidenceGroupOutcome.FAILED
                    followingStandaloneStep?.status == CortexStepStatus.CANCELLED ->
                        EvidenceGroupOutcome.STOPPED
                    followingStandaloneStep != null ->
                        EvidenceGroupOutcome.COMPLETED
                    bufferHasActiveWork ->
                        EvidenceGroupOutcome.COMPLETED
                    snapshotSteps.lastOrNull()?.let { it.showsStepError && !it.isErrorMessageStep } == true ->
                        EvidenceGroupOutcome.FAILED
                    snapshotSteps.lastOrNull()?.status == CortexStepStatus.CANCELLED ->
                        EvidenceGroupOutcome.STOPPED
                    else -> EvidenceGroupOutcome.COMPLETED
                }
                val wireMs = precedingMs + (executionEnd - executionStart).coerceAtLeast(0L)
                val cachedDurationSec = if (hasWireTiming && wireMs > 0L) {
                    (wireMs / 1000).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
                } else EvidenceGroup.computeWorkedDurationSeconds(
                    steps = snapshotSteps,
                    absorbedThinkingSeconds = bufferAbsorbedThinkingSec,
                    startedAtEpochMs = bufferStartMs,
                    endedAtEpochMs = bufferEndMs,
                )
                result.add(
                    EvidenceGroup(
                        id = "$cid-group-$firstIdx",
                        steps = snapshotSteps,
                        absorbedThinkingSeconds = bufferAbsorbedThinkingSec,
                        startedAtEpochMs = bufferStartMs,
                        endedAtEpochMs = bufferEndMs,
                        latestFocus = bufferFocus,
                        stepPlan = effectivePlan,
                        hasActiveWork = bufferHasActiveWork,
                        cachedWorkedDurationSeconds = cachedDurationSec,
                        filesChangedCount = EvidenceGroup.countDistinctChangedFiles(snapshotSteps),
                        outcome = groupOutcome,
                    )
                )
                resetBuffer()
            }

            for (idx in steps.indices) {
                val rawStep = steps[idx]
                val step = rawStep.sanitizingLegacyCorruptedMcpStep()

                // Harvest Antigravity UI-control payloads (`update_focus`, `update_steps`) even though
                // their step type is `EPHEMERAL_MESSAGE` (`hasRenderableChatContent == false`).
                val focusText = step.focusUpdate?.trim()?.takeIf { it.isNotEmpty() }
                val planPayload = step.stepPlan?.takeIf { it.steps.isNotEmpty() }
                if (focusText != null || planPayload != null) {
                    recordMeta(step)
                    if (focusText != null) bufferFocus = focusText
                    if (planPayload != null) bufferStepPlan = planPayload
                    continue
                }

                if (!step.hasRenderableChatContent) continue

                if (step.type == CortexStepType.USER_INPUT) {
                    flushBuffer()
                    latestPlanGroupResultIdxInTurn = null
                    urlCardResultIdxByPathInTurn.clear()
                    result.add(Single(step))
                } else if (isThinkingOnlyPlannerStep(step)) {
                    // Absorb intermediate thinking-only planner turns into the single WorkGroup:
                    // keeps total duration accurate while eliminating noisy `Thought for Xs` rows.
                    // Empty placeholder streaming steps (`thinking == null && response == ""`) do NOT
                    // synthesize an empty WorkGroup on their own so the clean `Working…` footer shows
                    // until thinking, focus, TODOs, or tool calls actually arrive.
                    val hasThinkingContent = !step.plannerResponse?.thinking.isNullOrBlank()
                    val thinkSec = step.plannerResponse?.thinkingDurationSeconds?.toInt() ?: 0
                    val hasActiveStream = step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING
                    if (hasThinkingContent || thinkSec > 0 || bufferSteps.isNotEmpty() || bufferStepPlan != null || bufferFocus != null) {
                        recordMeta(step, markActiveWork = hasThinkingContent || bufferSteps.isNotEmpty() || bufferStepPlan != null || bufferFocus != null || !hasActiveStream)
                        if (thinkSec > 0) bufferAbsorbedThinkingSec += thinkSec
                    }
                } else if (step.type == CortexStepType.TASK_BOUNDARY) {
                    flushBuffer(followingStandaloneStep = step)
                    result.add(Single(step))
                } else if (recoveredTransientErrorIndices[idx]) {
                    recordMeta(step, markActiveWork = false)
                    bufferSteps.add(step)
                } else if ((step.type.isGroupableEvidenceStep ||
                        step.isGenericToolStep ||
                        step.isUnrecognizedForwardStep) &&
                    !step.isWaitingForUser &&
                    step.requestedInteraction == null &&
                    !step.isStandaloneUrlArtifactCard
                ) {
                    recordMeta(step)
                    bufferSteps.add(step)
                } else {
                    // For a prose reply (`PLANNER_RESPONSE` / `NOTIFY_USER` with response text),
                    // roll its thinking duration into the preceding WorkGroup before flushing
                    // (do not overwrite `bufferEndMs` with the prose reply's timestamp, since a
                    // reply can arrive minutes after a single command with its own `durationMs`).
                    if ((step.type == CortexStepType.PLANNER_RESPONSE || step.type == CortexStepType.NOTIFY_USER) &&
                        (bufferSteps.isNotEmpty() || bufferStepPlan != null || bufferHasActiveWork)
                    ) {
                        val thinkSec = step.plannerResponse?.thinkingDurationSeconds?.toInt() ?: 0
                        if (thinkSec > 0) bufferAbsorbedThinkingSec += thinkSec
                    }
                    flushBuffer(followingStandaloneStep = step)
                    if (step.isStandaloneUrlArtifactCard) {
                        val key = UrlArtifactBookmark.canonicalPath(step.codeAction?.targetFileUri.orEmpty()).lowercase()
                        val prevIdx = if (key.isNotEmpty()) urlCardResultIdxByPathInTurn[key] else null
                        if (prevIdx != null && prevIdx in result.indices) {
                            result[prevIdx] = Single(step)
                        } else {
                            if (key.isNotEmpty()) urlCardResultIdxByPathInTurn[key] = result.size
                            result.add(Single(step))
                        }
                    } else {
                        result.add(Single(step))
                    }
                }
            }
            flushBuffer()
            return result
        }

        /**
         * Finds the last [EvidenceGroup] within the trailing turn (after the last confirmed `USER_INPUT`).
         */
        public fun activeTurnTrailingEvidenceGroup(items: List<CascadeDisplayItem>): EvidenceGroup? {
            for (i in items.lastIndex downTo 0) {
                when (val item = items[i]) {
                    is EvidenceGroup -> return item
                    is Single -> {
                        if (item.step.type == CortexStepType.USER_INPUT && !item.step.isQueuedInOutbox) {
                            return null
                        }
                    }
                }
            }
            return null
        }

        /**
         * Host-supplied epoch-ms start timestamp for the active turn's status strip clock (`now - startedAt`).
         * Derived from the trailing evidence group's `startedAtEpochMs` (never resets on screen open).
         */
        public fun activeTurnStartedAtEpochMs(items: List<CascadeDisplayItem>): Long? {
            val trailingGroup = activeTurnTrailingEvidenceGroup(items)
            if (trailingGroup != null) {
                // A folded line covers the whole turn; the clock keeps counting from its last stretch of work.
                val lastWork = trailingGroup.segments.lastOrNull { it is EvidenceSegment.Work } as? EvidenceSegment.Work
                lastWork?.steps?.firstOrNull { it.createdAtEpochMs > 1_000_000_000_000L }
                    ?.let { return it.createdAtEpochMs }
                if (trailingGroup.startedAtEpochMs > 1_000_000_000_000L) {
                    return trailingGroup.startedAtEpochMs
                }
                val minStepTs = trailingGroup.steps
                    .asSequence()
                    .map { it.createdAtEpochMs }
                    .filter { it > 1_000_000_000_000L }
                    .minOrNull()
                if (minStepTs != null) return minStepTs
            }
            for (i in items.lastIndex downTo 0) {
                val single = items[i] as? Single ?: continue
                if (single.step.type == CortexStepType.USER_INPUT && !single.step.isQueuedInOutbox) {
                    val ts = single.step.createdAtEpochMs
                    return if (ts > 1_000_000_000_000L) ts else null
                }
            }
            return null
        }

        /**
         * Current activity detail for the top status strip: trailing evidence group's `latestFocus` only.
         */
        public fun activeTurnLatestFocus(items: List<CascadeDisplayItem>): String? =
            activeTurnTrailingEvidenceGroup(items)
                ?.latestFocus
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

        /**
         * Trailing inline live status for the active turn below the message timeline.
         *
         * Preserves the UE v3 Simple "one focus per state" invariant:
         * - Suppresses itself when offline/reconnecting, stopped, failed, awaiting user approval,
         *   empty draft, or when a collapsed trailing [EvidenceGroup] already renders its own live line.
         * - Shows [TrailingLiveStatusKind.SENDING] while an online send RPC is still in flight and
         *   Antigravity has not emitted any post-user step/focus yet.
         * - Transitions to Antigravity's returned focus ([TrailingLiveStatusKind.FOCUS]),
         *   active thinking ([TrailingLiveStatusKind.THINKING]), or host-accepted
         *   [TrailingLiveStatusKind.WORKING] once sent.
         */
        public fun resolveTrailingLiveStatus(
            items: List<CascadeDisplayItem>,
            steps: List<CascadeStep>,
            isSending: Boolean,
            isCascadeStreaming: Boolean,
            isOfflineReconnecting: Boolean,
            isTurnStopped: Boolean = false,
            hasPendingWaitingStep: Boolean = false,
            trailingEvidenceHeaderRendersLiveLine: Boolean = false,
            hasFailedSend: Boolean = false,
            hasQueuedOutbox: Boolean = false,
            hasRunningSubagents: Boolean = false,
            isBackgroundWorking: Boolean = false,
        ): TrailingLiveStatus? {
            if (isOfflineReconnecting ||
                isTurnStopped ||
                hasPendingWaitingStep ||
                hasFailedSend ||
                trailingEvidenceHeaderRendersLiveLine ||
                items.isEmpty()
            ) {
                return null
            }

            var hasServerResponseAfterLastUser = false
            var hasThinkingInTrailingTurn = false
            for (i in steps.lastIndex downTo 0) {
                val step = steps[i]
                if (step.type == CortexStepType.USER_INPUT) {
                    if (!step.isQueuedInOutbox) break
                    continue
                }
                val hasStepSignal = step.hasRenderableChatContent ||
                    !step.focusUpdate.isNullOrBlank() ||
                    step.stepPlan?.steps?.isNotEmpty() == true
                if (hasStepSignal) {
                    hasServerResponseAfterLastUser = true
                }
                if (step.type == CortexStepType.PLANNER_RESPONSE || step.type == CortexStepType.NOTIFY_USER) {
                    val hasThinkingText = !step.plannerResponse?.thinking.isNullOrBlank()
                    val hasThinkingDuration = (step.plannerResponse?.thinkingDurationSeconds ?: 0.0) > 0.0
                    if (hasThinkingText || hasThinkingDuration) {
                        hasThinkingInTrailingTurn = true
                    }
                }
            }

            val latestFocus = activeTurnLatestFocus(items)
            if (latestFocus != null && isCascadeStreaming) {
                return TrailingLiveStatus(kind = TrailingLiveStatusKind.FOCUS, focusText = latestFocus)
            }
            if (isSending && !hasQueuedOutbox && !hasServerResponseAfterLastUser) {
                return TrailingLiveStatus(kind = TrailingLiveStatusKind.SENDING)
            }
            if (isCascadeStreaming && !hasQueuedOutbox) {
                return if (hasThinkingInTrailingTurn) {
                    TrailingLiveStatus(kind = TrailingLiveStatusKind.THINKING)
                } else {
                    TrailingLiveStatus(kind = TrailingLiveStatusKind.WORKING)
                }
            }
            if (!hasQueuedOutbox && hasRunningSubagents) {
                return TrailingLiveStatus(kind = TrailingLiveStatusKind.SUBAGENTS_RUNNING)
            }
            if (!hasQueuedOutbox && isBackgroundWorking) {
                return TrailingLiveStatus(kind = TrailingLiveStatusKind.BACKGROUND_WORKING)
            }
            return null
        }

        /**
         * Returns `true` when the trailing turn ended in [EvidenceGroupOutcome.STOPPED] (user-cancelled)
         * and no trailing [EvidenceGroup] or error step is already displaying a `"Stopped …"` line.
         */
        public fun shouldShowStandaloneStoppedLine(
            items: List<CascadeDisplayItem>,
            trailingTurnOutcome: EvidenceGroupOutcome,
            isSending: Boolean,
            isCascadeStreaming: Boolean,
            hasPendingWaitingStep: Boolean = false,
            hasFailedSend: Boolean = false,
            hasTrailingLiveStatus: Boolean = false,
        ): Boolean {
            if (trailingTurnOutcome != EvidenceGroupOutcome.STOPPED ||
                isSending ||
                isCascadeStreaming ||
                hasPendingWaitingStep ||
                hasFailedSend ||
                hasTrailingLiveStatus ||
                items.isEmpty()
            ) {
                return false
            }
            val lastNonQueued = items.lastOrNull { item ->
                if (item is Single) !item.step.isQueuedInOutbox else true
            } ?: return false
            return when (lastNonQueued) {
                is EvidenceGroup -> false
                is Single -> !lastNonQueued.step.isErrorMessageStep && !lastNonQueued.step.showsStepError
            }
        }

        /**
         * Active step plan (`update_steps`) for the trailing turn (scanning all groups after the last confirmed `USER_INPUT`).
         */
        public fun activeTurnStepPlan(items: List<CascadeDisplayItem>): StepPlanPayload? {
            for (i in items.lastIndex downTo 0) {
                when (val item = items[i]) {
                    is EvidenceGroup -> {
                        val plan = item.stepPlan?.takeIf { it.steps.isNotEmpty() }
                        if (plan != null) return plan
                    }
                    is Single -> {
                        if (item.step.type == CortexStepType.USER_INPUT && !item.step.isQueuedInOutbox) {
                            return null
                        }
                    }
                }
            }
            return null
        }

        /**
         * Returns the set of assistant step IDs (`CascadeStep.id`) eligible to render the
         * turn-level response footer (`Copy`, `Fork`, `👍`, `👎`, relative timestamp).
         *
         * A single assistant turn (between one confirmed `USER_INPUT` and the next, or the end of
         * the timeline) frequently emits multiple intermediate `PLANNER_RESPONSE` progress updates
         * interleaved with tool work (`Worked for ...`). Only the **final** completed assistant
         * prose step of a finished turn should display the footer — never intermediate narration
         * steps, and never while the trailing turn is still actively streaming, paused on a
         * trailing approval gate, or terminated by an error step.
         */
        public fun assistantFooterEligibleStepIds(
            items: List<CascadeDisplayItem>,
            isSessionStreaming: Boolean,
        ): Set<String> {
            if (items.isEmpty()) return emptySet()
            val eligible = LinkedHashSet<String>()

            fun isTurnBoundaryUserItem(item: CascadeDisplayItem): Boolean =
                item is Single &&
                    item.step.type == CortexStepType.USER_INPUT &&
                    !item.step.isQueuedInOutbox

            fun isCompletedAssistantProse(step: CascadeStep): Boolean =
                (step.type == CortexStepType.PLANNER_RESPONSE || step.type == CortexStepType.NOTIFY_USER) &&
                    step.status != CortexStepStatus.ERROR &&
                    step.status != CortexStepStatus.IN_PROGRESS &&
                    step.status != CortexStepStatus.PENDING &&
                    step.status != CortexStepStatus.WAITING &&
                    step.status != CortexStepStatus.BLOCKED &&
                    !step.isWaitingForUser &&
                    !step.plannerResponse?.response.isNullOrBlank()

            fun blocksTrailingTurnFooter(item: CascadeDisplayItem): Boolean = when (item) {
                is EvidenceGroup -> false
                is Single -> {
                    val s = item.step
                    s.isWaitingForUser ||
                        s.effectiveRequestedInteraction != null ||
                        s.status == CortexStepStatus.WAITING ||
                        s.status == CortexStepStatus.BLOCKED ||
                        s.isErrorMessageStep ||
                        s.status == CortexStepStatus.ERROR
                }
            }

            var turnStart = 0
            while (turnStart < items.size) {
                if (isTurnBoundaryUserItem(items[turnStart])) {
                    turnStart += 1
                    continue
                }
                var turnEnd = turnStart
                while (turnEnd < items.size && !isTurnBoundaryUserItem(items[turnEnd])) {
                    turnEnd += 1
                }
                val isTrailingTurn = (turnEnd == items.size)
                if (!(isTrailingTurn && isSessionStreaming)) {
                    var lastProseIdx = -1
                    for (i in turnEnd - 1 downTo turnStart) {
                        val item = items[i]
                        if (item is Single && isCompletedAssistantProse(item.step)) {
                            lastProseIdx = i
                            break
                        }
                    }
                    if (lastProseIdx >= 0) {
                        var blocked = false
                        if (isTrailingTurn) {
                            for (j in (lastProseIdx + 1) until turnEnd) {
                                if (blocksTrailingTurnFooter(items[j])) {
                                    blocked = true
                                    break
                                }
                            }
                        }
                        if (!blocked) {
                            eligible.add((items[lastProseIdx] as Single).step.id)
                        }
                    }
                }
                turnStart = turnEnd
            }

            return eligible
        }
    }
}

/**
 * Corner-radius position of an individual flattened step row inside an expanded [CascadeDisplayItem.EvidenceGroup].
 */
public enum class EvidenceRowPosition {
    ONLY,
    FIRST,
    MIDDLE,
    LAST,
}

/**
 * Flat, viewport-virtualizable chat timeline row projected from [CascadeDisplayItem]s and
 * `expandedEvidenceGroupIds`. Expanding a work group with hundreds of tool steps emits one
 * [EvidenceGroupHeader] plus individual top-level [EvidenceStepRow] items so `LazyColumn` /
 * `LazyVStack` only materialize the ~15–20 visible rows in the viewport.
 */
public sealed interface CascadeTimelineRow {
    public val id: String

    public data class SingleStep(
        public val step: CascadeStep,
        public val isTrailingItem: Boolean,
    ) : CascadeTimelineRow {
        override val id: String get() = "${step.displayId}-${step.type.rawValue}"
    }

    public data class EvidenceGroupHeader(
        public val group: CascadeDisplayItem.EvidenceGroup,
        public val isExpanded: Boolean,
        public val isTrailingItem: Boolean,
    ) : CascadeTimelineRow {
        override val id: String get() = group.id
    }

    public data class ToolGroup(
        override val id: String,
        public val files: Int,
        public val searches: Int,
        public val expanded: Boolean,
        public val commands: Int = 0,
        public val edits: Int = 0,
        public val other: Boolean = false,
        public val subagents: Int = 0,
        public val isLive: Boolean = false,
        public val position: EvidenceRowPosition = EvidenceRowPosition.MIDDLE,
    ) : CascadeTimelineRow {
        public fun formatTitle(isChinese: Boolean = false): String {
            if (subagents > 0 && files == 0 && searches == 0 && commands == 0 && edits == 0 && !other) {
                return if (isLive) {
                    if (isChinese) "正在运行 $subagents 个子 Agent"
                    else if (subagents == 1) "Running 1 subagent" else "Running $subagents subagents"
                } else {
                    if (isChinese) "运行了 $subagents 个子 Agent"
                    else if (subagents == 1) "Ran 1 subagent" else "Ran $subagents subagents"
                }
            }
            val explored = files > 0 || searches > 0 || other
            val parts = buildList {
                if (files > 0) {
                    add(
                        if (isChinese) "浏览了 $files 个文件"
                        else if (files == 1) "Explored 1 file" else "Explored $files files",
                    )
                } else if (other) {
                    add(if (isChinese) "已查看" else "Explored")
                }
                if (searches > 0) {
                    add(
                        if (isChinese) "$searches 次搜索"
                        else if (searches == 1) "1 search" else "$searches searches",
                    )
                }
                if (commands > 0) {
                    val verb = if (isEmpty()) "Ran" else "ran"
                    add(
                        if (isChinese) "执行了 $commands 条命令"
                        else if (commands == 1) "$verb 1 command" else "$verb $commands commands",
                    )
                }
                if (edits > 0) {
                    val verb = if (isEmpty()) "Edited" else "edited"
                    add(
                        if (isChinese) "编辑了 $edits 个文件"
                        else if (edits == 1) "$verb 1 file" else "$verb $edits files",
                    )
                }
                if (subagents > 0) {
                    add(
                        if (isChinese) "$subagents 个子 Agent"
                        else if (subagents == 1) "1 subagent" else "$subagents subagents",
                    )
                }
            }
            return parts.joinToString(if (isChinese) " · " else " · ")
        }
    }

    public data class EvidenceStepRow(
        public val groupId: String,
        public val step: CascadeStep,
        public val position: EvidenceRowPosition,
        public val isLiveTail: Boolean = false,
    ) : CascadeTimelineRow {
        override val id: String get() = "$groupId-step-${step.id}"
    }

    public data class EvidenceShowMoreRow(
        public val groupId: String,
        public val remainingCount: Int,
        public val position: EvidenceRowPosition = EvidenceRowPosition.FIRST,
    ) : CascadeTimelineRow {
        override val id: String get() = "$groupId-show-more"
    }

    /**
     * A note the agent wrote between two stretches of work, inside an open folded turn: body text on the rail,
     * without a mark ([TurnFoldPolicy]).
     */
    public data class EvidenceNoteRow(
        public val groupId: String,
        public val step: CascadeStep,
        public val position: EvidenceRowPosition = EvidenceRowPosition.MIDDLE,
    ) : CascadeTimelineRow {
        override val id: String get() = "$groupId-note-${step.id}"
    }

    /**
     * One stretch of work (two steps or more) between two notes of an open folded turn: `"Edited 1 file, ran 2 commands"`.
     * [key] toggles it through `expandedEvidenceGroupIds`; when open, its steps follow as [EvidenceStepRow]s and
     * [EvidenceShowMoreRow] (`groupId = key`) pages the earlier ones.
     */
    public data class EvidenceWorkRow(
        public val groupId: String,
        public val key: String,
        public val edits: Int,
        public val commands: Int,
        public val reads: Int,
        public val searches: Int,
        public val subagents: Int,
        /** Steps that failed (and were retried): the suffix and the mark are coral when this is above 0. */
        public val failed: Int,
        public val expanded: Boolean,
        public val position: EvidenceRowPosition = EvidenceRowPosition.MIDDLE,
        /** Steps of no counted kind; named only when nothing else can be. */
        public val otherTools: Int = 0,
    ) : CascadeTimelineRow {
        override val id: String get() = key

        /** The two biggest kinds, edits and commands before the rest. */
        public fun formatTitle(isChinese: Boolean = false): String {
            if (isChinese) {
                return CascadeDisplayItem.EvidenceGroup.formatFoldCountsSummary(
                    edits = edits,
                    commands = commands,
                    subagents = subagents,
                    reads = reads,
                    searches = searches,
                    isChinese = true,
                ) ?: "使用 $otherTools 个工具"
            }
            fun count(n: Int, one: String, many: String): String = if (n == 1) "1 $one" else "$n $many"
            val parts = ArrayList<String>(4)
            if (edits > 0) parts.add("edited ${count(edits, "file", "files")}")
            if (commands > 0) parts.add("ran ${count(commands, "command", "commands")}")
            if (parts.size < 2) {
                listOf(
                    subagents to "ran ${count(subagents, "subagent", "subagents")}",
                    reads to "read ${count(reads, "file", "files")}",
                    searches to "searched ${count(searches, "time", "times")}",
                ).filter { it.first > 0 }.sortedByDescending { it.first }.mapTo(parts) { it.second }
            }
            if (parts.isEmpty()) parts.add("used ${count(otherTools, "tool", "tools")}")
            return parts.take(2).joinToString(", ").replaceFirstChar { it.uppercaseChar() }
        }

        /** `" · 1 failed"` / `" · 1 项失败"`, or `null`. */
        public fun formatFailedSuffix(isChinese: Boolean = false): String? =
            CascadeDisplayItem.EvidenceGroup.formatFailedCountSuffix(failed, isChinese)
    }

    /**
     * Synthetic live spinner tail on the rail while a turn is actively streaming between tool steps
     * (when all steps in the trailing group are already DONE and no waiting gate is pending).
     */
    public data class EvidenceLiveStatusRow(
        public val groupId: String,
        public val label: String?,
        public val position: EvidenceRowPosition = EvidenceRowPosition.LAST,
    ) : CascadeTimelineRow {
        override val id: String get() = "$groupId-live-status"
    }

    /**
     * Amber waiting mark at the bottom of the Steps v4 rail (`Waiting for you · <ask>`),
     * followed immediately by the approval panel (`v2-ios-steps-rail-waiting-light`).
     */
    public data class EvidenceWaitingRow(
        public val groupId: String,
        public val step: CascadeStep,
        public val position: EvidenceRowPosition = EvidenceRowPosition.LAST,
    ) : CascadeTimelineRow {
        override val id: String get() = "$groupId-waiting-${step.id}"
    }

    public companion object {
        public const val DEFAULT_INITIAL_EXPANDED_STEP_LIMIT: Int = 3

        private fun withRailPosition(row: CascadeTimelineRow, pos: EvidenceRowPosition): CascadeTimelineRow = when (row) {
            is EvidenceShowMoreRow -> row.copy(position = pos)
            is ToolGroup -> row.copy(position = pos)
            is EvidenceStepRow -> row.copy(position = pos)
            is EvidenceLiveStatusRow -> row.copy(position = pos)
            is EvidenceWaitingRow -> row.copy(position = pos)
            is EvidenceNoteRow -> row.copy(position = pos)
            is EvidenceWorkRow -> row.copy(position = pos)
            is SingleStep, is EvidenceGroupHeader -> row
        }

        /** Key of the row that stands for one stretch of work inside a folded turn. */
        internal fun workRowKey(segment: EvidenceSegment.Work): String = "work-" + segment.steps.first().id

        /** Rows under the line of a folded turn: its notes, and one row for each stretch of work between them. */
        private fun appendSegmentRows(
            out: MutableList<CascadeTimelineRow>,
            group: CascadeDisplayItem.EvidenceGroup,
            expandedEvidenceGroupIds: Set<String>,
            additionalEvidenceStepsByGroup: Map<String, Int>,
            initialExpandedStepLimit: Int?,
        ) {
            for (segment in group.segments) {
                when (segment) {
                    is EvidenceSegment.Note -> out.add(EvidenceNoteRow(groupId = group.id, step = segment.step))
                    is EvidenceSegment.Work -> {
                        val steps = segment.steps
                        if (steps.size < 2 || steps.all { it.isErrorMessageStep }) {
                            steps.mapTo(out) { EvidenceStepRow(group.id, it, EvidenceRowPosition.MIDDLE) }
                            continue
                        }
                        val key = workRowKey(segment)
                        val open = key in expandedEvidenceGroupIds
                        out.add(evidenceWorkRow(groupId = group.id, key = key, steps = steps, expanded = open))
                        if (!open) continue
                        val limit = initialExpandedStepLimit?.takeIf { it > 0 } ?: steps.size
                        val start = (steps.size - limit - (additionalEvidenceStepsByGroup[key] ?: 0)).coerceAtLeast(0)
                        if (start > 0) out.add(EvidenceShowMoreRow(key, start, EvidenceRowPosition.MIDDLE))
                        for (i in start until steps.size) {
                            out.add(EvidenceStepRow(group.id, steps[i], EvidenceRowPosition.MIDDLE))
                        }
                    }
                }
            }
        }

        private fun evidenceWorkRow(
            groupId: String,
            key: String,
            steps: List<CascadeStep>,
            expanded: Boolean,
        ): EvidenceWorkRow {
            val edits = CascadeDisplayItem.EvidenceGroup.countDistinctChangedFiles(steps)
            val commands = CascadeDisplayItem.EvidenceGroup.countCommands(steps)
            val reads = CascadeDisplayItem.EvidenceGroup.countFilesRead(steps)
            val searches = CascadeDisplayItem.EvidenceGroup.countSearches(steps)
            val subagents = CascadeDisplayItem.EvidenceGroup.countSubagents(steps)
            return EvidenceWorkRow(
                groupId = groupId,
                key = key,
                edits = edits,
                commands = commands,
                reads = reads,
                searches = searches,
                subagents = subagents,
                failed = CascadeDisplayItem.EvidenceGroup.countFailedSteps(steps),
                expanded = expanded,
                otherTools = if (edits + commands + reads + searches + subagents == 0) steps.size else 0,
            )
        }

        /**
         * Id of the row [flatten] draws for the step at [stepIndex], or `null` when no item holds it (search, jump to a
         * step). Inside a folded turn it is the turn's line while that is closed; once open, the note's row, the step's
         * row, or the row of a closed stretch of work.
         */
        public fun rowIdForStepIndex(
            items: List<CascadeDisplayItem>,
            stepIndex: Int,
            expandedEvidenceGroupIds: Set<String> = emptySet(),
        ): String? {
            val item = items.firstOrNull { it.containsStepIndex(stepIndex) } ?: return null
            if (item !is CascadeDisplayItem.EvidenceGroup || item.id !in expandedEvidenceGroupIds) return item.id
            for (segment in item.segments) {
                when (segment) {
                    is EvidenceSegment.Note -> if (segment.step.stepIndex == stepIndex) {
                        return EvidenceNoteRow(item.id, segment.step).id
                    }
                    is EvidenceSegment.Work -> if (segment.steps.size > 1 &&
                        !segment.steps.all { it.isErrorMessageStep } &&
                        segment.steps.any { it.stepIndex == stepIndex }
                    ) {
                        val key = workRowKey(segment)
                        if (key !in expandedEvidenceGroupIds) return key
                    }
                }
            }
            val step = item.steps.firstOrNull { it.stepIndex == stepIndex } ?: return item.id
            return EvidenceStepRow(item.id, step, EvidenceRowPosition.MIDDLE).id
        }

        public fun flatten(
            items: List<CascadeDisplayItem>,
            expandedEvidenceGroupIds: Set<String>,
            trailingDisplayItemId: String? = items.lastOrNull()?.id,
            additionalEvidenceStepsByGroup: Map<String, Int> = emptyMap(),
            initialExpandedStepLimit: Int? = null,
            autoExpandTrailingRunning: Boolean = false,
            trailingWaitingStep: CascadeStep? = null,
            collapsedLiveEvidenceGroupIds: Set<String> = emptySet(),
        ): List<CascadeTimelineRow> {
            val out = ArrayList<CascadeTimelineRow>(items.size)
            var attachedWaitingRow = false
            for (item in items) {
                val isTrailing = item.id == trailingDisplayItemId
                when (item) {
                    is CascadeDisplayItem.Single -> {
                        out.add(SingleStep(step = item.step, isTrailingItem = isTrailing))
                    }

                    is CascadeDisplayItem.EvidenceGroup -> {
                        val isAutoRail = isTrailing &&
                            autoExpandTrailingRunning &&
                            item.id !in collapsedLiveEvidenceGroupIds
                        val isExpanded = (isAutoRail || item.id in expandedEvidenceGroupIds) &&
                            (item.hasExpandableRows || (isTrailing && trailingWaitingStep != null))
                        out.add(
                            EvidenceGroupHeader(
                                group = item,
                                isExpanded = isExpanded,
                                isTrailingItem = isTrailing,
                            )
                        )
                        if (isExpanded) {
                            val railStartIdx = out.size
                            if (item.segments.isNotEmpty()) {
                                appendSegmentRows(
                                    out = out,
                                    group = item,
                                    expandedEvidenceGroupIds = expandedEvidenceGroupIds,
                                    additionalEvidenceStepsByGroup = additionalEvidenceStepsByGroup,
                                    initialExpandedStepLimit = initialExpandedStepLimit,
                                )
                            }
                            // A folded turn is drawn from its segments above; a plain group from its steps.
                            val total = if (item.segments.isEmpty()) item.steps.size else 0
                            val limit = initialExpandedStepLimit?.takeIf { it > 0 } ?: total
                            val start = (total - limit - (additionalEvidenceStepsByGroup[item.id] ?: 0)).coerceAtLeast(0)
                            if (start > 0) out.add(EvidenceShowMoreRow(item.id, start))
                            var end = start
                            var open = true
                            for (idx in start until total) {
                                if (idx == end) {
                                    end = idx + 1
                                    open = true
                                    val first = item.steps[idx]
                                    val isSubagentRun = first.type == CortexStepType.SUBAGENT_INVOCATION || first.subagent != null
                                    val webGroup = first.executionId != null && !first.isErrorMessageStep
                                    val isCurrentLiveTail = isTrailing &&
                                        trailingWaitingStep == null &&
                                        idx == total - 1 &&
                                        (first.status == CortexStepStatus.IN_PROGRESS || first.status == CortexStepStatus.PENDING)
                                    if (isSubagentRun) {
                                        while (end < total) {
                                            val next = item.steps[end]
                                            if (next.type != CortexStepType.SUBAGENT_INVOCATION && next.subagent == null) break
                                            end++
                                        }
                                        if (end - idx > 1) {
                                            val key = "subagents-" + first.id
                                            val anyLive = (idx until end).any { j ->
                                                val st = item.steps[j].status
                                                st == CortexStepStatus.IN_PROGRESS || st == CortexStepStatus.PENDING
                                            }
                                            open = key in expandedEvidenceGroupIds
                                            out.add(
                                                ToolGroup(
                                                    id = key,
                                                    files = 0,
                                                    searches = 0,
                                                    expanded = open,
                                                    subagents = end - idx,
                                                    isLive = anyLive,
                                                ),
                                            )
                                        }
                                    } else if (!isCurrentLiveTail && (webGroup || first.isExploration)) {
                                        while (end < total) {
                                            val next = item.steps[end]
                                            val isNextLiveTail = isTrailing &&
                                                trailingWaitingStep == null &&
                                                end == total - 1 &&
                                                (next.status == CortexStepStatus.IN_PROGRESS || next.status == CortexStepStatus.PENDING)
                                            if (isNextLiveTail) break
                                            if (next.isErrorMessageStep || next.executionId != first.executionId || (!webGroup && !next.isExploration)) break
                                            end++
                                        }
                                        if (end - idx > 1 && (webGroup || end - idx < total - start)) {
                                            val key = if (webGroup) "tools-" + first.id else "tools-" + item.steps[end - 1].id
                                            var files = 0
                                            var searches = 0
                                            var commands = 0
                                            var edits = 0
                                            var subagents = 0
                                            var other = false
                                            for (j in idx until end) {
                                                val step = item.steps[j]
                                                when {
                                                    step.runCommand != null || step.type == CortexStepType.RUN_COMMAND -> commands++
                                                    step.codeAction?.isUrlArtifact == true -> other = true
                                                    step.codeAction != null || step.type == CortexStepType.CODE_ACTION -> edits++
                                                    step.type == CortexStepType.SUBAGENT_INVOCATION || step.subagent != null -> subagents++
                                                    step.type == CortexStepType.SEARCH -> searches++
                                                    step.isExploration -> files++
                                                    else -> other = true
                                                }
                                            }
                                            open = key in expandedEvidenceGroupIds
                                            out.add(ToolGroup(key, files, searches, open, commands, edits, other, subagents))
                                        }
                                    }
                                }
                                if (!open) continue
                                val step = item.steps[idx]
                                val isLiveStep = isTrailing &&
                                    trailingWaitingStep == null &&
                                    idx == total - 1 &&
                                    (step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING)
                                out.add(
                                    EvidenceStepRow(
                                        groupId = item.id,
                                        step = step,
                                        position = EvidenceRowPosition.MIDDLE,
                                        isLiveTail = isLiveStep,
                                    )
                                )
                            }
                            if (isTrailing && trailingWaitingStep != null) {
                                out.add(EvidenceWaitingRow(groupId = item.id, step = trailingWaitingStep))
                                attachedWaitingRow = true
                            }
                            val railCount = out.size - railStartIdx
                            for (offset in 0 until railCount) {
                                val pos = when {
                                    railCount == 1 -> EvidenceRowPosition.ONLY
                                    offset == 0 -> EvidenceRowPosition.FIRST
                                    offset == railCount - 1 -> EvidenceRowPosition.LAST
                                    else -> EvidenceRowPosition.MIDDLE
                                }
                                out[railStartIdx + offset] = withRailPosition(out[railStartIdx + offset], pos)
                            }
                        }
                    }
                }
            }
            if (trailingWaitingStep != null && !attachedWaitingRow) {
                out.add(
                    EvidenceWaitingRow(
                        groupId = "waiting-${trailingWaitingStep.cascadeId}",
                        step = trailingWaitingStep,
                        position = EvidenceRowPosition.ONLY,
                    )
                )
            }
            return out
        }
    }
}

/**
 * Shared title placeholder detection and step-based title derivation so dormant/unhydrated server
 * conversations show a truthful loading state instead of `"New Conversation"` until hydrated.
 */
public object CascadeSummaryTitleResolver {
    public const val PLACEHOLDER_TITLE: String = "New Conversation"
    public const val UNTITLED_FALLBACK: String = "Untitled conversation"

    public fun isPlaceholderTitle(title: String?): Boolean {
        val trimmed = title?.trim().orEmpty()
        return trimmed.isEmpty() || trimmed.equals(PLACEHOLDER_TITLE, ignoreCase = true)
    }

    public fun cleanSingleLine(raw: String?): String? {
        val collapsed = raw
            ?.replace('\r', ' ')
            ?.replace('\n', ' ')
            ?.split(' ', '\t')
            ?.filter { it.isNotEmpty() }
            ?.joinToString(" ")
            ?.trim()
        return collapsed?.takeIf { it.isNotEmpty() }
    }

    public fun truncateTitle(text: String, maxLength: Int = 64): String {
        val trimmed = text.trim()
        if (trimmed.length <= maxLength) return trimmed
        return trimmed.take((maxLength - 1).coerceAtLeast(1)).trimEnd() + "…"
    }

    /**
     * Derives a concise, single-line human-readable conversation title from trajectory [steps]:
     * 1. First non-empty `USER_INPUT` prompt,
     * 2. First non-empty `TASK_BOUNDARY` task name,
     * 3. First meaningful line of a `PLANNER_RESPONSE` / `NOTIFY_USER` reply.
     */
    public fun deriveTitleFromSteps(steps: List<CascadeStep>, maxLength: Int = 64): String? {
        val firstUserStep = steps.firstOrNull { it.type == CortexStepType.USER_INPUT }
        val firstPrompt = firstUserStep?.let { step ->
            LongText.singleLinePreview(
                promptText = step.userInput,
                userInputItems = step.userInputItems,
            ) ?: cleanSingleLine(step.userInput)
        }
        if (!firstPrompt.isNullOrEmpty()) return truncateTitle(firstPrompt, maxLength)

        val firstTaskName = steps.firstOrNull { it.type == CortexStepType.TASK_BOUNDARY }
            ?.taskBoundary
            ?.taskName
            ?.let(::cleanSingleLine)
        if (!firstTaskName.isNullOrEmpty()) return truncateTitle(firstTaskName, maxLength)

        val firstReply = steps.firstOrNull {
            it.type == CortexStepType.PLANNER_RESPONSE || it.type == CortexStepType.NOTIFY_USER
        }?.plannerResponse?.response
            ?.lineSequence()
            ?.map { it.trim().trimStart('#', '*', '-', '>', ' ') }
            ?.firstOrNull { it.isNotEmpty() }
            ?.let(::cleanSingleLine)
        if (!firstReply.isNullOrEmpty()) return truncateTitle(firstReply, maxLength)

        return null
    }

    /**
     * Derives a single-line preview of the latest turn outcome from already-fetched [steps]
     * (zero extra network requests — piggybacks on Smart Preload and chat visits).
     *
     * Prefers the latest turn's `ERROR_MESSAGE` reason when the turn ended in error, otherwise
     * extracts the first clean line of the latest `NOTIFY_USER` or `PLANNER_RESPONSE`.
     */
    public fun deriveLastMessagePreviewFromSteps(steps: List<CascadeStep>, maxLength: Int = 140): String? {
        if (steps.isEmpty()) return null
        val lastUserIdx = steps.indexOfLast { it.type == CortexStepType.USER_INPUT }
        val turnTail = if (lastUserIdx >= 0 && lastUserIdx + 1 < steps.size) {
            steps.subList(lastUserIdx + 1, steps.size)
        } else {
            steps
        }

        val lastError = turnTail.lastOrNull {
            it.type == CortexStepType.ERROR_MESSAGE || it.errorMessage != null
        }
        val errorSummary = lastError?.errorMessage?.let { err ->
            listOf(err.message, err.detail, err.errorCode)
                .firstNotNullOfOrNull { cleanMarkdownFirstLine(it) }
        }
        if (lastError != null &&
            turnTail.lastOrNull()?.let { it.type == CortexStepType.ERROR_MESSAGE || it.status == CortexStepStatus.ERROR } == true
        ) {
            if (!errorSummary.isNullOrEmpty()) {
                val prefixed = if (errorSummary.startsWith("Failed", ignoreCase = true) ||
                    errorSummary.startsWith("失败")
                ) {
                    errorSummary
                } else {
                    "Failed · $errorSummary"
                }
                return truncateTitle(prefixed, maxLength)
            }
        }

        val latestReply = turnTail.asReversed().firstNotNullOfOrNull { step ->
            if (step.type == CortexStepType.NOTIFY_USER || step.type == CortexStepType.PLANNER_RESPONSE) {
                cleanMarkdownFirstLine(step.plannerResponse?.response)
            } else {
                null
            }
        }
        if (!latestReply.isNullOrEmpty()) return truncateTitle(latestReply, maxLength)
        if (!errorSummary.isNullOrEmpty()) return truncateTitle("Failed · $errorSummary", maxLength)
        return null
    }

    private fun cleanMarkdownFirstLine(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val firstLine = raw.lineSequence()
            .map { line ->
                line.trim()
                    .trimStart('#', '*', '-', '>', '`', ' ')
                    .replace("**", "")
                    .replace("__", "")
                    .replace("`", "")
                    .trim()
            }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("```") }
        return cleanSingleLine(firstLine)
    }
}

@Serializable
public data class CascadeSummary(
    public val cascadeId: String,
    public val title: String,
    public val projectSlug: String = "",
    public val workspaceUri: String,
    public val branchName: String = "main",
    public val status: CortexStepStatus,
    public val stepCount: Int,
    public val currentStepIndex: Int = 1,
    public val totalSteps: Int = 7,
    public val updatedAtEpochMs: Long = 0L,
    public val statusSubtitle: String = status.displayBadgeText,
    public val isPinned: Boolean = false,
    public val isArchived: Boolean = false,
    public val isUnread: Boolean = false,
    public val modelLabel: String = "Gemini 3.1 Pro",
    public val pendingInteractionTitle: String? = null,
    public val lastMessagePreview: String? = null,
    public val totalAdditions: Int = 0,
    public val totalDeletions: Int = 0,
    public val isCloud: Boolean = AntigravityCloudDetector.isCloudWorkspaceUri(workspaceUri, cascadeId),
    public val cloudProjectId: String? = null,
    public val localProjectId: String? = null,
    public val originInstanceUuid: String? = null,
    public val originHostName: String? = null,
    public val lastUserViewTimeEpochMs: Long? = null,
    public val permissionPreset: AgentPermissionPreset? = null,
    public val hasResolvedTitle: Boolean = !CascadeSummaryTitleResolver.isPlaceholderTitle(title),
    public val trajectoryId: String? = null,
    public val pendingWaitingSteps: List<CascadeStep> = emptyList(),
    public val blockedSubagentCount: Int = 0,
    public val notFullyIdle: Boolean = false,
    public val hasActivity: Boolean = false,
    public val hasRunningSubagents: Boolean = false,
    public val backgroundTaskCount: Int = 0,
    @Transient public val hasAuthoritativeAnnotations: Boolean = false,
    @Transient public val hasExplicitStatus: Boolean = true,
    @Transient public val hasAuthoritativeActivityState: Boolean = false,
) {
    public val id: String get() = cascadeId

    public val needsTitleHydration: Boolean
        get() = !hasResolvedTitle || CascadeSummaryTitleResolver.isPlaceholderTitle(title)

    /** True when the main turn status itself is settled idle (`IDLE` / `UNSPECIFIED` / `DONE`). */
    public val isIdleRunStatus: Boolean
        get() = status == CortexStepStatus.DONE || status == CortexStepStatus.UNSPECIFIED

    /**
     * True when the main LLM turn is idle and no subagents are running, yet Antigravity reports
     * active background work (`notFullyIdle` or `backgroundTaskCount > 0`), aligned with
     * Antigravity Browser `v2.42.0` `Yn.isBackgroundWorking`.
     */
    public val isBackgroundWorking: Boolean
        get() = isIdleRunStatus && !hasRunningSubagents && (notFullyIdle || backgroundTaskCount > 0)

    /**
     * True when the main LLM turn or any child subagent is actively executing, aligned with
     * Antigravity Browser `v2.42.0` `Yn.isWorking`.
     */
    public val isActivelyWorking: Boolean
        get() = status == CortexStepStatus.IN_PROGRESS ||
            status == CortexStepStatus.PENDING ||
            hasRunningSubagents

    /**
     * True when this conversation is actively running from the user's perspective (either main
     * turn/subagent working OR background tasks running), excluding waiting/error/cancelled states.
     */
    public val isEffectivelyRunning: Boolean
        get() = status != CortexStepStatus.WAITING &&
            status != CortexStepStatus.BLOCKED &&
            status != CortexStepStatus.ERROR &&
            status != CortexStepStatus.CANCELLED &&
            (isActivelyWorking || isBackgroundWorking)

    /**
     * Effective display count of active background tasks (`max(backgroundTaskCount, 1)` when
     * `isBackgroundWorking`, or raw `backgroundTaskCount` if positive).
     */
    public val effectiveRunningBackgroundTaskCount: Int
        get() = when {
            status == CortexStepStatus.ERROR || status == CortexStepStatus.CANCELLED -> 0
            backgroundTaskCount > 0 -> backgroundTaskCount
            isBackgroundWorking -> 1
            else -> 0
        }
}

public object WaitingInteractionPreviewFormatter {
    public fun formatPreview(step: CascadeStep, includeSubagentRole: Boolean = true): String? {
        val req = step.effectiveRequestedInteraction ?: step.requestedInteraction
        val base = when {
            !step.runCommand?.proposedCommandLine.isNullOrBlank() -> step.runCommand?.proposedCommandLine?.trim()
            !step.runCommand?.commandLine.isNullOrBlank() -> step.runCommand?.commandLine?.trim()
            !req?.runCommand?.proposedCommandLine.isNullOrBlank() -> req?.runCommand?.proposedCommandLine?.trim()
            !req?.askQuestion?.question.isNullOrBlank() -> req?.askQuestion?.question?.trim()
            req?.permission != null -> {
                val perm = req.permission
                val lowerAction = perm.action.trim().lowercase()
                val desc = perm.actionDescription?.trim()?.takeIf { it.isNotEmpty() }
                val pattern = perm.suggestedPersistPattern?.trim()?.takeIf { it.isNotEmpty() }
                val target = perm.target.trim().takeIf { it.isNotEmpty() && it != "*" }
                when {
                    lowerAction == "execute_url" -> {
                        val hostOrUrl = pattern ?: target ?: perm.reason?.trim()
                        val headline = desc ?: "Allow executing actions on this URL?"
                        if (!hostOrUrl.isNullOrEmpty()) "$headline ($hostOrUrl)" else headline
                    }
                    desc != null && target != null -> "$desc · $target"
                    desc != null -> desc
                    target != null -> "${perm.action}($target)"
                    else -> perm.action
                }
            }
            !req?.executeUrl?.url.isNullOrBlank() -> {
                val domain = req?.executeUrl?.domain?.trim()?.takeIf { it.isNotEmpty() }
                domain?.let { "Allow executing actions on $it" } ?: req?.executeUrl?.url?.trim()
            }
            !req?.filePermission?.absolutePathUri.isNullOrBlank() -> req?.filePermission?.absolutePathUri?.trim()
            !req?.mcpToolName.isNullOrBlank() -> req?.mcpToolName?.trim()
            !req?.rawSummary.isNullOrBlank() -> req?.rawSummary?.trim()
            !step.fallbackSummary.isNullOrBlank() -> step.fallbackSummary?.trim()
            else -> null
        } ?: return null

        val role = if (includeSubagentRole) step.subagentRole?.trim()?.takeIf { it.isNotEmpty() } else null
        return if (role != null) "$role · $base" else base
    }
}

internal fun lastPathComponent(rawUri: String): String {
    val clean = ResolvedEmbedResource.normalizePath(rawUri).trimEnd('/')
    val slash = clean.lastIndexOf('/')
    return if (slash >= 0) clean.substring(slash + 1) else clean
}
