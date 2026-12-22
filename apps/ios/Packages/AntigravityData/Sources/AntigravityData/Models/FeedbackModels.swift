import Foundation

// MARK: - /feedback -> GitHub Issue Models (`v2-ds-feedback`)

/// Feedback category selectable in the `/feedback` composer sheet.
/// Prefixed onto the GitHub issue title (`[Bug]` / `[Idea]`) because GitHub silently drops
/// API `labels` from non-maintainer accounts on public repositories.
public enum FeedbackKind: String, ResilientStringEnum, CaseIterable, Sendable, Equatable, Identifiable {
    case bug
    case idea

    public var id: String { rawValue }
    public static var unknownFallback: FeedbackKind { .bug }

    public var titlePrefix: String {
        switch self {
        case .bug: return "[Bug]"
        case .idea: return "[Idea]"
        }
    }

    public func localizedLabel(for lang: AppLanguage) -> String {
        switch self {
        case .bug: return lang.t("Bug", "问题")
        case .idea: return lang.t("Idea", "建议")
        }
    }
}

/// Safe, opt-out environment snapshot attached to `/feedback` GitHub issues.
/// Never contains conversations, prompts, code, file paths, host names, or screenshots.
public struct FeedbackEnvironmentSnapshot: Codable, Sendable, Equatable {
    public var deviceModel: String
    public var osVersion: String
    public var appVersion: String
    public var appBuild: String
    public var desktopVersion: String?
    public var connectionLabel: String
    public var lastErrorCode: String?
    public var lastErrorRelativeTime: String?

    public init(
        deviceModel: String,
        osVersion: String,
        appVersion: String,
        appBuild: String,
        desktopVersion: String? = nil,
        connectionLabel: String = "Offline",
        lastErrorCode: String? = nil,
        lastErrorRelativeTime: String? = nil
    ) {
        self.deviceModel = deviceModel
        self.osVersion = osVersion
        self.appVersion = appVersion
        self.appBuild = appBuild
        self.desktopVersion = desktopVersion
        self.connectionLabel = connectionLabel
        self.lastErrorCode = lastErrorCode
        self.lastErrorRelativeTime = lastErrorRelativeTime
    }

    public var hasLastError: Bool {
        !(lastErrorCode?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
    }

    public var normalizedDesktopVersion: String {
        let trimmed = desktopVersion?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if trimmed.isEmpty || trimmed.lowercased() == "unknown" {
            return "unknown"
        }
        return trimmed
    }

    public var versionsSummaryLine: String {
        "\(deviceModel) · \(osVersion) · PocketIon \(appVersion) (\(appBuild)) · Antigravity \(normalizedDesktopVersion) · \(connectionLabel)"
    }

    public var lastErrorSummaryLine: String? {
        guard let code = lastErrorCode?.trimmingCharacters(in: .whitespacesAndNewlines),
              !code.isEmpty else {
            return nil
        }
        if let rel = lastErrorRelativeTime?.trimmingCharacters(in: .whitespacesAndNewlines), !rel.isEmpty {
            return "\(code) · \(rel)"
        }
        return code
    }
}

/// Editable feedback draft presented in the `/feedback` sheet.
public struct FeedbackDraft: Sendable, Equatable {
    public var kind: FeedbackKind
    public var title: String
    public var details: String
    public var includeVersions: Bool
    public var includeLastError: Bool

    public init(
        kind: FeedbackKind = .bug,
        title: String = "",
        details: String = "",
        includeVersions: Bool = true,
        includeLastError: Bool = true
    ) {
        self.kind = kind
        self.title = title
        self.details = details
        self.includeVersions = includeVersions
        self.includeLastError = includeLastError
    }

    public var trimmedTitle: String {
        title.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public var trimmedDetails: String {
        details.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public var canSubmit: Bool {
        !trimmedTitle.isEmpty
    }
}

/// Result of constructing the browser fallback URL (`github.com/venciallee/PocketIon/issues/new`).
public struct FeedbackBrowserFallbackURL: Sendable, Equatable {
    public let urlString: String
    public let bodyCopiedSeparately: Bool
    public let fullBodyMarkdown: String

    public init(urlString: String, bodyCopiedSeparately: Bool, fullBodyMarkdown: String) {
        self.urlString = urlString
        self.bodyCopiedSeparately = bodyCopiedSeparately
        self.fullBodyMarkdown = fullBodyMarkdown
    }
}

/// GitHub Device Flow authorization code payload (`POST https://github.com/login/device/code`).
public struct FeedbackDeviceFlowCode: Codable, Sendable, Equatable {
    public let deviceCode: String
    public let userCode: String
    public let verificationUri: String
    public let expiresInSeconds: Int
    public let intervalSeconds: Int

    public init(
        deviceCode: String,
        userCode: String,
        verificationUri: String,
        expiresInSeconds: Int,
        intervalSeconds: Int
    ) {
        self.deviceCode = deviceCode
        self.userCode = userCode
        self.verificationUri = verificationUri
        self.expiresInSeconds = expiresInSeconds
        self.intervalSeconds = intervalSeconds
    }
}

/// Created GitHub issue response (`POST /repos/venciallee/PocketIon/issues`).
public struct FeedbackPostedIssue: Codable, Sendable, Equatable {
    public let number: Int
    public let htmlURL: String
    public let title: String

    public init(number: Int, htmlURL: String, title: String) {
        self.number = number
        self.htmlURL = htmlURL
        self.title = title
    }
}

/// Completed outcome of the `/feedback` sheet once the user submits (either directly via GitHub API
/// or via the pre-filled browser fallback). Callers clear the composer draft and dismiss the sheet.
public enum FeedbackSubmissionOutcome: Sendable, Equatable {
    case posted(FeedbackPostedIssue)
    case openedInBrowser(bodyCopiedSeparately: Bool)
}

/// OAuth token bundle returned by GitHub Device Flow or single-use `refresh_token` rotation.
public struct FeedbackOAuthTokenBundle: Codable, Sendable, Equatable {
    public let accessToken: String
    public let refreshToken: String?

    public init(accessToken: String, refreshToken: String? = nil) {
        self.accessToken = accessToken
        self.refreshToken = refreshToken
    }
}

/// Normalized outcome of `POST https://github.com/login/oauth/access_token` during Device Flow
/// polling or `refresh_token` rotation.
public enum FeedbackTokenExchangeOutcome: Sendable, Equatable {
    case authorized(FeedbackOAuthTokenBundle)
    case authorizationPending
    case slowDown
    case failed(FeedbackGitHubError)
}

/// Honest error taxonomy for `/feedback` GitHub Device Flow & issue posting (`v2-ds-feedback`).
public enum FeedbackGitHubError: Error, Sendable, Equatable {
    case clientNotConfigured
    case offlineOrServer(statusCode: Int?)
    case timedOut
    case unauthorized
    case forbiddenOrRateLimited(retryAfterSeconds: Int?)
    case issuesDisabled
    case deviceCodeExpired
    case accessDenied
    case unknown(String)

    public var requiresReconnect: Bool {
        self == .unauthorized
    }

    public var mayHavePosted: Bool {
        self == .timedOut
    }

    public func localizedHeadline(for lang: AppLanguage) -> String {
        switch self {
        case .clientNotConfigured:
            return lang.t("GitHub app sign-in isn’t configured in this build", "当前构建未配置 GitHub App 登录")
        case .offlineOrServer:
            return lang.t("Couldn’t reach GitHub", "无法连接 GitHub")
        case .timedOut:
            return lang.t("The request timed out", "请求超时")
        case .unauthorized:
            return lang.t("GitHub sign-in expired", "GitHub 登录已失效")
        case .forbiddenOrRateLimited:
            return lang.t("GitHub paused issue creation", "GitHub 暂时限制了提交")
        case .issuesDisabled:
            return lang.t("Issues are currently off", "Issues 功能当前已关闭")
        case .deviceCodeExpired:
            return lang.t("Sign-in code expired", "一次性验证码已过期")
        case .accessDenied:
            return lang.t("GitHub authorization was canceled", "已取消 GitHub 授权")
        case .unknown:
            return lang.t("Couldn’t post the issue", "未能提交 Issue")
        }
    }

    public func localizedDetail(for lang: AppLanguage) -> String {
        switch self {
        case .clientNotConfigured:
            return lang.t(
                "Your report is kept. Use “Open in browser instead” to post it directly on GitHub.",
                "你的反馈草稿已保留，点击「改在浏览器中打开」即可直接前往 GitHub 提交。"
            )
        case .offlineOrServer(let code):
            let suffix = code.map { " (HTTP \($0))" } ?? ""
            return lang.t(
                "Nothing was posted\(suffix). Your report is kept — try again or open it in your browser.",
                "尚未提交\(suffix)，你的内容已保留。请稍后重试或在浏览器中打开。"
            )
        case .timedOut:
            return lang.t(
                "It may have posted. Check GitHub before sending again to avoid a duplicate.",
                "该 Issue 可能已经提交成功。请先前往 GitHub 确认，避免重复提交。"
            )
        case .unauthorized:
            return lang.t(
                "Nothing was posted. Your report is kept — reconnect GitHub to finish posting.",
                "尚未提交，你的内容已保留。重新连接 GitHub 后即可继续提交。"
            )
        case .forbiddenOrRateLimited(let retryAfter):
            if let seconds = retryAfter, seconds > 0 {
                return lang.t(
                    "Nothing was posted. GitHub asked to wait about \(seconds)s, or you can open it in your browser.",
                    "尚未提交。GitHub 提示约 \(seconds) 秒后重试，也可以改在浏览器中打开。"
                )
            }
            return lang.t(
                "Nothing was posted. Your report is kept — try again shortly or open it in your browser.",
                "尚未提交，你的内容已保留。请稍后重试或改在浏览器中打开。"
            )
        case .issuesDisabled:
            return lang.t(
                "Issues are turned off on this repository right now. Copy your report to save it.",
                "当前仓库暂未开启 Issues。你可以复制反馈内容留存。"
            )
        case .deviceCodeExpired:
            return lang.t(
                "Your report is kept. Request a fresh one-time code to continue.",
                "你的反馈草稿已保留，重新获取一次性验证码即可继续。"
            )
        case .accessDenied:
            return lang.t(
                "Your report is kept. You can connect again anytime or open it in your browser.",
                "你的反馈草稿已保留，随时可以重新授权或在浏览器中打开。"
            )
        case .unknown(let msg):
            return msg.isEmpty
                ? lang.t("Nothing was posted. Your report is kept.", "尚未提交，你的内容已保留。")
                : msg
        }
    }
}

/// Deterministic Markdown and browser-fallback builder for `/feedback` (`v2-ds-feedback`).
public enum FeedbackMarkdownBuilder {
    public static let newIssueBaseURL = "https://github.com/venciallee/PocketIon/issues/new"
    public static let maxBrowserURLLength = 6_000

    public static func issueTitle(for draft: FeedbackDraft) -> String {
        let clean = draft.trimmedTitle
        guard !clean.isEmpty else { return draft.kind.titlePrefix }
        let lower = clean.lowercased()
        if lower.hasPrefix("[bug]") || lower.hasPrefix("[idea]") {
            return clean
        }
        return "\(draft.kind.titlePrefix) \(clean)"
    }

    public static func issueBody(
        for draft: FeedbackDraft,
        environment: FeedbackEnvironmentSnapshot
    ) -> String {
        var sections: [String] = []

        if !draft.trimmedDetails.isEmpty {
            sections.append("### What happened\n\n\(draft.trimmedDetails)")
        }

        var envLines: [String] = []
        if draft.includeVersions {
            envLines.append("- **Device:** \(environment.deviceModel) · \(environment.osVersion)")
            envLines.append("- **PocketIon:** \(environment.appVersion) (\(environment.appBuild))")
            envLines.append("- **Antigravity Desktop:** \(environment.normalizedDesktopVersion) · \(environment.connectionLabel)")
        }
        if draft.includeLastError, let errorLine = environment.lastErrorSummaryLine {
            envLines.append("- **Last error:** `\(errorLine)`")
        }

        if !envLines.isEmpty {
            sections.append("### Environment\n\n" + envLines.joined(separator: "\n"))
        }

        sections.append("<sub>Sent from PocketIon with /feedback</sub>")
        return sections.joined(separator: "\n\n")
    }

    public static func browserFallbackURL(
        for draft: FeedbackDraft,
        environment: FeedbackEnvironmentSnapshot
    ) -> FeedbackBrowserFallbackURL {
        let title = issueTitle(for: draft)
        let body = issueBody(for: draft, environment: environment)

        var components = URLComponents(string: newIssueBaseURL)
        components?.queryItems = [
            URLQueryItem(name: "title", value: title),
            URLQueryItem(name: "body", value: body)
        ]
        if let fullURL = components?.url?.absoluteString, fullURL.count <= maxBrowserURLLength {
            return FeedbackBrowserFallbackURL(
                urlString: fullURL,
                bodyCopiedSeparately: false,
                fullBodyMarkdown: body
            )
        }

        var titleOnlyComponents = URLComponents(string: newIssueBaseURL)
        titleOnlyComponents?.queryItems = [
            URLQueryItem(name: "title", value: title)
        ]
        let fallback = titleOnlyComponents?.url?.absoluteString ?? newIssueBaseURL
        return FeedbackBrowserFallbackURL(
            urlString: fallback,
            bodyCopiedSeparately: true,
            fullBodyMarkdown: body
        )
    }

    /// Maps an HTTP status code from `POST /repos/venciallee/PocketIon/issues` to a typed error.
    public static func mapHTTPStatus(_ statusCode: Int, retryAfterSeconds: Int? = nil) -> FeedbackGitHubError {
        switch statusCode {
        case 401:
            return .unauthorized
        case 403, 429:
            return .forbiddenOrRateLimited(retryAfterSeconds: retryAfterSeconds)
        case 410:
            return .issuesDisabled
        case 408, 504:
            return .timedOut
        default:
            return .offlineOrServer(statusCode: statusCode)
        }
    }

    /// Parses a GitHub `POST /login/oauth/access_token` response (Device Flow or `refresh_token` rotation).
    /// GitHub returns HTTP 200 even for OAuth error payloads (`{"error": "..."}`).
    public static func parseTokenExchange(
        accessToken: String?,
        refreshToken: String?,
        errorCode: String?,
        isRefreshGrant: Bool = false
    ) -> FeedbackTokenExchangeOutcome {
        let cleanAccess = accessToken?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !cleanAccess.isEmpty {
            let trimmedRefresh = refreshToken?.trimmingCharacters(in: .whitespacesAndNewlines)
            let cleanRefresh = (trimmedRefresh?.isEmpty == false) ? trimmedRefresh : nil
            return .authorized(FeedbackOAuthTokenBundle(accessToken: cleanAccess, refreshToken: cleanRefresh))
        }
        let err = errorCode?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        switch err {
        case "authorization_pending":
            return .authorizationPending
        case "slow_down":
            return .slowDown
        case "expired_token":
            return .failed(isRefreshGrant ? .unauthorized : .deviceCodeExpired)
        case "access_denied":
            return .failed(.accessDenied)
        case "bad_refresh_token", "invalid_grant", "incorrect_client_credentials":
            return .failed(.unauthorized)
        case "":
            return .failed(isRefreshGrant ? .unauthorized : .unknown("Authorization failed"))
        default:
            return .failed(isRefreshGrant ? .unauthorized : .unknown(err))
        }
    }
}
