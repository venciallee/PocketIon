package dev.antigravity.shared.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable(with = AutomationSectionKindSerializer::class)
public enum class AutomationSectionKind(public val displayTitle: String) {
    SCHEDULED("SCHEDULED"),
    ALWAYS_ON("ALWAYS ON"),
    PAUSED("PAUSED"),
}

public object AutomationSectionKindSerializer : ResilientEnumSerializer<AutomationSectionKind>(
    serialName = "dev.antigravity.shared.model.AutomationSectionKind",
    entriesProvider = { AutomationSectionKind.entries },
    fallbackProvider = { AutomationSectionKind.SCHEDULED },
    extraMatcher = { raw ->
        val norm = normalizeResilientEnumToken(raw)
        AutomationSectionKind.entries.firstOrNull { normalizeResilientEnumToken(it.displayTitle) == norm }
    },
)

@Serializable(with = SidecarManageActionSerializer::class)
public enum class SidecarManageAction(public val wireValue: String) {
    UNSPECIFIED("SIDECAR_ACTION_UNSPECIFIED"),
    DISABLE("SIDECAR_ACTION_DISABLE"),
    ENABLE("SIDECAR_ACTION_ENABLE"),
    DELETE("SIDECAR_ACTION_DELETE"),
    RESTART("SIDECAR_ACTION_RESTART"),
    CREATE("SIDECAR_ACTION_CREATE"),
    SET_PROJECT("SIDECAR_ACTION_SET_PROJECT"),
    UPDATE("SIDECAR_ACTION_UPDATE"),
    SET_ALL_PROJECTS("SIDECAR_ACTION_SET_ALL_PROJECTS"),
    UPDATE_ARGS("SIDECAR_ACTION_UPDATE_ARGS"),
    RUN_NOW("SIDECAR_ACTION_RUN_NOW"),
}

public object SidecarManageActionSerializer : ResilientEnumSerializer<SidecarManageAction>(
    serialName = "dev.antigravity.shared.model.SidecarManageAction",
    entriesProvider = { SidecarManageAction.entries },
    fallbackProvider = { SidecarManageAction.UNSPECIFIED },
    extraMatcher = { raw ->
        SidecarManageAction.entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) }
    },
)

/** Where a saved automation moves to: one project of its computer, or all of them. */
public data class AutomationProjectChange(
    public val projectId: String? = null,
    public val allProjects: Boolean = false,
)

@Serializable
public data class SidecarRunEvent(
    public val timestampMs: Long,
    public val error: String? = null,
    public val conversationId: String? = null,
    public val prompt: String? = null,
)

@Serializable(with = AutomationRunStatusSerializer::class)
public enum class AutomationRunStatus(public val displayTitle: String) {
    SUCCEEDED("Succeeded"),
    NEEDS_REVIEW("Needs review"),
    FAILED("Failed"),
    STARTING("Starting"),
    RUNNING("Running"),
}

public object AutomationRunStatusSerializer : ResilientEnumSerializer<AutomationRunStatus>(
    serialName = "dev.antigravity.shared.model.AutomationRunStatus",
    entriesProvider = { AutomationRunStatus.entries },
    fallbackProvider = { AutomationRunStatus.SUCCEEDED },
    extraMatcher = { raw ->
        val norm = normalizeResilientEnumToken(raw)
        AutomationRunStatus.entries.firstOrNull { normalizeResilientEnumToken(it.displayTitle) == norm }
    },
)

@Serializable
public data class AutomationRunRecord(
    public val id: String,
    public val status: AutomationRunStatus,
    public val summary: String,
    public val canRetry: Boolean = status == AutomationRunStatus.FAILED,
    public val cascadeId: String? = null,
    /** When it finished or, while it runs, when it started. `0` when the computer didn't say. */
    public val atEpochMs: Long = 0L,
)

@Serializable
public data class AutomationItem(
    public val id: String,
    public val title: String,
    public val projectSlug: String,
    public val scheduleSummary: String,
    public val section: AutomationSectionKind,
    public val nextRunText: String,
    public val lastRunText: String,
    public val needsReview: Boolean = false,
    public val isRunningNow: Boolean = false,
    public val descriptionText: String = "",
    public val prompt: String = title,
    public val cronExpression: String = "",
    public val projectId: String? = null,
    public val allProjects: Boolean = false,
    public val modelLabel: String? = null,
    public val lastRunCascadeId: String? = null,
    public val lastError: String? = null,
    public val isEnabled: Boolean = section != AutomationSectionKind.PAUSED,
    public val isScheduleBuiltin: Boolean = section != AutomationSectionKind.ALWAYS_ON,
    public val originInstanceUuid: String? = null,
    public val repeatsLabel: String = "Every day · 2:00 AM",
    public val timeLabel: String = "2:00 AM",
    public val timezoneLabel: String = "GMT+8:00",
    public val recentRuns: List<AutomationRunRecord> = emptyList(),
    public val optionId: String? = null,
    public val credentialExpirationTimeEpochMs: Long? = null,
    /** The model as the host stores it (`--model=…`), `null` for the host's default. [modelLabel] is only its short name. */
    public val modelArg: String? = null,
    /** When [lastRunText] happened, `0` when it has no time of its own ("Active", "Scheduled · Ready"). */
    public val lastRunAtEpochMs: Long = 0L,
    /** Only on the answer to a create: what the computer refused right after it. A list never has it. */
    @Transient
    public val setupIssue: AutomationSetupIssue? = null,
) {
    /** The host accepted "Run Now" but has not reported a run yet. */
    public val isAwaitingRunReport: Boolean
        get() = lastRunText == AWAITING_RUN_REPORT_TEXT

    public companion object {
        public const val AWAITING_RUN_REPORT_TEXT: String = "Triggered"
    }
}

/**
 * The automation with this id on this computer: two computers can have one with the same id. An empty computer is the
 * active one, on both sides. Null asks for no computer and gets the first with this id.
 */
public fun List<AutomationItem>.automationOn(
    originInstanceUuid: String?,
    automationId: String,
    activeInstanceUuid: String? = null,
): AutomationItem? {
    if (originInstanceUuid == null) return firstOrNull { it.id == automationId }
    val computer = originInstanceUuid.orActiveComputer(activeInstanceUuid)
    return firstOrNull { it.id == automationId && it.originInstanceUuid.orActiveComputer(activeInstanceUuid) == computer }
}

internal fun String?.orActiveComputer(activeInstanceUuid: String?): String =
    this?.trim()?.ifEmpty { null } ?: activeInstanceUuid?.trim().orEmpty()

/**
 * An automation that exists, but without its project or not turned on, because the computer refused that after creating
 * it. Creating it again would make a second one, so it is kept and the user is told what is missing.
 */
public data class AutomationSetupIssue(
    public val automationId: String,
    public val title: String,
    /** The project the computer did not set, `null` when the project is fine. */
    public val missingProject: String? = null,
    public val isNotEnabled: Boolean = false,
    /**
     * What the computer answered, in English and in Chinese, with `{name}` for the computer. An expired sign-in is
     * reported by the list, which is read right after a create.
     */
    public val detail: String = "",
    public val detailZh: String = detail,
) {
    /** What is still missing according to [items], `null` when nothing is. A list without the automation says nothing. */
    public fun stillOpenIn(items: List<AutomationItem>): AutomationSetupIssue? {
        val item = items.firstOrNull { it.id == automationId } ?: return this
        return copy(
            missingProject = missingProject.takeIf { item.projectId == null && !item.allProjects },
            isNotEnabled = isNotEnabled && !item.isEnabled,
        ).orNullIfSettled()
    }

    /** What is left once the user turns the automation on. If that fails, it is reported as the error of that action. */
    public fun withoutEnabling(): AutomationSetupIssue? = copy(isNotEnabled = false).orNullIfSettled()

    private fun orNullIfSettled(): AutomationSetupIssue? = takeIf { missingProject != null || isNotEnabled }
}

/** Automations that could be read, plus the hosts whose automations could not. */
public data class AutomationListResult(
    public val items: List<AutomationItem>,
    public val unavailableHosts: List<UnavailableAutomationHost> = emptyList(),
) {
    /** Adds back what [previous] had for the hosts that could not be read this time. */
    public fun itemsKeepingUnavailable(previous: List<AutomationItem>): List<AutomationItem> {
        if (unavailableHosts.isEmpty()) return items
        val unavailableUuids = unavailableHosts.map { it.instanceUuid }.toSet()
        val readKeys = items.map { it.originInstanceUuid to it.id }.toSet()
        return items + previous.filter {
            it.originInstanceUuid in unavailableUuids && (it.originInstanceUuid to it.id) !in readKeys
        }
    }

    /** The answer of one computer in place of what [previous] had for it. [origins]: how its automations name it. */
    public fun itemsReplacing(origins: Set<String>, previous: List<AutomationItem>): List<AutomationItem> {
        val readKeys = items.map { it.originInstanceUuid.orEmpty() to it.id }.toSet()
        return previous.filterNot { item ->
            val origin = item.originInstanceUuid.orEmpty()
            origin in origins || (origin to item.id) in readKeys
        } + items
    }
}

public data class UnavailableAutomationHost(
    public val instanceUuid: String,
    public val name: String,
    /** The host is known to be offline, so nothing went wrong; its automations are just not readable now. */
    public val isOffline: Boolean = false,
    /** The host refused the read because the Google sign-in expired. */
    public val needsSignIn: Boolean = false,
)

@Serializable(with = TriggerCredentialExpiryStatusSerializer::class)
public enum class TriggerCredentialExpiryStatus {
    NONE,
    EXPIRING_SOON,
    EXPIRED,
}

public object TriggerCredentialExpiryStatusSerializer : ResilientEnumSerializer<TriggerCredentialExpiryStatus>(
    serialName = "dev.antigravity.shared.model.TriggerCredentialExpiryStatus",
    entriesProvider = { TriggerCredentialExpiryStatus.entries },
    fallbackProvider = { TriggerCredentialExpiryStatus.NONE },
)

/**
 * Upstream `TriggerOption` descriptor returned by `ListTriggerOptions` (`JetskiRemoteAgentProxyService`
 * and `LanguageServerService`). Carries per-option OAuth consent metadata when applicable.
 */
@Serializable
public data class CloudTriggerOption(
    public val id: String,
    public val displayName: String,
    public val description: String = "",
    public val category: Int = 1,
    public val oauthConsentRequired: Boolean = false,
    public val oauthAuthorizeUri: String? = null,
)

/**
 * Snapshot of Cloud Automation (Remote Trigger) OAuth consent & option state returned by `ListTriggerOptions`.
 *
 * Security contract: `oauthAuthorizeUri` is a one-time Google OAuth consent URL (`https://accounts.google.com/...`)
 * used exclusively to open the system browser; PocketIon never intercepts, receives, or persists OAuth tokens
 * and clears `oauthAuthorizeUri` from memory immediately upon launch.
 */
@Serializable
public data class CloudTriggerAuthState(
    public val options: List<CloudTriggerOption> = emptyList(),
    public val oauthConsentRequired: Boolean = false,
    public val oauthAuthorizeUri: String? = null,
) {
    public val isGlobalOAuthConsentRequired: Boolean
        get() = oauthConsentRequired && (options.isNotEmpty() || !oauthAuthorizeUri.isNullOrBlank())

    public fun pendingOptionIds(automations: List<AutomationItem>): List<String> {
        if (isGlobalOAuthConsentRequired || options.isEmpty()) return emptyList()
        val seen = LinkedHashSet<String>()
        val result = ArrayList<String>()
        for (item in automations) {
            if (!item.isEnabled) continue
            val oid = item.optionId?.trim().orEmpty()
            if (oid.isEmpty() || !seen.add(oid)) continue
            if (options.any { it.id == oid && it.oauthConsentRequired }) {
                result.add(oid)
            }
        }
        return result
    }

    public fun pendingOptionNames(automations: List<AutomationItem>): List<String> {
        if (isGlobalOAuthConsentRequired || options.isEmpty()) return emptyList()
        val ids = pendingOptionIds(automations)
        return ids.map { oid ->
            options.firstOrNull { it.id == oid }?.displayName?.takeIf { it.isNotBlank() } ?: oid
        }
    }

    public fun needsOAuthConsent(automations: List<AutomationItem>): Boolean =
        isGlobalOAuthConsentRequired || pendingOptionIds(automations).isNotEmpty()

    public fun needsOAuthConsentForNewCloudTrigger(optionId: String = "cron"): Boolean =
        isGlobalOAuthConsentRequired || options.any { it.id == optionId && it.oauthConsentRequired }

    public fun resolveAuthorizeUri(optionId: String? = null): String? {
        if (isGlobalOAuthConsentRequired) {
            return oauthAuthorizeUri?.trim()?.takeIf { it.isNotEmpty() }
        }
        val target = if (!optionId.isNullOrBlank()) {
            options.firstOrNull { it.id == optionId && it.oauthConsentRequired }
        } else {
            options.firstOrNull { it.oauthConsentRequired }
        }
        return target?.oauthAuthorizeUri?.trim()?.takeIf { it.isNotEmpty() }
    }

    public fun clearingOneTimeAuthorizeUri(optionId: String? = null): CloudTriggerAuthState {
        if (isGlobalOAuthConsentRequired || optionId.isNullOrBlank()) {
            return copy(
                oauthAuthorizeUri = null,
                options = options.map { it.copy(oauthAuthorizeUri = null) },
            )
        }
        return copy(
            oauthAuthorizeUri = null,
            options = options.map { opt ->
                if (opt.id == optionId) opt.copy(oauthAuthorizeUri = null) else opt
            },
        )
    }

    public companion object {
        public const val CREDENTIAL_EXPIRING_SOON_WINDOW_MS: Long = 604_800_000L

        public fun credentialExpiryStatus(
            automations: List<AutomationItem>,
            nowEpochMs: Long,
        ): TriggerCredentialExpiryStatus {
            var expiringSoon = false
            for (item in automations) {
                val expiresAt = item.credentialExpirationTimeEpochMs ?: continue
                if (expiresAt <= 0L) continue
                val remaining = expiresAt - nowEpochMs
                if (remaining <= 0L) return TriggerCredentialExpiryStatus.EXPIRED
                if (remaining <= CREDENTIAL_EXPIRING_SOON_WINDOW_MS) {
                    expiringSoon = true
                }
            }
            return if (expiringSoon) TriggerCredentialExpiryStatus.EXPIRING_SOON else TriggerCredentialExpiryStatus.NONE
        }
    }
}

/**
 * Decoded response from `RenewTriggerCredentials`.
 */
@Serializable
public data class CloudTriggerRenewCredentialsResult(
    public val renewedCount: Int = 0,
    public val triggerCount: Int = 0,
    public val agentCredentialExpireTimeEpochMs: Long? = null,
    public val agentCredentialRefreshRequired: Boolean = false,
)

/**
 * Strict validator for Google OAuth offline consent URLs returned by `ListTriggerOptions`.
 * Mirrors Antigravity Browser's origin check: `https:` + exact `accounts.google.com` host + empty userinfo.
 */
public object CloudTriggerOAuthValidator {
    private const val ALLOWED_HOST: String = "accounts.google.com"

    public fun validateAuthorizeUri(raw: String?): String? {
        val candidate = raw?.trim() ?: return null
        if (candidate.isEmpty()) return null
        for (ch in candidate) {
            if (ch <= ' ' || ch == '\u007F') return null
        }
        if (!candidate.startsWith("https://", ignoreCase = true)) return null
        val afterScheme = candidate.substring(8)
        if (afterScheme.isEmpty()) return null
        val authorityEnd = afterScheme.indexOfAny(charArrayOf('/', '?', '#')).let {
            if (it == -1) afterScheme.length else it
        }
        val authority = afterScheme.substring(0, authorityEnd)
        if (authority.isEmpty()) return null
        // Reject userinfo (`user:pass@host` or `accounts.google.com@evil.com`) and backslashes
        if ('@' in authority || '\\' in authority) return null
        val colonIdx = authority.indexOf(':')
        val host = if (colonIdx == -1) {
            authority
        } else {
            val port = authority.substring(colonIdx + 1)
            if (port != "443") return null
            authority.substring(0, colonIdx)
        }
        if (!host.equals(ALLOWED_HOST, ignoreCase = true)) return null
        return candidate
    }

    public fun redactedForLogs(raw: String?): String {
        val valid = validateAuthorizeUri(raw) ?: return "<invalid-oauth-uri>"
        val queryIdx = valid.indexOfAny(charArrayOf('?', '#'))
        return if (queryIdx == -1) valid else valid.substring(0, queryIdx)
    }
}

/**
 * Category entries in the Add Context popover & `@` mention picker (`UE08`).
 */
@Serializable(with = ContextCandidateCategorySerializer::class)
public enum class ContextCandidateCategory(public val displayTitle: String) {
    FILES("Files"),
    FOLDER("Folder"),
    MENTIONS("Mentions"),
    RULES("Rules"),
    PLUGINS("Plugins"),
    ACTIONS("Actions"),
    DRIVE("Drive"),
    SKILLS("Skills"),
}

public object ContextCandidateCategorySerializer : ResilientEnumSerializer<ContextCandidateCategory>(
    serialName = "dev.antigravity.shared.model.ContextCandidateCategory",
    entriesProvider = { ContextCandidateCategory.entries },
    fallbackProvider = { ContextCandidateCategory.FILES },
    extraMatcher = { raw ->
        val norm = normalizeResilientEnumToken(raw)
        ContextCandidateCategory.entries.firstOrNull { normalizeResilientEnumToken(it.displayTitle) == norm }
    },
)

/**
 * Selectable file, folder, conversation, rule, plugin, action, drive, or skill item in Add Context & `@` mentions (`UE08`).
 */
@Serializable
public data class ContextCandidateItem(
    public val id: String,
    public val category: ContextCandidateCategory,
    public val title: String,
    public val subtitle: String,
    public val chipLabel: String,
    public val isActionTrigger: Boolean = false,
    public val isSelected: Boolean = false,
    public val targetUri: String? = null,
    public val isRecent: Boolean = false,
    public val arrivedLate: Boolean = false,
    /** A conversation's last change, `0` for everything else. */
    public val updatedAtEpochMs: Long = 0L,
) {
    public val attachmentKind: ComposerAttachmentChip.Kind
        get() = when (category) {
            ContextCandidateCategory.FILES -> ComposerAttachmentChip.Kind.FILE_MENTION
            ContextCandidateCategory.FOLDER -> ComposerAttachmentChip.Kind.FOLDER
            ContextCandidateCategory.MENTIONS ->
                if (title.lowercase().contains("terminal")) ComposerAttachmentChip.Kind.TERMINAL_LOG
                else ComposerAttachmentChip.Kind.CONVERSATION_MENTION
            ContextCandidateCategory.RULES -> ComposerAttachmentChip.Kind.RULE_MENTION
            ContextCandidateCategory.PLUGINS -> ComposerAttachmentChip.Kind.PLUGIN_MENTION
            ContextCandidateCategory.ACTIONS -> ComposerAttachmentChip.Kind.WORKFLOW
            ContextCandidateCategory.DRIVE -> ComposerAttachmentChip.Kind.FILE_MENTION
            ContextCandidateCategory.SKILLS -> ComposerAttachmentChip.Kind.SKILL
        }
}
