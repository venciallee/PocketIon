package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AppNotes
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.ResilientEnumSerializer
import dev.antigravity.shared.model.UeWords
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

// MARK: - SemVer Parsing (`AntigravitySemVer`)

/**
 * Semantic version parsed from Antigravity Desktop / Cloud Relay metadata (`"v2.32.0"`,
 * `"2.33.1-beta.1"`, `"3.0.0"`). Returns `null` when a host does not advertise a parseable version
 * (never fabricates a fake default).
 */
@Serializable
public data class AntigravitySemVer(
    public val major: Int,
    public val minor: Int,
    public val patch: Int,
    public val prerelease: String? = null,
) : Comparable<AntigravitySemVer> {

    override fun toString(): String {
        val pre = prerelease?.takeIf { it.isNotEmpty() }
        return if (pre != null) "v$major.$minor.$patch-$pre" else "v$major.$minor.$patch"
    }

    override fun compareTo(other: AntigravitySemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        val lPre = prerelease?.takeIf { it.isNotEmpty() }
        val rPre = other.prerelease?.takeIf { it.isNotEmpty() }
        return when {
            lPre == null && rPre == null -> 0
            lPre != null && rPre == null -> -1 // prerelease < stable release
            lPre == null && rPre != null -> 1
            else -> comparePrerelease(lPre!!, rPre!!)
        }
    }

    public companion object {
        private val SEMVER_REGEX = Regex(
            """(?:^|[^0-9])v?(\d+)\.(\d+)(?:\.(\d+))?(?:-([A-Za-z0-9.\-]+))?"""
        )

        /**
         * Parses a version string such as `"v2.32.0"`, `"2.33.1-rc.1"`, `"3.0"`, or `"Antigravity v2.33.0"`.
         */
        public fun parse(raw: String?): AntigravitySemVer? {
            val trimmed = raw?.trim() ?: return null
            if (trimmed.isEmpty()) return null
            val lower = trimmed.lowercase()
            if (lower == "unknown" || lower == "n/a" || lower == "none") return null

            val match = SEMVER_REGEX.find(trimmed) ?: return null
            val major = match.groups[1]?.value?.toIntOrNull() ?: return null
            val minor = match.groups[2]?.value?.toIntOrNull() ?: return null
            val patch = match.groups[3]?.value?.toIntOrNull() ?: 0
            val prerelease = match.groups[4]?.value?.takeIf { it.isNotEmpty() }
            return AntigravitySemVer(
                major = major,
                minor = minor,
                patch = patch,
                prerelease = prerelease,
            )
        }

        private fun comparePrerelease(lhs: String, rhs: String): Int {
            val lParts = lhs.split('.')
            val rParts = rhs.split('.')
            val count = minOf(lParts.size, rParts.size)
            for (i in 0 until count) {
                val lp = lParts[i]
                val rp = rParts[i]
                if (lp == rp) continue
                val lNum = lp.toLongOrNull()
                val rNum = rp.toLongOrNull()
                val cmp = when {
                    lNum != null && rNum != null -> lNum.compareTo(rNum)
                    lNum != null -> -1
                    rNum != null -> 1
                    else -> lp.compareTo(rp, ignoreCase = true).let { if (it != 0) it else lp.compareTo(rp) }
                }
                if (cmp != 0) return cmp
            }
            return lParts.size.compareTo(rParts.size)
        }
    }
}

// MARK: - Host Capabilities & Per-Host Profile

/**
 * Runtime-discovered capabilities of a paired Antigravity Desktop / Companion Bridge host.
 *
 * Designed for **zero upstream cooperation**: capabilities are discovered via passive response
 * fingerprinting (`ListInstances`, `GetCascadeModelConfigs`, Bridge headers) and lazy
 * error-classification negative caching (`404 / 501 / unimplemented`), with optional SemVer
 * priors only as a non-blocking hint.
 */
@Serializable(with = HostCapabilitySerializer::class)
public enum class HostCapability(
    public val minimumRecommendedVersion: AntigravitySemVer?,
    public val rpcMethods: List<String>,
) {
    JETBOX_SUMMARIES(
        minimumRecommendedVersion = AntigravitySemVer(2, 0, 11),
        rpcMethods = listOf("JetboxSubscribeToSummaries"),
    ),
    SIDECAR_AUTOMATIONS(
        minimumRecommendedVersion = AntigravitySemVer(2, 20, 0),
        rpcMethods = listOf(
            "GetSidecars",
            "ManageSidecar",
            "GetSidecarEvents",
            "ListTriggers",
            "CreateTrigger",
            "UpdateTrigger",
            "RunTrigger",
            "DeleteTrigger",
            "ListTriggerOptions",
            "RenewTriggerCredentials",
        ),
    ),
    CONVERSATION_ANNOTATIONS(
        minimumRecommendedVersion = AntigravitySemVer(2, 10, 0),
        rpcMethods = listOf("UpdateConversationAnnotations", "DeleteCascadeTrajectory"),
    ),
    TURN_DIFF(
        minimumRecommendedVersion = AntigravitySemVer(2, 33, 0),
        rpcMethods = listOf("GetTrajectoryFileDiffs", "GetTurnDiff", "RevertDiffHunk", "SendDiffReviewComments"),
    ),
    GIT_VCS(
        minimumRecommendedVersion = AntigravitySemVer(2, 33, 0),
        rpcMethods = listOf("GitStage", "GitUnstage", "GitDiscard", "GitStageFile", "GitUnstageFile", "GitDiscardFile", "GitCommit", "GitPush"),
    ),
    BACKGROUND_TASK_LIST(
        minimumRecommendedVersion = null,
        rpcMethods = listOf("ListBackgroundTasks"),
    ),
    CONVERSATION_OVERVIEW(
        minimumRecommendedVersion = AntigravitySemVer(2, 33, 0),
        rpcMethods = listOf("GetConversationOverview"),
    ),
    SIDE_QUESTION(
        minimumRecommendedVersion = AntigravitySemVer(2, 33, 0),
        rpcMethods = listOf("SendSideQuestion"),
    ),
    REVERT_TO_STEP(
        minimumRecommendedVersion = AntigravitySemVer(2, 15, 0),
        rpcMethods = listOf("RevertToCascadeStep", "GetRevertPreview"),
    ),
    PERMISSION_PRESET(
        minimumRecommendedVersion = AntigravitySemVer(2, 33, 0),
        rpcMethods = listOf(
            "JetboxReadUserConfig",
            "JetboxSubscribeToState",
            "JetboxWriteState",
            "GetPermissionSettings",
            "UpdatePermissionSettings",
            "SetPermissionPreset",
        ),
    ),
    CUSTOMIZATIONS_CATALOG(
        minimumRecommendedVersion = AntigravitySemVer(2, 33, 0),
        rpcMethods = listOf("GetAllPlugins", "GetAllSkills", "GetCustomizationsCatalog", "RefreshMcpServers", "RestartMcpServer", "TogglePlugin", "InstallCascadePlugin", "InstallPlugin"),
    ),
    FULL_TEXT_SEARCH(
        minimumRecommendedVersion = AntigravitySemVer(2, 33, 0),
        rpcMethods = listOf("SearchConversations", "SearchAllConversations"),
    ),
    BACKGROUND_TASK_CONTROL(
        minimumRecommendedVersion = AntigravitySemVer(2, 33, 0),
        rpcMethods = listOf("CancelBackgroundTask", "ForceStopCascadeTree", "StopSubagent"),
    ),
    THINKING_EFFORT_EXTRA(
        minimumRecommendedVersion = AntigravitySemVer(2, 33, 0),
        rpcMethods = emptyList(),
    ),
    ORCHESTRATOR_MODELS(
        minimumRecommendedVersion = AntigravitySemVer(2, 33, 0),
        rpcMethods = emptyList(),
    ),
    USAGE_QUOTA(
        minimumRecommendedVersion = AntigravitySemVer(2, 33, 0),
        rpcMethods = listOf("RetrieveUserQuotaSummary"),
    ),
    STREAM_CHUNKING(
        minimumRecommendedVersion = AntigravitySemVer(2, 0, 0),
        rpcMethods = emptyList(),
    ),
    AGENT_STATE_PAGING(
        minimumRecommendedVersion = AntigravitySemVer(2, 30, 0),
        rpcMethods = listOf("RequestAgentStatePageUpdate"),
    ),
    ANALYTICS_FEEDBACK(
        minimumRecommendedVersion = AntigravitySemVer(2, 10, 0),
        rpcMethods = listOf("RecordAnalyticsEvent"),
    ),
    WORKSPACE_FILE_SEARCH(
        minimumRecommendedVersion = AntigravitySemVer(2, 33, 0),
        rpcMethods = listOf("SearchFiles", "SearchWorkspaceFiles"),
    ),
    REMOTE_DIRECTORY_BROWSER(
        minimumRecommendedVersion = AntigravitySemVer(2, 33, 0),
        rpcMethods = listOf("GetLocalUserInfo", "ReadDir", "StatUri", "CreateDirectory"),
    ),
    FORK_CONVERSATION(
        minimumRecommendedVersion = AntigravitySemVer(2, 38, 0),
        rpcMethods = listOf("ForkConversation"),
    ),
    REPO_BRANCHES(
        minimumRecommendedVersion = AntigravitySemVer(2, 33, 0),
        rpcMethods = listOf("GetRepoInfos", "CreateWorktree"),
    ),
    SLASH_COMMANDS(
        minimumRecommendedVersion = AntigravitySemVer(2, 33, 0),
        rpcMethods = listOf("GetSlashCommands", "GetAllWorkflows", "ListMcpPrompts"),
    );

    /**
     * What a person calls it: a tag in the version notice, and the start of "… needs Antigravity 2.33.0 or later."
     *
     * Swift twin: `HostCapability.title`.
     */
    public fun title(language: AppLanguage): String = when (this) {
        JETBOX_SUMMARIES -> language.t("Live conversation list", "实时对话列表")
        SIDECAR_AUTOMATIONS -> language.t("Automations", "自动化")
        CONVERSATION_ANNOTATIONS -> language.t("Conversation settings", "对话设置")
        TURN_DIFF -> language.t("Changed files", "变更文件")
        GIT_VCS -> language.t("Commit and push", "提交与推送")
        BACKGROUND_TASK_LIST -> language.t("Background tasks", "后台任务")
        CONVERSATION_OVERVIEW -> language.t("Conversation overview", "对话概览")
        SIDE_QUESTION -> language.t("Side question", "旁路提问")
        REVERT_TO_STEP -> language.t("Revert conversation", "回退对话")
        PERMISSION_PRESET -> language.t("Permissions", "权限")
        CUSTOMIZATIONS_CATALOG -> language.t("Plugins", "插件")
        FULL_TEXT_SEARCH -> language.t("Search in messages", "搜索消息内容")
        BACKGROUND_TASK_CONTROL -> language.t("Stop background tasks", "停止后台任务")
        THINKING_EFFORT_EXTRA -> language.t("Extra thinking effort", "更高思考强度")
        ORCHESTRATOR_MODELS -> language.t("Orchestrator models", "编排模型")
        USAGE_QUOTA -> language.t("Model usage", "模型用量")
        STREAM_CHUNKING -> language.t("Live replies", "实时回复")
        AGENT_STATE_PAGING -> UeWords.earlierMessages(language)
        ANALYTICS_FEEDBACK -> language.t("Rate a reply", "评价回复")
        WORKSPACE_FILE_SEARCH -> language.t("Project file search (@)", "项目文件搜索（@）")
        REMOTE_DIRECTORY_BROWSER -> language.t("Folder browser", "文件夹浏览")
        FORK_CONVERSATION -> language.t("Fork conversation", "分叉对话")
        REPO_BRANCHES -> language.t("Branches", "分支")
        SLASH_COMMANDS -> language.t("Commands (/)", "命令（/）")
    }

    public companion object {
        private val methodToCapability: Map<String, HostCapability> = buildMap {
            for (cap in HostCapability.entries) {
                for (method in cap.rpcMethods) {
                    put(method, cap)
                }
            }
        }

        public fun capabilityForMethod(method: String): HostCapability? =
            methodToCapability[method]

        /**
         * Core baseline & liveness-probe RPC methods expected across supported Desktop hosts.
         * These methods are NEVER permanently short-circuited by negative caching and serve
         * as the canonical allowlist for static RPC registration guardrails.
         */
        public val coreBaselineMethods: Set<String> = setOf(
            "CancelCascadeInvocation",
            "CreateAutomation",
            "CreateProject",
            "CreateProjectWorkspace",
            "DeleteAgentMessage",
            "GetAllCascadeTrajectories",
            "GetArtifactSnapshots",
            "GetAvailableModels",
            "GetCascadeModelConfigData",
            "GetCascadeModelConfigs",
            "GetCascadeTrajectory",
            "GetCascadeTrajectorySteps",
            "GetRevisionArtifact",
            "GetStandaloneDir",
            "GetUserStatus",
            "GetWorkspaceInfos",
            "HandleCascadeUserInteraction",
            "ListAutomations",
            "ListAvailableResources",
            "ListProjects",
            "LoadTrajectory",
            "MoveCascadeToWorkspace",
            "OpenWorkspaceInFinder",
            "ProjectUpdatesStream",
            "ReadArtifactFile",
            "ReadFile",
            "ReadProject",
            "SendPlanReviewComments",
            "SendUserCascadeMessage",
            "SetAutomationPaused",
            "StartCascade",
            "StreamAgentStateUpdates",
            "StreamCascadeReactiveUpdates",
            "TriggerAutomationNow",
        )

        /**
         * Legacy / Companion-Bridge alias RPCs that automatically fall back to upstream
         * `UpdateConversationAnnotations` or `DeleteCascadeTrajectory` on HTTP 404/501.
         */
        public val legacyAliasMethods: Set<String> = setOf(
            "ArchiveCascade",
            "DeleteCascade",
            "PinCascade",
            "RenameCascade",
        )

        /**
         * Requests that are not in the upstream catalog (`legacyUnverifiedQuarantine`). Some hosts may still
         * answer them; after one refusal a host is not asked again on the same connection.
         */
        public val unverifiedOptionalMethods: Set<String> = setOf("GetAllCustomAgentConfigs")

        /**
         * Complete set of registered Connect-RPC methods (core + legacy aliases + optional capabilities).
         */
        public val allRegisteredMethods: Set<String> = buildSet {
            addAll(coreBaselineMethods)
            addAll(legacyAliasMethods)
            addAll(unverifiedOptionalMethods)
            for (cap in entries) {
                addAll(cap.rpcMethods)
            }
        }

        /**
         * Inverse-allowlist negative-caching policy: every non-core RPC (including future optional
         * RPCs not yet assigned a dedicated [HostCapability] case) is automatically cached as
         * unsupported per host upon `404/501/unimplemented`.
         */
        public fun shouldNegativeCacheOnUnimplemented(method: String): Boolean =
            method !in coreBaselineMethods
    }
}

public object HostCapabilitySerializer : ResilientEnumSerializer<HostCapability>(
    serialName = "dev.antigravity.shared.protocol.HostCapability",
    entriesProvider = { HostCapability.entries },
    fallbackProvider = { HostCapability.STREAM_CHUNKING },
)

/**
 * Tri-state capability support status discovered for a host.
 */
@Serializable(with = CapabilitySupportStateSerializer::class)
public enum class CapabilitySupportState {
    UNKNOWN,
    SUPPORTED,
    UNSUPPORTED,
}

public object CapabilitySupportStateSerializer : ResilientEnumSerializer<CapabilitySupportState>(
    serialName = "dev.antigravity.shared.protocol.CapabilitySupportState",
    entriesProvider = { CapabilitySupportState.entries },
    fallbackProvider = { CapabilitySupportState.UNKNOWN },
)

/**
 * Runtime-observed server behavior when `RequestAgentStatePageUpdate` requests an earlier step window.
 * Verified dynamically against actual returned indices rather than assumed from prose docs.
 */
@Serializable(with = AgentStatePageUpdateSemanticsSerializer::class)
public enum class AgentStatePageUpdateSemantics {
    UNKNOWN,
    DELTA_ONLY,
    REPLACE_WINDOW,
    CUMULATIVE_SNAPSHOT,
    UNSUPPORTED,
}

public object AgentStatePageUpdateSemanticsSerializer : ResilientEnumSerializer<AgentStatePageUpdateSemantics>(
    serialName = "dev.antigravity.shared.protocol.AgentStatePageUpdateSemantics",
    entriesProvider = { AgentStatePageUpdateSemantics.entries },
    fallbackProvider = { AgentStatePageUpdateSemantics.UNKNOWN },
)

/**
 * Immutable per-host runtime compatibility profile tracking version, Bridge polyfills,
 * positive/negative RPC method caches, stripped unknown proto fields, enum downgrades,
 * runtime-discovered trajectory step ceilings, and verified paging semantics.
 */
@Serializable
public data class HostCapabilityProfile(
    public val hostKey: String = "default",
    public val reportedVersion: String? = null,
    public val isCompanionBridge: Boolean = false,
    public val bridgeSupportedMethods: Set<String> = emptySet(),
    public val supportedMethods: Set<String> = emptySet(),
    public val unsupportedMethods: Set<String> = emptySet(),
    public val strippedFieldsByMethod: Map<String, Set<String>> = emptyMap(),
    public val downgradedEnumsByMethod: Map<String, Map<String, String>> = emptyMap(),
    public val passiveSignals: Map<HostCapability, CapabilitySupportState> = emptyMap(),
    public val learnedJsonStepCeiling: Int? = null,
    public val binaryProtobufStepsUnsupported: Boolean = false,
    public val pageUpdateSemantics: AgentStatePageUpdateSemantics = AgentStatePageUpdateSemantics.UNKNOWN,
    public val supportsNegativeStreamStartIndex: Boolean? = null,
    public val stepOffsetIgnored: Boolean = false,
    public val updatedAtEpochMs: Long = currentTimeMillis(),
) {
    public val parsedVersion: AntigravitySemVer?
        get() = AntigravitySemVer.parse(normalizedVersionString(reportedVersion))

    public val displayVersionLabel: String
        get() {
            parsedVersion?.let { return it.toString() }
            normalizedVersionString(reportedVersion)?.let { return it }
            return "Version unknown"
        }

    /**
     * Updates reported version; if the host upgraded/downgraded to a different version,
     * clears stale negative caches and learned trajectory ceilings so capabilities re-probe automatically.
     */
    public fun updateReportedVersion(newVersion: String?): HostCapabilityProfile {
        val normalized = normalizedVersionString(newVersion) ?: return this
        val existing = normalizedVersionString(reportedVersion)
        return if (existing != null && existing != normalized) {
            copy(
                reportedVersion = normalized,
                unsupportedMethods = emptySet(),
                strippedFieldsByMethod = emptyMap(),
                downgradedEnumsByMethod = emptyMap(),
                passiveSignals = emptyMap(),
                learnedJsonStepCeiling = null,
                binaryProtobufStepsUnsupported = false,
                pageUpdateSemantics = AgentStatePageUpdateSemantics.UNKNOWN,
                supportsNegativeStreamStartIndex = null,
                stepOffsetIgnored = false,
                updatedAtEpochMs = currentTimeMillis(),
            )
        } else {
            copy(
                reportedVersion = normalized,
                updatedAtEpochMs = currentTimeMillis(),
            )
        }
    }

    public fun recordMethodSupported(method: String): HostCapabilityProfile {
        val nextSupported = supportedMethods + method
        val nextUnsupported = unsupportedMethods - method
        val cap = HostCapability.capabilityForMethod(method)
        val nextSignals = if (cap != null) {
            passiveSignals + (cap to CapabilitySupportState.SUPPORTED)
        } else {
            passiveSignals
        }
        return copy(
            supportedMethods = nextSupported,
            unsupportedMethods = nextUnsupported,
            passiveSignals = nextSignals,
            updatedAtEpochMs = currentTimeMillis(),
        )
    }

    public fun recordMethodUnsupported(method: String): HostCapabilityProfile {
        if (method in bridgeSupportedMethods) return this
        val nextUnsupported = unsupportedMethods + method
        val nextSupported = supportedMethods - method
        val cap = HostCapability.capabilityForMethod(method)
        val nextSignals = if (cap != null) {
            val anySupported = cap.rpcMethods.any { it in nextSupported || it in bridgeSupportedMethods }
            if (!anySupported) {
                passiveSignals + (cap to CapabilitySupportState.UNSUPPORTED)
            } else {
                passiveSignals
            }
        } else {
            passiveSignals
        }
        return copy(
            supportedMethods = nextSupported,
            unsupportedMethods = nextUnsupported,
            passiveSignals = nextSignals,
            updatedAtEpochMs = currentTimeMillis(),
        )
    }

    public fun recordBridgeCapabilities(methods: Set<String>): HostCapabilityProfile {
        if (methods.isEmpty()) return this
        val nextBridge = bridgeSupportedMethods + methods
        val nextUnsupported = unsupportedMethods - methods
        val nextSignals = passiveSignals.toMutableMap()
        for (method in methods) {
            HostCapability.capabilityForMethod(method)?.let { cap ->
                nextSignals[cap] = CapabilitySupportState.SUPPORTED
            }
        }
        return copy(
            isCompanionBridge = true,
            bridgeSupportedMethods = nextBridge,
            unsupportedMethods = nextUnsupported,
            passiveSignals = nextSignals,
            updatedAtEpochMs = currentTimeMillis(),
        )
    }

    public fun recordStrippedField(fieldName: String, forMethod: String): HostCapabilityProfile {
        val existing = strippedFieldsByMethod[forMethod].orEmpty()
        return copy(
            strippedFieldsByMethod = strippedFieldsByMethod + (forMethod to (existing + fieldName)),
            updatedAtEpochMs = currentTimeMillis(),
        )
    }

    public fun recordDowngradedEnum(
        from: String,
        to: String,
        forMethod: String,
    ): HostCapabilityProfile {
        val existing = downgradedEnumsByMethod[forMethod].orEmpty()
        return copy(
            downgradedEnumsByMethod = downgradedEnumsByMethod + (forMethod to (existing + (from to to))),
            updatedAtEpochMs = currentTimeMillis(),
        )
    }

    public fun recordPassiveSignal(
        capability: HostCapability,
        state: CapabilitySupportState,
    ): HostCapabilityProfile = copy(
        passiveSignals = passiveSignals + (capability to state),
        updatedAtEpochMs = currentTimeMillis(),
    )

    /**
     * Records a runtime-observed JSON trajectory step ceiling for this host, keeping the
     * tightest positive ceiling so future large trajectories skip doomed JSON probes.
     */
    public fun recordJsonStepCeiling(ceiling: Int): HostCapabilityProfile {
        if (ceiling <= 0) return this
        val nextCeiling = learnedJsonStepCeiling?.let { minOf(it, ceiling) } ?: ceiling
        return copy(
            learnedJsonStepCeiling = nextCeiling,
            updatedAtEpochMs = currentTimeMillis(),
        )
    }

    /**
     * Records that this host explicitly rejected binary `application/proto` trajectory step requests.
     */
    public fun recordBinaryProtobufStepsUnsupported(): HostCapabilityProfile = copy(
        binaryProtobufStepsUnsupported = true,
        updatedAtEpochMs = currentTimeMillis(),
    )

    public fun recordPageUpdateSemantics(semantics: AgentStatePageUpdateSemantics): HostCapabilityProfile = copy(
        pageUpdateSemantics = semantics,
        updatedAtEpochMs = currentTimeMillis(),
    )

    public fun recordNegativeStreamStartSupport(supported: Boolean): HostCapabilityProfile = copy(
        supportsNegativeStreamStartIndex = supported,
        updatedAtEpochMs = currentTimeMillis(),
    )

    public fun recordStepOffsetIgnored(ignored: Boolean = true): HostCapabilityProfile = copy(
        stepOffsetIgnored = ignored,
        updatedAtEpochMs = currentTimeMillis(),
    )

    public fun formatPagingCapabilitySummary(): String {
        val neg = when (supportsNegativeStreamStartIndex) {
            true -> "yes"
            false -> "no"
            null -> "unverified"
        }
        return "pageUpdate=${pageUpdateSemantics.name.lowercase()} negStreamStart=$neg " +
            "stepOffsetIgnored=$stepOffsetIgnored protoUnsupported=$binaryProtobufStepsUnsupported " +
            "jsonCeiling=${learnedJsonStepCeiling ?: "none"}"
    }

    /**
     * Returns `true` only when this host has previously demonstrated a JSON step ceiling at or below [knownStepCount].
     */
    public fun shouldPreferBinaryProtobufSteps(knownStepCount: Int): Boolean {
        val ceiling = learnedJsonStepCeiling ?: return false
        if (binaryProtobufStepsUnsupported || knownStepCount <= 0 || ceiling <= 0) return false
        return knownStepCount >= ceiling
    }

    public fun isMethodKnownUnsupported(method: String): Boolean =
        method in unsupportedMethods && method !in bridgeSupportedMethods

    /**
     * Evaluates authoritative runtime support state for [capability].
     * Runtime observations and Bridge declarations always supersede version priors.
     */
    public fun supportState(capability: HostCapability): CapabilitySupportState {
        val methods = capability.rpcMethods
        if (methods.any { it in bridgeSupportedMethods || it in supportedMethods }) {
            return CapabilitySupportState.SUPPORTED
        }
        passiveSignals[capability]?.takeIf { it != CapabilitySupportState.UNKNOWN }?.let {
            return it
        }
        if (methods.isNotEmpty() && methods.any { it in unsupportedMethods }) {
            return CapabilitySupportState.UNSUPPORTED
        }
        return CapabilitySupportState.UNKNOWN
    }

    /**
     * Advisory version-prior hint (true when a known older SemVer predates the capability and
     * neither the host nor a Companion Bridge has confirmed support).
     */
    public fun isOlderThanRecommendedVersion(capability: HostCapability): Boolean {
        if (supportState(capability) == CapabilitySupportState.SUPPORTED) return false
        val parsed = parsedVersion ?: return false
        val minVer = capability.minimumRecommendedVersion ?: return false
        return parsed < minVer
    }

    /**
     * Honest user-facing explanation when an older Antigravity rejects a newer mobile feature. [computer] is the name of
     * the one this profile belongs to.
     */
    public fun userFacingUnsupportedMessage(
        capability: HostCapability,
        language: AppLanguage = AppLanguage.ENGLISH,
        computer: String? = null,
    ): String {
        val title = capability.title(language)
        val needed = capability.minimumRecommendedVersion?.toString()?.removePrefix("v")
        val need = if (needed != null) {
            language.t("$title needs Antigravity $needed or later.", "${title}需要 Antigravity $needed 或更高版本。")
        } else {
            language.t("$title needs a newer Antigravity.", "${title}需要更新版本的 Antigravity。")
        }
        val current = (parsedVersion?.toString() ?: normalizedVersionString(reportedVersion))
            ?.removePrefix("v")?.takeIf { it.isNotBlank() } ?: return need
        val has = ComputerWords.fill(language.t("{name} has $current.", "{name} 上是 $current。"), computer, language)
        return need + language.t(" ", "") + has
    }

    public companion object {
        public fun normalizedVersionString(raw: String?): String? {
            val trimmed = raw?.trim() ?: return null
            if (trimmed.isEmpty()) return null
            val lower = trimmed.lowercase()
            if (lower == "unknown" || lower == "n/a" || lower == "none") return null
            return trimmed
        }

        /**
         * Classifies whether a `RequestAgentStatePageUpdate` response delivered only the newly
         * requested delta, replaced the window with `[requestedStart, requestedEndExclusive)`, or
         * re-sent a cumulative snapshot containing previously received tail steps.
         */
        public fun classifyPageUpdateResponse(
            requestedStart: Int,
            requestedEndExclusive: Int?,
            previousMinIndex: Int?,
            previousMaxIndex: Int?,
            returnedIndices: List<Int>,
        ): AgentStatePageUpdateSemantics {
            if (returnedIndices.isEmpty()) return AgentStatePageUpdateSemantics.UNKNOWN
            val minRet = returnedIndices.min()
            val maxRet = returnedIndices.max()
            val effectiveEnd = requestedEndExclusive ?: previousMinIndex
            if (previousMinIndex != null && previousMaxIndex != null && requestedStart < previousMinIndex) {
                val overlapsOldTail = returnedIndices.any { it >= previousMinIndex }
                if (overlapsOldTail && maxRet >= previousMaxIndex && minRet <= requestedStart) {
                    return AgentStatePageUpdateSemantics.CUMULATIVE_SNAPSHOT
                }
                if (!overlapsOldTail && effectiveEnd != null && maxRet < effectiveEnd) {
                    return AgentStatePageUpdateSemantics.DELTA_ONLY
                }
            }
            if (effectiveEnd != null && minRet >= requestedStart && maxRet < effectiveEnd) {
                return AgentStatePageUpdateSemantics.REPLACE_WINDOW
            }
            return AgentStatePageUpdateSemantics.UNKNOWN
        }
    }
}

// MARK: - Protocol Compatibility Engine (Zero-Upstream Self-Healing Helpers)

/**
 * Stateless protocol compatibility utilities shared by **both** Direct LAN and Official Cloud Relay channels.
 * Mirrors Swift `ProtocolCompatibilityEngine` and `scripts/mac-companion-bridge.py` 1:1.
 */
public object ProtocolCompatibilityEngine {
    private val json = Json { ignoreUnknownKeys = true }

    private val UNKNOWN_FIELD_PATTERNS: List<Regex> = listOf(
        Regex("""unknown field\s+["'`]+([A-Za-z0-9_]+)["'`]+""", RegexOption.IGNORE_CASE),
        Regex("""no such field\s+["'`]+([A-Za-z0-9_]+)["'`]+""", RegexOption.IGNORE_CASE),
        Regex("""unrecognized field\s+["'`]+([A-Za-z0-9_]+)["'`]+""", RegexOption.IGNORE_CASE),
    )

    private val INVALID_ENUM_PATTERNS: List<Regex> = listOf(
        Regex("""invalid value for enum[^"'`]*["'`]+([A-Za-z0-9_\-]+)["'`]+""", RegexOption.IGNORE_CASE),
        Regex("""unknown enum value[^"'`]*["'`]+([A-Za-z0-9_\-]+)["'`]+""", RegexOption.IGNORE_CASE),
        Regex("""invalid enum value[^"'`]*["'`]+([A-Za-z0-9_\-]+)["'`]+""", RegexOption.IGNORE_CASE),
    )

    private val VERSION_HEADER_KEYS: Set<String> = setOf(
        "x-antigravity-desktop-version",
        "x-antigravity-server-version",
        "x-codeium-server-version",
        "x-language-server-version",
    )

    /**
     * Returns `true` when [error] indicates the remote `language_server` does not implement the requested RPC method.
     */
    public fun isMethodUnimplementedError(error: Throwable): Boolean {
        val http = error as? AntigravityRpcError.HttpError ?: return false
        return isMethodUnimplementedResponse(http.statusCode, http.body)
    }

    /**
     * Returns `true` when an HTTP/Connect error indicates a missing trajectory/conversation resource
     * (e.g. HTTP 404 `[5,"not_found: trajectory not found (error ID: ...)"]`) from a live `language_server`,
     * as opposed to an unimplemented RPC method or an offline host.
     */
    public fun isTrajectoryNotFoundResponse(statusCode: Int, body: String): Boolean {
        val lower = body.lowercase()
        val isAuthSessionError = lower.contains("google sign-in session") ||
            lower.contains("auth session") ||
            lower.contains("login session")
        if (lower.contains("trajectory not found") ||
            lower.contains("cascade not found") ||
            lower.contains("conversation not found") ||
            lower.contains("unknown cascade") ||
            (lower.contains("agent state") && lower.contains("not found")) ||
            (!isAuthSessionError && lower.contains("session not found"))
        ) {
            return true
        }
        return statusCode == 404 &&
            lower.contains("not_found") &&
            !lower.contains("method not found") &&
            !lower.contains("unimplemented") &&
            !lower.contains("instance")
    }

    public fun isTrajectoryNotFoundError(error: Throwable): Boolean {
        val http = error as? AntigravityRpcError.HttpError ?: return false
        return isTrajectoryNotFoundResponse(http.statusCode, http.body)
    }

    /**
     * Returns `true` when a paged binary `GetCascadeTrajectorySteps` request failed because of the
     * request itself — the host cannot serve binary steps, its answer could not be decoded, or the
     * conversation is not loaded on the host — so the full-history path (JSON steps, trajectory
     * wake) can still succeed.
     *
     * Returns `false` for everything else, in particular a device-side timeout, a transport error,
     * a gateway status or an unavailable desktop tunnel: a download of the whole conversation
     * cannot succeed over a link that just failed to deliver one small page.
     */
    public fun canFullHistoryRecoverPagedStepsFailure(error: Throwable): Boolean {
        if (isInstanceNotRegisteredError(error)) return false
        return error is AntigravityRpcError.DecodingError ||
            AntigravityKmpRpcClient.isBinaryProtobufUnsupportedError(error) ||
            isTrajectoryNotFoundError(error)
    }

    /**
     * Returns `true` when `HandleCascadeUserInteraction` fails because the waiting step's input gate
     * is no longer registered on `language_server` (e.g. HTTP 500
     * `[2,"input not registered for step 4 (error ID: ...)"]`) because the turn already advanced,
     * timed out, or was resolved on another client.
     */
    public fun isInteractionInputNotRegisteredResponse(body: String): Boolean {
        val lower = body.lowercase()
        return lower.contains("input not registered") ||
            lower.contains("already resolved on desktop") ||
            lower.contains("already resolved")
    }

    public fun isInteractionInputNotRegisteredError(error: Throwable): Boolean {
        if (error is AntigravityRpcError.HttpError) {
            return isInteractionInputNotRegisteredResponse(error.body)
        }
        return isInteractionInputNotRegisteredResponse(error.message.orEmpty())
    }

    /**
     * Returns `true` when a Google Cloud Relay `ProxyCommand` error indicates the target Desktop
     * instance is no longer registered or reachable (for example, Boq HTTP 400
     * `[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo",...]]]`).
     */
    public fun isInstanceNotRegisteredResponse(statusCode: Int, body: String): Boolean {
        if (isTrajectoryNotFoundResponse(statusCode, body)) return false
        if (statusCode !in setOf(400, 404, 412, 502, 503)) return false
        val detail = unwrapErrorDetail(body, statusCode = statusCode).lowercase()
        val rawLower = body.lowercase()
        fun matches(text: String): Boolean =
            text.contains("instance not registered") ||
                text.contains("instance is not registered") ||
                text.contains("instance_not_registered") ||
                text.contains("instance not found") ||
                text.contains("instance is offline") ||
                text.contains("instance offline") ||
                text.contains("instance disconnected") ||
                text.contains("target instance not connected") ||
                text.contains("no active tunnel") ||
                text.contains("tunnel not found") ||
                text.contains("tunnel_unavailable") ||
                text.contains("tunnel unavailable") ||
                text.contains("no tunnel found")
        return matches(detail) || matches(rawLower)
    }

    public fun isInstanceNotRegisteredError(error: Throwable): Boolean {
        val http = error as? AntigravityRpcError.HttpError ?: return false
        return isInstanceNotRegisteredResponse(http.statusCode, http.body)
    }

    internal fun isResourceNotFoundResponse(statusCode: Int, body: String): Boolean {
        if (isTrajectoryNotFoundResponse(statusCode, body)) return true
        if (isInstanceNotRegisteredResponse(statusCode, body)) return true
        val lower = body.lowercase()
        return lower.contains("project not found") ||
            lower.contains("artifact not found") ||
            lower.contains("step not found") ||
            lower.contains("file not found")
    }

    public fun isMethodUnimplementedResponse(statusCode: Int, body: String): Boolean {
        if (statusCode == 501) return true
        if (isResourceNotFoundResponse(statusCode, body)) return false
        if (statusCode == 404) return true
        val lower = body.lowercase()
        return lower.contains("unimplemented") ||
            lower.contains("unknown method") ||
            lower.contains("method not found") ||
            lower.contains("not implemented")
    }

    /**
     * Returns `true` when Google Cloud Relay (`ApiService/ProxyCommand`) wraps an unimplemented
     * optional Desktop RPC (such as `SearchWorkspaceFiles`) as Boq HTTP 500 `[2,"Unknown Error."]`.
     */
    public fun isRelayUnknownMethodFallbackError(error: Throwable): Boolean {
        val http = error as? AntigravityRpcError.HttpError ?: return false
        if (http.statusCode != 500) return false
        val detail = unwrapErrorDetail(http.body, statusCode = 500).lowercase()
        return detail.isEmpty() ||
            detail == "unknown error." ||
            detail == "unknown error" ||
            detail == "unknown" ||
            detail.contains("unknown error")
    }

    /** The relay reports a request that the desktop does not have as an unknown error, not as unimplemented. */
    internal fun isMethodMissingOnHost(method: String, error: Throwable): Boolean =
        isMethodUnimplementedError(error) ||
            (method in HostCapability.unverifiedOptionalMethods && isRelayUnknownMethodFallbackError(error))

    /**
     * Strips Google Boq JSPB error envelopes (`[5,"not_found: ..."]`), Connect JSON error envelopes,
     * and any redundant leading `HTTP <code>: ` prefixes into a clean single-line detail string.
     */
    public fun unwrapErrorDetail(raw: String, statusCode: Int? = null): String {
        var cleaned = raw.trim()
        if (cleaned.startsWith(")]}'")) {
            cleaned = cleaned.drop(4).trim()
        }
        val redundantPrefix = if (statusCode != null) Regex("""^HTTP\s+$statusCode:\s*""", RegexOption.IGNORE_CASE) else null
        if (redundantPrefix != null) {
            while (redundantPrefix.containsMatchIn(cleaned)) {
                cleaned = cleaned.replaceFirst(redundantPrefix, "").trim()
            }
        }
        val parsed = runCatching { json.parseToJsonElement(cleaned) }.getOrNull()
        when (parsed) {
            is JsonArray -> {
                val collected = mutableListOf<String>()
                collectJsonArrayStrings(parsed, collected)
                val preferred = collected.firstOrNull {
                    it.isNotBlank() && !it.startsWith("type.googleapis.com/", ignoreCase = true)
                } ?: collected.firstOrNull { it.isNotBlank() }
                preferred?.let { return it.trim() }
            }
            is JsonObject -> {
                val code = (parsed["code"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val msg = listOf("message", "error", "detail", "details")
                    .firstNotNullOfOrNull { (parsed[it] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
                if (msg != null) {
                    return if (code.isNotEmpty() && !msg.startsWith(code, ignoreCase = true)) "$code: $msg" else msg
                }
            }
            else -> Unit
        }
        return cleaned
    }

    private fun isAlreadyFormattedUserFacingMessage(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.startsWith("Antigravity Desktop is offline") ||
            trimmed.startsWith("Conversation history could not be found on this host") ||
            trimmed.startsWith("This conversation was not found on this host") ||
            trimmed.startsWith("This Cloud conversation is no longer accessible") ||
            trimmed.startsWith("Antigravity Cloud denied access (403)") ||
            trimmed.startsWith("Request timed out (") ||
            trimmed.startsWith("Request timed out over Cloud Relay")
    }

    private fun isRelayGatewayTimeoutResponse(statusCode: Int, detail: String): Boolean {
        if (statusCode == 504) return true
        val lower = detail.lowercase()
        return lower.contains("proxycommand/") && lower.contains("timed out")
    }

    /**
     * Formats an RPC/transport failure cleanly for UI presentation (never doubling `HTTP 404: HTTP 404:`
     * or leaking raw Boq JSON-array brackets like `[5,"not_found: ..."]` or internal `ProxyCommand/...` jargon).
     */
    public fun formatUserFacingRpcError(error: Throwable): String {
        if (error is AntigravityRpcError.InteractionRejected) {
            return error.detail.trim().takeIf { it.isNotEmpty() } ?: AppNotes.NOT_COMPLETED
        }
        val http = error as? AntigravityRpcError.HttpError
        if (http != null) {
            if (http.isUnconfirmedWrite) {
                return "The connection was lost before an answer arrived. Check whether it worked before trying again."
            }
            if (http.isPhonePathFailure) return "This phone has no working connection. Check your network and try again."
            val detail = unwrapErrorDetail(http.body, statusCode = http.statusCode)
            if (isAlreadyFormattedUserFacingMessage(detail)) {
                return detail
            }
            if (isInstanceNotRegisteredResponse(http.statusCode, http.body)) {
                return "Antigravity Desktop is offline or disconnected. Ensure Antigravity Desktop is open with Remote Control enabled."
            }
            if (isTrajectoryNotFoundResponse(http.statusCode, http.body)) {
                return if (detail.isNotEmpty()) {
                    "Conversation history could not be found on this host ($detail). Try Retry or open it once on Antigravity Desktop."
                } else {
                    "Conversation history could not be found on this host. Try Retry or open it once on Antigravity Desktop."
                }
            }
            if (isRelayGatewayTimeoutResponse(http.statusCode, detail)) {
                return "Request timed out (504). Tap Retry to try again."
            }
            return if (detail.isNotEmpty()) "HTTP ${http.statusCode}: $detail" else "HTTP ${http.statusCode}"
        }
        return error.message?.takeIf { it.isNotBlank() } ?: AppNotes.STEPS_NOT_LOADED
    }

    /**
     * Formats a message-send failure cleanly for UI presentation without conflating send failures
     * with history-loading errors or double-wrapping already formatted errors.
     */
    public fun formatUserFacingSendError(error: Throwable): String {
        val http = error as? AntigravityRpcError.HttpError
        if (http != null) {
            if (http.isNotSent) return "Not sent: this phone has no working connection."
            val detail = unwrapErrorDetail(http.body, statusCode = http.statusCode)
            if (isAlreadyFormattedUserFacingMessage(detail)) {
                return detail
            }
            if (isInstanceNotRegisteredResponse(http.statusCode, http.body)) {
                return "Antigravity Desktop is offline or disconnected. Ensure Antigravity Desktop is open with Remote Control enabled."
            }
            if (isTrajectoryNotFoundResponse(http.statusCode, http.body)) {
                return if (detail.isNotEmpty()) {
                    "This conversation was not found on this host ($detail). Tap Retry or start a new chat."
                } else {
                    "This conversation was not found on this host. Tap Retry or start a new chat."
                }
            }
            if (isRelayGatewayTimeoutResponse(http.statusCode, detail)) {
                return "Request timed out (504). Check whether it arrived before retrying."
            }
            return if (detail.isNotEmpty()) "HTTP ${http.statusCode}: $detail" else "HTTP ${http.statusCode}"
        }
        return error.message?.takeIf { it.isNotBlank() } ?: "Message dispatch failed"
    }

    private fun collectJsonArrayStrings(arr: JsonArray, out: MutableList<String>, depth: Int = 0) {
        if (depth > 4) return
        for (el in arr) {
            when (el) {
                is JsonPrimitive -> {
                    val str = el.takeIf { it.isString }?.contentOrNull?.trim()
                    if (!str.isNullOrEmpty()) {
                        out.add(str)
                    }
                }
                is JsonArray -> collectJsonArrayStrings(el, out, depth + 1)
                is JsonObject -> {
                    for (key in listOf("message", "error", "detail", "details")) {
                        val msg = (el[key] as? JsonPrimitive)?.contentOrNull?.trim()
                        if (!msg.isNullOrEmpty()) out.add(msg)
                    }
                }
            }
        }
    }

    private fun candidateErrorStrings(raw: String): List<String> {
        val candidates = mutableListOf<String>()
        val trimmed = raw.trim().let { if (it.startsWith(")]}'")) it.drop(4).trim() else it }
        val parsed = runCatching { json.parseToJsonElement(trimmed) }.getOrNull()
        when (parsed) {
            is JsonObject -> {
                for (key in listOf("message", "error", "detail", "details")) {
                    val msg = (parsed[key] as? JsonPrimitive)?.contentOrNull
                    if (!msg.isNullOrEmpty()) {
                        candidates.add(msg)
                        if (msg.contains("\\\"")) {
                            candidates.add(msg.replace("\\\"", "\""))
                        }
                    }
                }
            }
            is JsonArray -> {
                val arrStrings = mutableListOf<String>()
                collectJsonArrayStrings(parsed, arrStrings)
                for (msg in arrStrings) {
                    candidates.add(msg)
                    if (msg.contains("\\\"")) {
                        candidates.add(msg.replace("\\\"", "\""))
                    }
                }
            }
            else -> Unit
        }
        candidates.add(raw)
        if (raw.contains("\\\"")) {
            candidates.add(raw.replace("\\\"", "\""))
        }
        return candidates
    }

    /**
     * Extracts an unknown protobuf JSON field name from Connect-RPC / protojson error messages, e.g.:
     * - `unknown field "thinkingEffort"`
     * - `{"code":"invalid_argument","message":"unknown field \"permissionPreset\""}`
     * - `no such field "agentPersona"`
     */
    public fun extractUnknownProtoFieldName(message: String): String? {
        for (candidate in candidateErrorStrings(message)) {
            for (pattern in UNKNOWN_FIELD_PATTERNS) {
                val field = pattern.find(candidate)?.groups?.get(1)?.value
                if (!field.isNullOrEmpty()) return field
            }
        }
        return null
    }

    /**
     * Extracts a rejected protobuf enum value string from Connect-RPC / protojson error messages, e.g.:
     * - `invalid value for enum type exa.cortex_pb.ThinkingEffort: "XHIGH"`
     * - `{"code":"invalid_argument","message":"invalid value for enum type ThinkingEffort: \"XHIGH\""}`
     * - `unknown enum value "PERMISSION_SCOPE_CONVERSATION"`
     */
    public fun extractInvalidEnumValue(message: String): String? {
        for (candidate in candidateErrorStrings(message)) {
            for (pattern in INVALID_ENUM_PATTERNS) {
                val enumVal = pattern.find(candidate)?.groups?.get(1)?.value
                if (!enumVal.isNullOrEmpty()) return enumVal
            }
        }
        return null
    }

    /**
     * Deterministic enum downgrade map when a newer mobile client talks to an older Desktop `language_server`.
     * Kept 1:1 in sync with `HostCapabilityRegistry.swift` and `BRIDGE_ENUM_DOWNGRADES` in `scripts/mac-companion-bridge.py`.
     */
    public fun downgradedEnumReplacement(
        invalidValue: String,
        preferredDefaultModelId: String? = null,
    ): String? = when (invalidValue) {
        "XHIGH" -> "HIGH"
        "xhigh" -> "high"
        "EXTRA" -> "HIGH"
        "extra" -> "high"
        "THINKING_EFFORT_EXTRA", "THINKING_EFFORT_XHIGH" -> "THINKING_EFFORT_HIGH"
        "PERMISSION_SCOPE_GLOBAL", "PERMISSION_SCOPE_WORKSPACE", "PERMISSION_SCOPE_PROJECT" -> "PERMISSION_SCOPE_CONVERSATION"
        "PERMISSION_SCOPE_CONVERSATION", "PERMISSION_SCOPE_ALWAYS" -> "PERMISSION_SCOPE_TURN"
        "PERMISSION_SCOPE_TURN" -> "PERMISSION_SCOPE_ONCE"
        "ARTIFACT_REVIEW_MODE_TURBO" -> "ARTIFACT_REVIEW_MODE_AUTO"
        "CASCADE_COMMANDS_AUTO_EXECUTION_EAGER" -> "CASCADE_COMMANDS_AUTO_EXECUTION_AUTO"
        "PERMISSION_PRESET_DEFAULT" -> "PERMISSION_PRESET_AUTO"
        "MODEL_GOOGLE_GEMINI_4_NEON", "MODEL_GOOGLE_GEMINI_4_CARBON" -> "MODEL_GOOGLE_GEMINI_2_5_PRO"
        "MODEL_GOOGLE_GEMINI_4_ARGON", "MODEL_ORCHESTRATOR_ARGON" -> "MODEL_GOOGLE_GEMINI_2_5_FLASH_THINKING"
        "MODEL_GOOGLE_GEMINI_4_HYDROGEN" -> "MODEL_GOOGLE_GEMINI_2_5_FLASH_LITE"
        "MODEL_GOOGLE_GEMINI_HELIUM", "MODEL_GOOGLE_GEMINI_4_HELIUM" -> "MODEL_GOOGLE_GEMINI_2_5_FLASH"
        "MODEL_GOOGLE_GEMINI_3_8_FLASH" -> "MODEL_GOOGLE_GEMINI_2_5_FLASH"
        "MODEL_ORCHESTRATOR_NEON", "MODEL_ORCHESTRATOR_CARBON" -> "MODEL_GOOGLE_GEMINI_2_5_PRO"
        "MODEL_CLAUDE_5_5_OPUS_THINKING" -> "MODEL_CLAUDE_4_OPUS_THINKING"
        "MODEL_CLAUDE_5_5_SONNET_THINKING" -> "MODEL_CLAUDE_4_5_SONNET_THINKING"
        else -> {
            val upper = invalidValue.trim().uppercase()
            if (!upper.startsWith("MODEL_")) {
                null
            } else if (!preferredDefaultModelId.isNullOrBlank() && preferredDefaultModelId != invalidValue) {
                preferredDefaultModelId.trim()
            } else if (upper.contains("CLAUDE")) {
                "MODEL_CLAUDE_4_5_SONNET_THINKING"
            } else if (upper.contains("FLASH") || upper.contains("LITE") || "MINI" in upper.split('_')) {
                "MODEL_GOOGLE_GEMINI_2_5_FLASH"
            } else {
                "MODEL_GOOGLE_GEMINI_2_5_PRO"
            }
        }
    }

    /**
     * Recursively removes [fieldName] anywhere inside [body].
     * When stripping a rich `SendUserCascadeMessage` item subtype (`codeQuote`, `mention`, `media`),
     * preserves user intent by folding its readable label/URI/snippet into a plain `{"text": ...}` item.
     */
    public fun recursivelyRemoveField(
        fieldName: String,
        body: JsonObject,
    ): Pair<JsonObject, Boolean> {
        val mutable = LinkedHashMap<String, JsonElement>(body.size)
        var didRemove = false

        for ((key, value) in body) {
            if (key == fieldName) {
                didRemove = true
                continue
            }
            if (key == "items" && value is JsonArray) {
                var itemsMutated = false
                val newItems = value.map { entry ->
                    val folded = foldRichItemIfStripping(entry, fieldName)
                    if (folded != null) {
                        itemsMutated = true
                        folded
                    } else {
                        val (cleanedVal, removedInside) = recursivelyRemoveFieldFromElement(fieldName, entry)
                        if (removedInside) itemsMutated = true
                        cleanedVal
                    }
                }
                if (itemsMutated) {
                    mutable[key] = JsonArray(newItems)
                    didRemove = true
                } else {
                    mutable[key] = value
                }
            } else {
                val (cleanedVal, removedInside) = recursivelyRemoveFieldFromElement(fieldName, value)
                if (removedInside) {
                    mutable[key] = cleanedVal
                    didRemove = true
                } else {
                    mutable[key] = value
                }
            }
        }
        return JsonObject(mutable) to didRemove
    }

    private val FOLDABLE_RICH_ITEM_FIELDS: Set<String> = setOf(
        "file",
        "directory",
        "rule",
        "conversation",
        "plugin",
        "slashCommand",
        "terminal",
        "fileLineRange",
        "textBlock",
        "googleDrive",
        "codeQuote",
        "mention",
        "media",
    )

    private fun foldRichItemIfStripping(entry: JsonElement, fieldName: String): JsonElement? {
        if (fieldName !in FOLDABLE_RICH_ITEM_FIELDS) return null
        val entryObj = entry as? JsonObject ?: return null
        val container = (entryObj["item"] as? JsonObject) ?: entryObj
        val strippedObj = container[fieldName] as? JsonObject ?: return null
        val infoObj = strippedObj["info"] as? JsonObject
        val label = (strippedObj["label"] as? JsonPrimitive)?.contentOrNull
            ?: (strippedObj["title"] as? JsonPrimitive)?.contentOrNull
            ?: (strippedObj["displayName"] as? JsonPrimitive)?.contentOrNull
            ?: (strippedObj["ruleName"] as? JsonPrimitive)?.contentOrNull
            ?: (strippedObj["name"] as? JsonPrimitive)?.contentOrNull
            ?: (infoObj?.get("displayName") as? JsonPrimitive)?.contentOrNull
            ?: (infoObj?.get("name") as? JsonPrimitive)?.contentOrNull
            ?: (strippedObj["absoluteUri"] as? JsonPrimitive)?.contentOrNull
            ?: (strippedObj["rulePath"] as? JsonPrimitive)?.contentOrNull
            ?: (strippedObj["id"] as? JsonPrimitive)?.contentOrNull
            ?: (strippedObj["uri"] as? JsonPrimitive)?.contentOrNull
            ?: (strippedObj["targetUri"] as? JsonPrimitive)?.contentOrNull
            ?: (strippedObj["filePath"] as? JsonPrimitive)?.contentOrNull
            ?: (strippedObj["processId"] as? JsonPrimitive)?.contentOrNull
            ?: fieldName
        val snippet = (strippedObj["snippet"] as? JsonPrimitive)?.contentOrNull
            ?: (strippedObj["content"] as? JsonPrimitive)?.contentOrNull
        return if (!snippet.isNullOrEmpty()) {
            buildJsonObject { put("text", "[Context: $label]\n$snippet") }
        } else {
            buildJsonObject { put("text", "[Attached $fieldName: $label]") }
        }
    }

    private fun recursivelyRemoveFieldFromElement(
        fieldName: String,
        value: JsonElement,
    ): Pair<JsonElement, Boolean> = when (value) {
        is JsonObject -> recursivelyRemoveField(fieldName, value)
        is JsonArray -> {
            var didRemove = false
            val mapped = value.map { elem ->
                val (u, r) = recursivelyRemoveFieldFromElement(fieldName, elem)
                if (r) didRemove = true
                u
            }
            JsonArray(mapped) to didRemove
        }
        else -> value to false
    }

    /**
     * Recursively replaces exact string occurrences of [invalidValue] with [replacement].
     */
    public fun recursivelyReplaceEnumValue(
        invalidValue: String,
        replacement: String,
        body: JsonObject,
    ): Pair<JsonObject, Boolean> {
        val mutable = LinkedHashMap<String, JsonElement>(body.size)
        var didReplace = false
        for ((key, value) in body) {
            val (updated, replaced) = recursivelyReplaceEnumInElement(invalidValue, replacement, value)
            if (replaced) didReplace = true
            mutable[key] = updated
        }
        return JsonObject(mutable) to didReplace
    }

    private fun recursivelyReplaceEnumInElement(
        invalidValue: String,
        replacement: String,
        value: JsonElement,
    ): Pair<JsonElement, Boolean> = when (value) {
        is JsonPrimitive -> {
            if (value.isString && value.content == invalidValue) {
                JsonPrimitive(replacement) to true
            } else {
                value to false
            }
        }
        is JsonObject -> recursivelyReplaceEnumValue(invalidValue, replacement, value)
        is JsonArray -> {
            var didReplace = false
            val mapped = value.map { elem ->
                val (u, r) = recursivelyReplaceEnumInElement(invalidValue, replacement, elem)
                if (r) didReplace = true
                u
            }
            JsonArray(mapped) to didReplace
        }
    }

    /**
     * Secondary fallback when an older Desktop host rejects an unrecognized enum string value
     * not listed in [downgradedEnumReplacement]: recursively strips every JSON object key
     * whose string value matches [targetValue] so the older host falls back to its protobuf default.
     */
    public fun recursivelyRemoveKeysWithValue(
        targetValue: String,
        body: JsonObject,
    ): Pair<JsonObject, Set<String>> {
        val copy = LinkedHashMap<String, JsonElement>(body.size)
        val removedKeys = mutableSetOf<String>()
        for ((key, value) in body) {
            when (value) {
                is JsonPrimitive -> {
                    if (value.isString && value.content == targetValue) {
                        removedKeys.add(key)
                    } else {
                        copy[key] = value
                    }
                }
                is JsonObject -> {
                    val (updatedObj, nestedRemoved) = recursivelyRemoveKeysWithValue(targetValue, value)
                    copy[key] = updatedObj
                    removedKeys.addAll(nestedRemoved)
                }
                is JsonArray -> {
                    val mapped = value.map { elem ->
                        if (elem is JsonObject) {
                            val (updatedObj, subRemoved) = recursivelyRemoveKeysWithValue(targetValue, elem)
                            removedKeys.addAll(subRemoved)
                            updatedObj
                        } else {
                            elem
                        }
                    }
                    copy[key] = JsonArray(mapped)
                }
            }
        }
        return JsonObject(copy) to removedKeys
    }

    /**
     * Pre-applies cached field strips and enum downgrades learned for this host + [method]
     * so subsequent RPC calls succeed on the first round-trip.
     */
    public fun applyKnownDowngrades(
        body: JsonObject,
        method: String,
        profile: HostCapabilityProfile,
    ): JsonObject {
        var working = body
        profile.strippedFieldsByMethod[method]?.sorted()?.forEach { field ->
            working = recursivelyRemoveField(field, working).first
        }
        profile.downgradedEnumsByMethod[method]?.entries?.sortedBy { it.key }?.forEach { (invalidVal, replacement) ->
            working = recursivelyReplaceEnumValue(invalidVal, replacement, working).first
        }
        return working
    }

    /**
     * Extracts a reported Desktop / LanguageServer version from HTTP response headers or an upstream JSON body.
     */
    public fun extractVersionFromHeadersOrBody(
        headers: Map<String, String>,
        body: JsonObject? = null,
    ): String? {
        for ((rawKey, rawVal) in headers) {
            if (rawKey.lowercase() in VERSION_HEADER_KEYS) {
                HostCapabilityProfile.normalizedVersionString(rawVal)?.let { return it }
            }
        }
        if (body != null) {
            val directKeys = listOf("serverVersion", "desktopVersion", "appVersion", "languageServerVersion", "version")
            for (key in directKeys) {
                val value = HostCapabilityProfile.normalizedVersionString((body[key] as? JsonPrimitive)?.contentOrNull)
                if (value != null && AntigravitySemVer.parse(value) != null) {
                    return value
                }
            }
            val nestedContainers = listOf("serverInfo", "userStatus", "host", "metadata", "status")
            for (containerKey in nestedContainers) {
                val nested = body[containerKey] as? JsonObject ?: continue
                for (key in directKeys) {
                    val value = HostCapabilityProfile.normalizedVersionString((nested[key] as? JsonPrimitive)?.contentOrNull)
                    if (value != null && AntigravitySemVer.parse(value) != null) {
                        return value
                    }
                }
            }
        }
        return null
    }

    /**
     * Extracts comma-separated method names polyfilled by `scripts/mac-companion-bridge.py`.
     */
    public fun extractBridgeCapabilities(headers: Map<String, String>): Set<String> {
        for ((rawKey, rawVal) in headers) {
            if (rawKey.equals("x-antigravity-bridge-capabilities", ignoreCase = true)) {
                return rawVal.split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .toSet()
            }
        }
        return emptySet()
    }
}
