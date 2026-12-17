package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.SwarmBoardPayload
import dev.antigravity.shared.model.SwarmBoardPost
import dev.antigravity.shared.model.SwarmMemberItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlin.math.max

/**
 * Codec and path resolver for Antigravity native `/swarm` files stored under
 * `<appData>/brain/<coordinatorCascadeId>/.system_generated/swarm/`:
 * - `members.json`: `{"title": "...", "members": {name: {conversation_id, model, role, wake_mode, wait_since, last_read_seq, killed}}}`
 * - `board.jsonl`: append-only JSONL feed `{"seq", "agent", "text", "time", "channel", "mentions", "kind"}`
 * - `swarm.json`: optional remote anchor `{"backend", "swarm_id", "db"}`
 */
public object SwarmBoardFileCodec {

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val mentionRegex = Regex("@([A-Za-z0-9][A-Za-z0-9_.-]{0,31})")

    public data class DecodedRoster(
        public val title: String,
        public val members: List<SwarmMemberItem>,
    )

    public data class DecodedRemoteAnchor(
        public val swarmId: String,
        public val backend: String? = null,
    )

    /**
     * Parses `<appData>/brain/<conv>/.system_generated/swarm/members.json`.
     */
    public fun parseMembersJson(
        text: String,
        isConversationRunning: Boolean = false,
    ): DecodedRoster? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val root = runCatching { lenientJson.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
            ?: return null
        val title = (root["title"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val membersObj = root["members"] as? JsonObject ?: return if (title.isNotEmpty()) {
            DecodedRoster(title = title, members = emptyList())
        } else {
            null
        }
        val items = mutableListOf<SwarmMemberItem>()
        for ((rawName, rawValue) in membersObj) {
            val name = rawName.trim()
            if (name.isEmpty()) continue
            val obj = rawValue as? JsonObject
            val conversationId = (obj?.get("conversation_id") as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: (obj?.get("conversationId") as? JsonPrimitive)?.contentOrNull?.trim()
                    ?.takeIf { it.isNotEmpty() }
            val rawModel = (obj?.get("model") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val role = (obj?.get("role") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                .ifEmpty { if (name.equals("coordinator", ignoreCase = true)) "Coordinator" else "Worker" }
            val wakeMode = (obj?.get("wake_mode") as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: (obj?.get("wakeMode") as? JsonPrimitive)?.contentOrNull?.trim()
                    ?.takeIf { it.isNotEmpty() }
            val waitSince = (obj?.get("wait_since") as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() }
            val killed = (obj?.get("killed") as? JsonPrimitive)?.booleanOrNull == true
            val phase = (obj?.get("phase") as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase().orEmpty()
            val status = deriveMemberStatus(
                killed = killed,
                phase = phase,
                wakeMode = wakeMode,
                waitSince = waitSince,
                isConversationRunning = isConversationRunning,
            )
            items.add(
                SwarmMemberItem(
                    name = name,
                    role = role,
                    status = status,
                    currentTask = null,
                    modelLabel = humanModelLabel(rawModel),
                    conversationId = conversationId,
                    wakeMode = wakeMode,
                )
            )
        }
        val sorted = items.sortedWith(
            compareBy<SwarmMemberItem>(
                { if (it.name.equals("coordinator", ignoreCase = true)) 0 else 1 },
                { statusSortRank(it.status) },
                { it.name.lowercase() },
            )
        )
        return DecodedRoster(title = title, members = sorted)
    }

    /**
     * Parses `<appData>/brain/<conv>/.system_generated/swarm/board.jsonl`.
     * Tolerates trailing partial lines gracefully just like the upstream `swarm_board` sidecar.
     */
    public fun parseBoardJsonl(
        text: String,
        nowEpochMs: Long = currentTimeMillis(),
    ): List<SwarmBoardPost> {
        if (text.isBlank()) return emptyList()
        val posts = mutableListOf<SwarmBoardPost>()
        val lines = text.lineSequence()
        var fallbackSeq = 0L
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty() || !line.startsWith("{")) continue
            val obj = runCatching { lenientJson.parseToJsonElement(line) as? JsonObject }.getOrNull()
                ?: continue
            fallbackSeq += 1L
            val seq = (obj["seq"] as? JsonPrimitive)?.longOrNull ?: fallbackSeq
            val author = (obj["agent"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: (obj["author"] as? JsonPrimitive)?.contentOrNull?.trim()
                    ?.takeIf { it.isNotEmpty() }
                ?: "coordinator"
            val body = (obj["text"] as? JsonPrimitive)?.contentOrNull
                ?: (obj["body"] as? JsonPrimitive)?.contentOrNull
                ?: ""
            if (body.isBlank()) continue
            val channel = (obj["channel"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: "general"
            val kind = (obj["kind"] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase()
                ?.takeIf { it.isNotEmpty() }
                ?: "post"
            val rawTime = (obj["time"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val epochMs = parseIsoOrEpochMillis(rawTime)
            val explicitMentions = (obj["mentions"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.removePrefix("@")?.takeIf { m -> m.isNotEmpty() } }
                .orEmpty()
            val mentions = if (explicitMentions.isNotEmpty()) explicitMentions else extractMentions(body)
            posts.add(
                SwarmBoardPost(
                    id = "seq-$seq",
                    author = author,
                    channel = channel,
                    body = body,
                    timestampLabel = formatTimestampLabel(epochMs, rawTime, nowEpochMs),
                    seq = seq,
                    mentions = mentions,
                    kind = kind,
                    createdAtEpochMs = epochMs,
                )
            )
        }
        return posts.sortedBy { it.seq }
    }

    /**
     * Parses optional `<appData>/brain/<conv>/.system_generated/swarm/swarm.json` remote anchor.
     */
    public fun parseRemoteAnchorJson(text: String): DecodedRemoteAnchor? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val obj = runCatching { lenientJson.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
            ?: return null
        val swarmId = (obj["swarm_id"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: (obj["swarmId"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() }
            ?: return null
        val backend = (obj["backend"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
        return DecodedRemoteAnchor(swarmId = swarmId, backend = backend)
    }

    /**
     * Combines a parsed roster + board posts into a [SwarmBoardPayload], backfilling each
     * worker's latest brief or update into `currentTask` when not explicitly populated.
     */
    public fun assembleBoard(
        swarmId: String,
        roster: DecodedRoster?,
        posts: List<SwarmBoardPost>,
        coordinatorConversationId: String? = swarmId,
        isConversationRunning: Boolean = false,
    ): SwarmBoardPayload? {
        if (roster == null && posts.isEmpty()) return null
        val baseMembers = roster?.members.orEmpty()
        val membersByLower = linkedMapOf<String, SwarmMemberItem>()
        for (m in baseMembers) {
            membersByLower[m.name.lowercase()] = m
        }
        // Synthesize members seen in board posts if roster was partially missing.
        for (post in posts) {
            val authorKey = post.author.lowercase()
            if (authorKey !in membersByLower && !authorKey.equals("system", ignoreCase = true)) {
                membersByLower[authorKey] = SwarmMemberItem(
                    name = post.author,
                    role = if (authorKey == "coordinator") "Coordinator" else "Worker",
                    status = if (isConversationRunning) CortexStepStatus.IN_PROGRESS else CortexStepStatus.DONE,
                )
            }
        }
        // Populate concise `currentTask` preview per member from their most relevant brief or recent post.
        val enrichedMembers = membersByLower.values.map { member ->
            if (!member.currentTask.isNullOrBlank()) {
                member
            } else {
                val briefForMember = posts.firstOrNull { post ->
                    post.mentions.any { it.equals(member.name, ignoreCase = true) } &&
                        (post.kind == "brief" || post.author.equals("coordinator", ignoreCase = true))
                }
                val latestByMember = posts.lastOrNull { it.author.equals(member.name, ignoreCase = true) }
                val previewSource = (latestByMember?.body ?: briefForMember?.body)
                    ?.lineSequence()
                    ?.map { it.trim() }
                    ?.firstOrNull { it.isNotEmpty() }
                    ?.take(140)
                member.copy(currentTask = previewSource)
            }
        }
        val channels = posts.map { it.channel }.filter { it.isNotBlank() }.distinct()
        val headSeq = posts.maxOfOrNull { it.seq } ?: 0L
        val boardStatus = when {
            isConversationRunning || enrichedMembers.any { it.status == CortexStepStatus.IN_PROGRESS } ->
                CortexStepStatus.IN_PROGRESS
            enrichedMembers.any { it.status == CortexStepStatus.WAITING } ->
                CortexStepStatus.WAITING
            else -> CortexStepStatus.DONE
        }
        val resolvedTitle = roster?.title?.takeIf { it.isNotBlank() } ?: "Agent Swarm"
        return SwarmBoardPayload(
            swarmId = swarmId,
            title = resolvedTitle,
            members = enrichedMembers,
            posts = posts,
            status = boardStatus,
            headSeq = headSeq,
            coordinatorConversationId = coordinatorConversationId,
            channels = channels,
        )
    }

    /**
     * Derives ordered candidate `file://` URIs for `<appData>/brain/<cascadeId>/.system_generated/swarm`
     * from zero-RPC local path hints (existing step/artifact URIs, workspace URI, or cached standalone dir).
     */
    public fun candidateSwarmDirectoryUris(
        cascadeId: String,
        brainPathHints: List<String> = emptyList(),
        workspaceUri: String? = null,
        standaloneDir: String? = null,
    ): List<String> {
        val cleanCid = cascadeId.trim()
        if (cleanCid.isEmpty()) return emptyList()
        val seen = linkedSetOf<String>()
        val candidates = mutableListOf<String>()

        fun addSwarmDirPath(rawDirPath: String) {
            val normalized = normalizeFileUri(rawDirPath).trimEnd('/')
            if (normalized.isNotEmpty() && seen.add(normalized)) {
                candidates.add(normalized)
            }
        }

        // 1. Exact appData/brain root extracted from any artifact or step path in the conversation.
        for (hint in brainPathHints) {
            val brainRoot = extractBrainRootPath(hint) ?: continue
            addSwarmDirPath("$brainRoot/$cleanCid/.system_generated/swarm")
        }

        // 2. Standalone dir (e.g. `/Users/<user>/.gemini/antigravity/scratch` or `.../antigravity`).
        standaloneDir?.trim()?.takeIf { it.isNotEmpty() }?.let { dir ->
            val plain = stripFileScheme(dir).trimEnd('/')
            val appDataRoot = when {
                plain.contains("/.gemini/antigravity") ->
                    plain.substringBefore("/.gemini/antigravity") + "/.gemini/antigravity"
                plain.endsWith("/scratch") -> plain.removeSuffix("/scratch")
                else -> plain
            }
            addSwarmDirPath("$appDataRoot/brain/$cleanCid/.system_generated/swarm")
            extractHomeDirectory(plain)?.let { home ->
                addSwarmDirPath("$home/.gemini/antigravity/brain/$cleanCid/.system_generated/swarm")
            }
        }

        // 3. Home directory inferred from workspace URI (e.g. `file:///Users/<user>/...` or `/home/<user>/...`).
        workspaceUri?.trim()?.takeIf { it.isNotEmpty() }?.let { ws ->
            extractHomeDirectory(stripFileScheme(ws))?.let { home ->
                addSwarmDirPath("$home/.gemini/antigravity/brain/$cleanCid/.system_generated/swarm")
            }
        }

        return candidates
    }

    public fun extractMentions(body: String): List<String> {
        if (body.isBlank()) return emptyList()
        val seen = linkedSetOf<String>()
        for (match in mentionRegex.findAll(body)) {
            val name = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (name.isNotEmpty()) seen.add(name)
        }
        return seen.toList()
    }

    public fun humanModelLabel(rawModel: String): String {
        val clean = rawModel.trim()
        if (clean.isEmpty()) return ""
        val withoutPrefix = clean
            .removePrefix("MODEL_")
            .removePrefix("PLACEHOLDER_")
            .replace('_', ' ')
            .trim()
        return withoutPrefix
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .joinToString(" ") { token ->
                if (token.all { it.isDigit() || it == '.' }) {
                    token
                } else {
                    token.lowercase().replaceFirstChar { ch -> ch.uppercaseChar() }
                }
            }
    }

    private fun deriveMemberStatus(
        killed: Boolean,
        phase: String,
        wakeMode: String?,
        waitSince: String?,
        isConversationRunning: Boolean,
    ): CortexStepStatus = when {
        killed || phase.contains("killed") || phase.contains("cancel") -> CortexStepStatus.CANCELLED
        phase.contains("fail") || phase.contains("error") -> CortexStepStatus.ERROR
        phase.contains("starting") || phase.contains("working") -> CortexStepStatus.IN_PROGRESS
        wakeMode.equals("working", ignoreCase = true) -> CortexStepStatus.IN_PROGRESS
        !waitSince.isNullOrBlank() -> if (isConversationRunning) CortexStepStatus.WAITING else CortexStepStatus.DONE
        wakeMode.equals("mentions", ignoreCase = true) || wakeMode.equals("anything", ignoreCase = true) ->
            if (isConversationRunning) CortexStepStatus.WAITING else CortexStepStatus.DONE
        isConversationRunning -> CortexStepStatus.IN_PROGRESS
        else -> CortexStepStatus.DONE
    }

    private fun statusSortRank(status: CortexStepStatus): Int = when (status) {
        CortexStepStatus.IN_PROGRESS, CortexStepStatus.PENDING -> 0
        CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> 1
        CortexStepStatus.ERROR -> 2
        CortexStepStatus.DONE -> 3
        CortexStepStatus.CANCELLED -> 4
        CortexStepStatus.UNSPECIFIED -> 5
    }

    internal fun extractBrainRootPath(rawPath: String): String? {
        val clean = stripFileScheme(rawPath.trim()).replace('\\', '/')
        val idx = clean.indexOf("/brain/")
        if (idx <= 0) return null
        return clean.substring(0, idx + "/brain".length)
    }

    internal fun extractHomeDirectory(rawPath: String): String? {
        val clean = rawPath.trim().replace('\\', '/')
        if (clean.startsWith("/Users/")) {
            val rest = clean.removePrefix("/Users/")
            val user = rest.substringBefore('/').trim()
            if (user.isNotEmpty()) return "/Users/$user"
        }
        if (clean.startsWith("/home/")) {
            val rest = clean.removePrefix("/home/")
            val user = rest.substringBefore('/').trim()
            if (user.isNotEmpty()) return "/home/$user"
        }
        // Windows `/C:/Users/<user>/...` or `C:/Users/<user>/...`
        val winPath = clean.removePrefix("/")
        if (winPath.length > 9 && winPath[1] == ':' && winPath.substring(2).startsWith("/Users/", ignoreCase = true)) {
            val rest = winPath.substring(9)
            val user = rest.substringBefore('/').trim()
            if (user.isNotEmpty()) return "/${winPath.substring(0, 2)}/Users/$user"
        }
        return null
    }

    private fun stripFileScheme(uri: String): String =
        when {
            uri.startsWith("file://", ignoreCase = true) -> uri.removePrefix("file://")
            else -> uri
        }

    private fun normalizeFileUri(pathOrUri: String): String {
        val trimmed = pathOrUri.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("file://", ignoreCase = true)) return trimmed
        return if (trimmed.startsWith("/")) "file://$trimmed" else "file:///$trimmed"
    }

    private fun parseIsoOrEpochMillis(raw: String): Long {
        if (raw.isEmpty()) return 0L
        raw.toLongOrNull()?.let { numeric ->
            return if (numeric > 10_000_000_000L) numeric else numeric * 1000L
        }
        // Lightweight RFC-3339 parser (`YYYY-MM-DDTHH:MM:SS(.sss)?Z`) for KMP commonMain without JVM java.time.
        val match = Regex(
            "^(\\d{4})-(\\d{2})-(\\d{2})[T ](\\d{2}):(\\d{2}):(\\d{2})(?:\\.(\\d+))?(?:Z|([+-])(\\d{2}):?(\\d{2}))?$"
        ).matchEntire(raw) ?: return 0L
        val year = match.groupValues[1].toIntOrNull() ?: return 0L
        val month = match.groupValues[2].toIntOrNull() ?: return 0L
        val day = match.groupValues[3].toIntOrNull() ?: return 0L
        val hour = match.groupValues[4].toIntOrNull() ?: return 0L
        val minute = match.groupValues[5].toIntOrNull() ?: return 0L
        val second = match.groupValues[6].toIntOrNull() ?: return 0L
        val daysSinceEpoch = daysFromCivil(year, month, day)
        var totalSeconds = daysSinceEpoch * 86_400L + hour * 3600L + minute * 60L + second
        val tzSign = match.groupValues[8]
        if (tzSign.isNotEmpty()) {
            val tzH = match.groupValues[9].toIntOrNull() ?: 0
            val tzM = match.groupValues[10].toIntOrNull() ?: 0
            val offsetSeconds = (tzH * 3600L + tzM * 60L) * if (tzSign == "+") 1L else -1L
            totalSeconds -= offsetSeconds
        }
        return totalSeconds * 1000L
    }

    private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
        val y = (if (month <= 2) year - 1 else year).toLong()
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val m = month.toLong()
        val doy = (153 * (m + if (m > 2) -3 else 9) + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    internal fun formatTimestampLabel(epochMs: Long, rawFallback: String, nowEpochMs: Long): String {
        if (epochMs <= 0L) {
            return rawFallback.takeIf { it.isNotEmpty() && it.length <= 16 } ?: "just now"
        }
        val diffSec = max(0L, (nowEpochMs - epochMs) / 1000L)
        return when {
            diffSec < 60L -> "just now"
            diffSec < 3600L -> "${diffSec / 60L}m ago"
            diffSec < 86_400L -> "${diffSec / 3600L}h ago"
            else -> "${diffSec / 86_400L}d ago"
        }
    }
}
