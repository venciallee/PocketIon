package dev.antigravity.shared.model

import kotlinx.serialization.Serializable

/**
 * Feedback category selectable in the `/feedback` composer sheet (`v2-ds-feedback`).
 * Prefixed onto the GitHub issue title (`[Bug]` / `[Idea]`) because GitHub silently drops
 * API `labels` from non-maintainer accounts on public repositories.
 */
@Serializable(with = FeedbackKindSerializer::class)
public enum class FeedbackKind(
    public val rawValue: String,
    public val titlePrefix: String,
) {
    BUG("bug", "[Bug]"),
    IDEA("idea", "[Idea]"),
    ;

    public fun localizedLabel(lang: AppLanguage): String = when (this) {
        BUG -> lang.t("Bug", "问题")
        IDEA -> lang.t("Idea", "建议")
    }
}

public object FeedbackKindSerializer : ResilientEnumSerializer<FeedbackKind>(
    serialName = "dev.antigravity.shared.model.FeedbackKind",
    entriesProvider = { FeedbackKind.entries },
    fallbackProvider = { FeedbackKind.BUG },
    extraMatcher = { raw ->
        val norm = normalizeResilientEnumToken(raw)
        FeedbackKind.entries.firstOrNull { normalizeResilientEnumToken(it.rawValue) == norm }
    },
)

/**
 * Safe, opt-out environment snapshot attached to `/feedback` GitHub issues.
 * Strictly omits conversations, prompts, code, file paths, host names, and screenshots.
 */
@Serializable
public data class FeedbackEnvironmentSnapshot(
    public val deviceModel: String,
    public val osVersion: String,
    public val appVersion: String,
    public val appBuild: String,
    public val desktopVersion: String? = null,
    public val connectionLabel: String = "Offline",
    public val lastErrorCode: String? = null,
    public val lastErrorRelativeTime: String? = null,
) {
    public val hasLastError: Boolean
        get() = !lastErrorCode.isNullOrBlank()

    public val normalizedDesktopVersion: String
        get() {
            val trimmed = desktopVersion?.trim().orEmpty()
            return if (trimmed.isEmpty() || trimmed.equals("unknown", ignoreCase = true)) "unknown" else trimmed
        }

    public val versionsSummaryLine: String
        get() = "$deviceModel · $osVersion · PocketIon $appVersion ($appBuild) · Antigravity $normalizedDesktopVersion · $connectionLabel"

    public val lastErrorSummaryLine: String?
        get() {
            val code = lastErrorCode?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val rel = lastErrorRelativeTime?.trim()?.takeIf { it.isNotEmpty() }
            return if (rel != null) "$code · $rel" else code
        }
}

/**
 * Editable feedback draft presented in the `/feedback` sheet.
 */
@Serializable
public data class FeedbackDraft(
    public val kind: FeedbackKind = FeedbackKind.BUG,
    public val title: String = "",
    public val details: String = "",
    public val includeVersions: Boolean = true,
    public val includeLastError: Boolean = true,
) {
    public val trimmedTitle: String get() = title.trim()
    public val trimmedDetails: String get() = details.trim()
    public val canSubmit: Boolean get() = trimmedTitle.isNotEmpty()
}

/**
 * Result of constructing the browser fallback URL (`github.com/venciallee/PocketIon/issues/new`).
 */
@Serializable
public data class FeedbackBrowserFallbackUrl(
    public val urlString: String,
    public val bodyCopiedSeparately: Boolean,
    public val fullBodyMarkdown: String,
)

/**
 * GitHub Device Flow authorization code payload (`POST https://github.com/login/device/code`).
 */
@Serializable
public data class FeedbackDeviceFlowCode(
    public val deviceCode: String,
    public val userCode: String,
    public val verificationUri: String,
    public val expiresInSeconds: Int,
    public val intervalSeconds: Int,
)

/**
 * Created GitHub issue response (`POST /repos/venciallee/PocketIon/issues`).
 */
@Serializable
public data class FeedbackPostedIssue(
    public val number: Int,
    public val htmlUrl: String,
    public val title: String,
)

/**
 * Completed outcome of the `/feedback` sheet once the user submits (either directly via GitHub API
 * or via the pre-filled browser fallback). Callers clear the composer draft and dismiss the sheet.
 */
public sealed interface FeedbackSubmissionOutcome {
    public data class Posted(public val issue: FeedbackPostedIssue) : FeedbackSubmissionOutcome
    public data class OpenedInBrowser(public val bodyCopiedSeparately: Boolean) : FeedbackSubmissionOutcome
}

/**
 * OAuth token bundle returned by GitHub Device Flow or single-use `refresh_token` rotation.
 */
@Serializable
public data class FeedbackOAuthTokenBundle(
    public val accessToken: String,
    public val refreshToken: String? = null,
)

/**
 * Normalized outcome of `POST https://github.com/login/oauth/access_token` during Device Flow
 * polling or `refresh_token` rotation.
 */
public sealed interface FeedbackTokenExchangeOutcome {
    public data class Authorized(public val bundle: FeedbackOAuthTokenBundle) : FeedbackTokenExchangeOutcome
    public data object AuthorizationPending : FeedbackTokenExchangeOutcome
    public data object SlowDown : FeedbackTokenExchangeOutcome
    public data class Failed(public val error: FeedbackGitHubError) : FeedbackTokenExchangeOutcome
}

/**
 * Honest error taxonomy for `/feedback` GitHub Device Flow & issue posting (`v2-ds-feedback`).
 */
public sealed interface FeedbackGitHubError {
    public data object ClientNotConfigured : FeedbackGitHubError
    public data class OfflineOrServer(public val statusCode: Int? = null) : FeedbackGitHubError
    public data object TimedOut : FeedbackGitHubError
    public data object Unauthorized : FeedbackGitHubError
    public data class ForbiddenOrRateLimited(public val retryAfterSeconds: Int? = null) : FeedbackGitHubError
    public data object IssuesDisabled : FeedbackGitHubError
    public data object DeviceCodeExpired : FeedbackGitHubError
    public data object AccessDenied : FeedbackGitHubError
    public data class Unknown(public val message: String) : FeedbackGitHubError

    public val requiresReconnect: Boolean
        get() = this is Unauthorized

    public val mayHavePosted: Boolean
        get() = this is TimedOut

    public fun localizedHeadline(lang: AppLanguage): String = when (this) {
        is ClientNotConfigured -> lang.t(
            "GitHub app sign-in isn’t configured in this build",
            "当前构建未配置 GitHub App 登录",
        )
        is OfflineOrServer -> lang.t("Couldn’t reach GitHub", "无法连接 GitHub")
        is TimedOut -> lang.t("The request timed out", "请求超时")
        is Unauthorized -> lang.t("GitHub sign-in expired", "GitHub 登录已失效")
        is ForbiddenOrRateLimited -> lang.t("GitHub paused issue creation", "GitHub 暂时限制了提交")
        is IssuesDisabled -> lang.t("Issues are currently off", "Issues 功能当前已关闭")
        is DeviceCodeExpired -> lang.t("Sign-in code expired", "一次性验证码已过期")
        is AccessDenied -> lang.t("GitHub authorization was canceled", "已取消 GitHub 授权")
        is Unknown -> lang.t("Couldn’t post the issue", "未能提交 Issue")
    }

    public fun localizedDetail(lang: AppLanguage): String = when (this) {
        is ClientNotConfigured -> lang.t(
            "Your report is kept. Use “Open in browser instead” to post it directly on GitHub.",
            "你的反馈草稿已保留，点击「改在浏览器中打开」即可直接前往 GitHub 提交。",
        )
        is OfflineOrServer -> {
            val suffix = statusCode?.let { " (HTTP $it)" }.orEmpty()
            lang.t(
                "Nothing was posted$suffix. Your report is kept — try again or open it in your browser.",
                "尚未提交$suffix，你的内容已保留。请稍后重试或在浏览器中打开。",
            )
        }
        is TimedOut -> lang.t(
            "It may have posted. Check GitHub before sending again to avoid a duplicate.",
            "该 Issue 可能已经提交成功。请先前往 GitHub 确认，避免重复提交。",
        )
        is Unauthorized -> lang.t(
            "Nothing was posted. Your report is kept — reconnect GitHub to finish posting.",
            "尚未提交，你的内容已保留。重新连接 GitHub 后即可继续提交。",
        )
        is ForbiddenOrRateLimited -> {
            val sec = retryAfterSeconds
            if (sec != null && sec > 0) {
                lang.t(
                    "Nothing was posted. GitHub asked to wait about ${sec}s, or you can open it in your browser.",
                    "尚未提交。GitHub 提示约 ${sec} 秒后重试，也可以改在浏览器中打开。",
                )
            } else {
                lang.t(
                    "Nothing was posted. Your report is kept — try again shortly or open it in your browser.",
                    "尚未提交，你的内容已保留。请稍后重试或改在浏览器中打开。",
                )
            }
        }
        is IssuesDisabled -> lang.t(
            "Issues are turned off on this repository right now. Copy your report to save it.",
            "当前仓库暂未开启 Issues。你可以复制反馈内容留存。",
        )
        is DeviceCodeExpired -> lang.t(
            "Your report is kept. Request a fresh one-time code to continue.",
            "你的反馈草稿已保留，重新获取一次性验证码即可继续。",
        )
        is AccessDenied -> lang.t(
            "Your report is kept. You can connect again anytime or open it in your browser.",
            "你的反馈草稿已保留，随时可以重新授权或在浏览器中打开。",
        )
        is Unknown -> message.ifBlank {
            lang.t("Nothing was posted. Your report is kept.", "尚未提交，你的内容已保留。")
        }
    }
}

/**
 * Deterministic Markdown and browser-fallback URL builder for `/feedback` (`v2-ds-feedback`).
 */
public object FeedbackMarkdownBuilder {
    public const val NEW_ISSUE_BASE_URL: String = "https://github.com/venciallee/PocketIon/issues/new"
    public const val MAX_BROWSER_URL_LENGTH: Int = 6_000

    public fun issueTitle(draft: FeedbackDraft): String {
        val clean = draft.trimmedTitle
        if (clean.isEmpty()) return draft.kind.titlePrefix
        val lower = clean.lowercase()
        if (lower.startsWith("[bug]") || lower.startsWith("[idea]")) {
            return clean
        }
        return "${draft.kind.titlePrefix} $clean"
    }

    public fun issueBody(
        draft: FeedbackDraft,
        environment: FeedbackEnvironmentSnapshot,
    ): String {
        val sections = mutableListOf<String>()

        if (draft.trimmedDetails.isNotEmpty()) {
            sections.add("### What happened\n\n${draft.trimmedDetails}")
        }

        val envLines = mutableListOf<String>()
        if (draft.includeVersions) {
            envLines.add("- **Device:** ${environment.deviceModel} · ${environment.osVersion}")
            envLines.add("- **PocketIon:** ${environment.appVersion} (${environment.appBuild})")
            envLines.add("- **Antigravity Desktop:** ${environment.normalizedDesktopVersion} · ${environment.connectionLabel}")
        }
        if (draft.includeLastError) {
            environment.lastErrorSummaryLine?.let { errorLine ->
                envLines.add("- **Last error:** `$errorLine`")
            }
        }
        if (envLines.isNotEmpty()) {
            sections.add("### Environment\n\n" + envLines.joinToString("\n"))
        }

        sections.add("<sub>Sent from PocketIon with /feedback</sub>")
        return sections.joinToString("\n\n")
    }

    public fun browserFallbackUrl(
        draft: FeedbackDraft,
        environment: FeedbackEnvironmentSnapshot,
    ): FeedbackBrowserFallbackUrl {
        val title = issueTitle(draft)
        val body = issueBody(draft, environment)
        val fullUrl = "$NEW_ISSUE_BASE_URL?title=${encodeQueryComponent(title)}&body=${encodeQueryComponent(body)}"
        if (fullUrl.length <= MAX_BROWSER_URL_LENGTH) {
            return FeedbackBrowserFallbackUrl(
                urlString = fullUrl,
                bodyCopiedSeparately = false,
                fullBodyMarkdown = body,
            )
        }
        val titleOnlyUrl = "$NEW_ISSUE_BASE_URL?title=${encodeQueryComponent(title)}"
        return FeedbackBrowserFallbackUrl(
            urlString = titleOnlyUrl,
            bodyCopiedSeparately = true,
            fullBodyMarkdown = body,
        )
    }

    public fun mapHttpStatus(statusCode: Int, retryAfterSeconds: Int? = null): FeedbackGitHubError = when (statusCode) {
        401 -> FeedbackGitHubError.Unauthorized
        403, 429 -> FeedbackGitHubError.ForbiddenOrRateLimited(retryAfterSeconds)
        410 -> FeedbackGitHubError.IssuesDisabled
        408, 504 -> FeedbackGitHubError.TimedOut
        else -> FeedbackGitHubError.OfflineOrServer(statusCode)
    }

    /**
     * Parses a GitHub `POST /login/oauth/access_token` response (Device Flow or `refresh_token` rotation).
     * GitHub returns HTTP 200 even for OAuth error payloads (`{"error": "..."}`).
     */
    public fun parseTokenExchange(
        accessToken: String?,
        refreshToken: String?,
        errorCode: String?,
        isRefreshGrant: Boolean = false,
    ): FeedbackTokenExchangeOutcome {
        val cleanAccess = accessToken?.trim().orEmpty()
        if (cleanAccess.isNotEmpty()) {
            val cleanRefresh = refreshToken?.trim()?.takeIf { it.isNotEmpty() }
            return FeedbackTokenExchangeOutcome.Authorized(
                FeedbackOAuthTokenBundle(accessToken = cleanAccess, refreshToken = cleanRefresh),
            )
        }
        return when (val err = errorCode?.trim().orEmpty()) {
            "authorization_pending" -> FeedbackTokenExchangeOutcome.AuthorizationPending
            "slow_down" -> FeedbackTokenExchangeOutcome.SlowDown
            "expired_token" -> FeedbackTokenExchangeOutcome.Failed(
                if (isRefreshGrant) FeedbackGitHubError.Unauthorized else FeedbackGitHubError.DeviceCodeExpired,
            )
            "access_denied" -> FeedbackTokenExchangeOutcome.Failed(FeedbackGitHubError.AccessDenied)
            "bad_refresh_token", "invalid_grant", "incorrect_client_credentials" ->
                FeedbackTokenExchangeOutcome.Failed(FeedbackGitHubError.Unauthorized)
            "" -> FeedbackTokenExchangeOutcome.Failed(
                if (isRefreshGrant) FeedbackGitHubError.Unauthorized else FeedbackGitHubError.Unknown("Authorization failed"),
            )
            else -> FeedbackTokenExchangeOutcome.Failed(
                if (isRefreshGrant) FeedbackGitHubError.Unauthorized else FeedbackGitHubError.Unknown(err),
            )
        }
    }

    private fun encodeQueryComponent(value: String): String {
        val sb = StringBuilder(value.length + 16)
        val bytes = value.encodeToByteArray()
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            val isUnreserved = (c in 'A'.code..'Z'.code) ||
                (c in 'a'.code..'z'.code) ||
                (c in '0'.code..'9'.code) ||
                c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
            if (isUnreserved) {
                sb.append(c.toChar())
            } else {
                sb.append('%')
                sb.append(HEX_DIGITS[c ushr 4])
                sb.append(HEX_DIGITS[c and 0x0F])
            }
        }
        return sb.toString()
    }

    private val HEX_DIGITS = charArrayOf('0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'A', 'B', 'C', 'D', 'E', 'F')
}
