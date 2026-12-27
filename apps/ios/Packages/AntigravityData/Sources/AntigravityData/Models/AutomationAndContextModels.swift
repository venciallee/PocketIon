import Foundation

// MARK: - Automations Models (UE06)

/// Section grouping in `AutomationsViewController` (`UE06`).
public enum AutomationSectionKind: String, ResilientStringEnum, CaseIterable, Identifiable {
    case scheduled = "SCHEDULED"
    case alwaysOn = "ALWAYS ON"
    case paused = "PAUSED"

    public var id: String { rawValue }
    public static var unknownFallback: AutomationSectionKind { .scheduled }
}

public typealias AutomationCategory = AutomationSectionKind

/// Native Antigravity 2.0 `exa.language_server_pb.SidecarAction` enum values for `ManageSidecar`.
public enum SidecarManageAction: String, ResilientStringEnum, Equatable {
    case unspecified = "SIDECAR_ACTION_UNSPECIFIED"
    case disable = "SIDECAR_ACTION_DISABLE"
    case enable = "SIDECAR_ACTION_ENABLE"
    case delete = "SIDECAR_ACTION_DELETE"
    case restart = "SIDECAR_ACTION_RESTART"
    case create = "SIDECAR_ACTION_CREATE"
    case setProject = "SIDECAR_ACTION_SET_PROJECT"
    case update = "SIDECAR_ACTION_UPDATE"
    case setAllProjects = "SIDECAR_ACTION_SET_ALL_PROJECTS"
    case updateArgs = "SIDECAR_ACTION_UPDATE_ARGS"
    case runNow = "SIDECAR_ACTION_RUN_NOW"

    public static var unknownFallback: SidecarManageAction { .unspecified }
}

/// Decoded event from `exa.language_server_pb.LanguageServerService/GetSidecarEvents`.
public struct SidecarRunEvent: Codable, Sendable, Equatable {
    public var timestampMs: Int64
    public var error: String?
    public var conversationId: String?
    public var prompt: String?

    public init(
        timestampMs: Int64,
        error: String? = nil,
        conversationId: String? = nil,
        prompt: String? = nil
    ) {
        self.timestampMs = timestampMs
        self.error = error
        self.conversationId = conversationId
        self.prompt = prompt
    }
}

/// Outcome status for an individual Automation run (`UE06B`).
public enum AutomationRunStatus: String, ResilientStringEnum, CaseIterable, Identifiable {
    case succeeded = "Succeeded"
    case needsReview = "Needs review"
    case failed = "Failed"
    case starting = "Starting"
    case running = "Running"

    public var id: String { rawValue }
    public static var unknownFallback: AutomationRunStatus { .succeeded }
}

/// Recent execution row displayed on `AutomationDetailView` (`UE06B`).
public struct AutomationRunRecord: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var status: AutomationRunStatus
    /// When it finished or, while it runs, when it started. `nil` when the computer didn't say.
    public var at: Date?
    public var summaryText: String
    public var durationLabel: String
    public var cascadeId: String?

    public init(
        id: String,
        status: AutomationRunStatus,
        at: Date? = nil,
        summaryText: String,
        durationLabel: String = "",
        cascadeId: String? = nil
    ) {
        self.id = id
        self.status = status
        self.at = at
        self.summaryText = summaryText
        self.durationLabel = durationLabel
        self.cascadeId = cascadeId
    }
}

/// Automations that could be read, plus the hosts whose automations could not.
public struct AutomationListResult: Sendable, Equatable {
    public let items: [AutomationItem]
    public let unavailableHosts: [UnavailableAutomationHost]

    public init(items: [AutomationItem], unavailableHosts: [UnavailableAutomationHost] = []) {
        self.items = items
        self.unavailableHosts = unavailableHosts
    }

    /// Adds back what `previous` had for the hosts that could not be read this time.
    public func itemsKeepingUnavailable(from previous: [AutomationItem]) -> [AutomationItem] {
        guard !unavailableHosts.isEmpty else { return items }
        let unavailableUuids = Set(unavailableHosts.map(\.instanceUuid))
        let readKeys = Set(items.map { [$0.originInstanceUuid ?? "", $0.id] })
        return items + previous.filter { item in
            guard let origin = item.originInstanceUuid, unavailableUuids.contains(origin) else { return false }
            return !readKeys.contains([origin, item.id])
        }
    }
}

public struct UnavailableAutomationHost: Sendable, Equatable {
    public let instanceUuid: String
    public let name: String
    /// The host is known to be offline, so nothing went wrong; its automations are just not readable now.
    public let isOffline: Bool
    /// The host refused the read because the Google sign-in expired.
    public let needsSignIn: Bool

    public init(instanceUuid: String, name: String, isOffline: Bool = false, needsSignIn: Bool = false) {
        self.instanceUuid = instanceUuid
        self.name = name
        self.isOffline = isOffline
        self.needsSignIn = needsSignIn
    }
}

public extension AutomationItem {
    static let awaitingRunReportText = "Triggered"

    /// The host accepted "Run Now" but has not reported a run yet.
    var isAwaitingRunReport: Bool { lastRunText == Self.awaitingRunReportText }
}

/// Scheduled, event-triggered, or paused background agent automation (`UE04`, `UE06`, `UE06B`, `UE06C`).
/// Maps directly to Antigravity 2.0 native Sidecars (`GetSidecars`, `GetSidecarEvents`, `ManageSidecar`).
public struct AutomationItem: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var title: String
    public var projectSlug: String
    public var scheduleSummary: String
    public var section: AutomationSectionKind
    public var nextRunText: String
    public var lastRunText: String
    /// When `lastRunText` happened, `nil` when it has no time of its own ("Active", "Scheduled · Ready").
    public var lastRunAt: Date?
    public var needsReview: Bool
    public var isRunningNow: Bool

    // Native Antigravity 2.0 Sidecar metadata
    public var descriptionText: String
    public var prompt: String
    public var cronExpression: String
    public var projectId: String?
    public var allProjects: Bool
    public var modelLabel: String?
    public var lastRunCascadeId: String?
    public var lastError: String?
    public var isEnabled: Bool
    public var isScheduleBuiltin: Bool
    public var originInstanceUuid: String?
    public var repeatsLabel: String
    public var timeLabel: String
    public var timezoneLabel: String
    public var recentRuns: [AutomationRunRecord]
    public var optionId: String?
    public var credentialExpirationTimeEpochMs: Int64?
    /// The model as the host stores it (`--model=…`), `nil` for the host's default. `modelLabel` is only its short name.
    public var modelArg: String?
    /// Only on the answer to a create: what the computer refused right after it. Never saved, and a list never has it.
    public var setupIssue: AutomationSetupIssue?

    public init(
        id: String,
        title: String,
        projectSlug: String,
        scheduleSummary: String,
        section: AutomationSectionKind,
        nextRunText: String,
        lastRunText: String,
        lastRunAt: Date? = nil,
        needsReview: Bool = false,
        isRunningNow: Bool = false,
        descriptionText: String = "",
        prompt: String = "",
        cronExpression: String = "",
        projectId: String? = nil,
        allProjects: Bool = false,
        modelLabel: String? = nil,
        lastRunCascadeId: String? = nil,
        lastError: String? = nil,
        isEnabled: Bool? = nil,
        isScheduleBuiltin: Bool? = nil,
        originInstanceUuid: String? = nil,
        repeatsLabel: String = "Daily",
        timeLabel: String = "02:00",
        timezoneLabel: String = "America/Los_Angeles (PDT)",
        recentRuns: [AutomationRunRecord] = [],
        optionId: String? = nil,
        credentialExpirationTimeEpochMs: Int64? = nil,
        modelArg: String? = nil,
        setupIssue: AutomationSetupIssue? = nil
    ) {
        self.id = id
        self.title = title
        self.projectSlug = projectSlug
        self.scheduleSummary = scheduleSummary
        self.section = section
        self.nextRunText = nextRunText
        self.lastRunText = lastRunText
        self.lastRunAt = lastRunAt
        self.needsReview = needsReview
        self.isRunningNow = isRunningNow
        self.descriptionText = descriptionText
        self.prompt = prompt.isEmpty ? title : prompt
        self.cronExpression = cronExpression
        self.projectId = projectId
        self.allProjects = allProjects
        self.modelLabel = modelLabel
        self.lastRunCascadeId = lastRunCascadeId
        self.lastError = lastError
        self.isEnabled = isEnabled ?? (section != .paused)
        self.isScheduleBuiltin = isScheduleBuiltin ?? (section != .alwaysOn)
        self.originInstanceUuid = originInstanceUuid
        self.repeatsLabel = repeatsLabel
        self.timeLabel = timeLabel
        self.timezoneLabel = timezoneLabel
        self.recentRuns = recentRuns
        self.optionId = optionId
        self.credentialExpirationTimeEpochMs = credentialExpirationTimeEpochMs
        self.modelArg = modelArg
        self.setupIssue = setupIssue
    }

    private enum CodingKeys: String, CodingKey {
        case id, title, projectSlug, scheduleSummary, section, nextRunText, lastRunText, lastRunAt
        case needsReview, isRunningNow
        case descriptionText, prompt, cronExpression, projectId, allProjects
        case modelLabel, lastRunCascadeId, lastError, isEnabled, isScheduleBuiltin
        case originInstanceUuid, repeatsLabel, timeLabel, timezoneLabel, recentRuns
        case optionId, credentialExpirationTimeEpochMs, modelArg
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decode(String.self, forKey: .id)
        let decodedTitle = try c.decode(String.self, forKey: .title)
        self.title = decodedTitle
        self.projectSlug = try c.decodeIfPresent(String.self, forKey: .projectSlug) ?? "All projects"
        self.scheduleSummary = try c.decodeIfPresent(String.self, forKey: .scheduleSummary) ?? ""
        let decodedSection = try c.decodeIfPresent(AutomationSectionKind.self, forKey: .section) ?? .scheduled
        self.section = decodedSection
        self.nextRunText = try c.decodeIfPresent(String.self, forKey: .nextRunText) ?? ""
        let decodedLastRunText = try c.decodeIfPresent(String.self, forKey: .lastRunText) ?? ""
        self.lastRunAt = try c.decodeIfPresent(Date.self, forKey: .lastRunAt)
        self.lastRunText = lastRunAt == nil ? Self.withoutOldTime(decodedLastRunText) : decodedLastRunText
        self.needsReview = try c.decodeIfPresent(Bool.self, forKey: .needsReview) ?? false
        self.isRunningNow = try c.decodeIfPresent(Bool.self, forKey: .isRunningNow) ?? false
        self.descriptionText = try c.decodeIfPresent(String.self, forKey: .descriptionText) ?? ""
        self.prompt = try c.decodeIfPresent(String.self, forKey: .prompt) ?? decodedTitle
        self.cronExpression = try c.decodeIfPresent(String.self, forKey: .cronExpression) ?? ""
        self.projectId = try c.decodeIfPresent(String.self, forKey: .projectId)
        self.allProjects = try c.decodeIfPresent(Bool.self, forKey: .allProjects) ?? false
        self.modelLabel = try c.decodeIfPresent(String.self, forKey: .modelLabel)
        self.lastRunCascadeId = try c.decodeIfPresent(String.self, forKey: .lastRunCascadeId)
        self.lastError = try c.decodeIfPresent(String.self, forKey: .lastError)
        self.isEnabled = try c.decodeIfPresent(Bool.self, forKey: .isEnabled) ?? (decodedSection != .paused)
        self.isScheduleBuiltin = try c.decodeIfPresent(Bool.self, forKey: .isScheduleBuiltin) ?? (decodedSection != .alwaysOn)
        self.originInstanceUuid = try c.decodeIfPresent(String.self, forKey: .originInstanceUuid)
        self.repeatsLabel = try c.decodeIfPresent(String.self, forKey: .repeatsLabel) ?? "Daily"
        self.timeLabel = try c.decodeIfPresent(String.self, forKey: .timeLabel) ?? "02:00"
        self.timezoneLabel = try c.decodeIfPresent(String.self, forKey: .timezoneLabel) ?? "America/Los_Angeles (PDT)"
        self.recentRuns = try c.decodeIfPresent([AutomationRunRecord].self, forKey: .recentRuns) ?? []
        self.optionId = try c.decodeIfPresent(String.self, forKey: .optionId)
        self.credentialExpirationTimeEpochMs = try c.decodeIfPresent(Int64.self, forKey: .credentialExpirationTimeEpochMs)
        self.modelArg = try c.decodeIfPresent(String.self, forKey: .modelArg)
    }

    /// Older versions wrote the time into the text, `Failed · 22h ago`. Stored like that it never counts on.
    private static func withoutOldTime(_ text: String) -> String {
        text.replacing(#/ · (just now|now|recently|yesterday|\d+[smhdw]( ago)?)?$| just now$/#, with: "")
    }

    public var category: AutomationSectionKind {
        get { section }
        set { section = newValue }
    }

    public var nextRunLabel: String {
        get { nextRunText }
        set { nextRunText = newValue }
    }

    public var lastRunLabel: String {
        get { lastRunText }
        set { lastRunText = newValue }
    }
}

/// An automation that exists, but without its project or not turned on, because the computer refused that after creating
/// it. Creating it again would make a second one, so it is kept and the user is told what is missing.
/// Parity with `AutomationSetupIssue` in `AutomationModels.kt`.
public struct AutomationSetupIssue: Sendable, Equatable {
    public var automationId: String
    public var title: String
    /// The project the computer did not set, `nil` when the project is fine.
    public var missingProject: String?
    public var isNotEnabled: Bool
    /// What the computer answered, in English and in Chinese, with `{name}` for the computer. An expired sign-in is
    /// reported by the list, which is read right after a create.
    public var detail: String
    public var detailZh: String

    public init(
        automationId: String,
        title: String,
        missingProject: String? = nil,
        isNotEnabled: Bool = false,
        detail: String = "",
        detailZh: String = ""
    ) {
        self.automationId = automationId
        self.title = title
        self.missingProject = missingProject
        self.isNotEnabled = isNotEnabled
        self.detail = detail
        self.detailZh = detailZh.isEmpty ? detail : detailZh
    }

    /// What is still missing according to `items`, `nil` when nothing is. A list without the automation says nothing.
    public func stillOpen(in items: [AutomationItem]) -> AutomationSetupIssue? {
        guard let item = items.first(where: { $0.id == automationId }) else { return self }
        var open = self
        if item.projectId != nil || item.allProjects { open.missingProject = nil }
        if item.isEnabled { open.isNotEnabled = false }
        return open.nilIfSettled
    }

    /// What is left once the user turns the automation on. If that fails, it is reported as the error of that action.
    public var withoutEnabling: AutomationSetupIssue? {
        var open = self
        open.isNotEnabled = false
        return open.nilIfSettled
    }

    private var nilIfSettled: AutomationSetupIssue? { missingProject != nil || isNotEnabled ? self : nil }

    /// What is missing and how to get it, then why. `computer` is the name of the one it runs on.
    /// Parity with `automationSetupMessage` on Android.
    public func message(in language: AppLanguage, computer: String?) -> String {
        let project = missingProject.map {
            $0.caseInsensitiveCompare("All projects") == .orderedSame ? language.t("all projects", "所有项目") : $0
        }
        let summary: String
        if project != nil, isNotEnabled {
            summary = language.t(
                "“{title}” was created, but {name} couldn’t link it to {project} or turn it on. Edit it to pick the project again, then tap Resume.",
                "“{title}”已创建，但 {name} 无法把它关联到“{project}”，也无法启用它。请编辑它、重新选择项目，再点“恢复”。"
            )
        } else if project != nil {
            summary = language.t(
                "“{title}” was created, but {name} couldn’t link it to {project}. Edit it to pick the project again.",
                "“{title}”已创建，但 {name} 无法把它关联到“{project}”。请编辑它，重新选择项目。"
            )
        } else {
            summary = language.t(
                "“{title}” was created, but {name} couldn’t turn it on, so it won’t run yet. Tap Resume to retry.",
                "“{title}”已创建，但 {name} 无法启用它，所以它还不会运行。点“恢复”重试。"
            )
        }
        // The computer first: a title may say "{name}" too.
        let said = PocketIonComputerWords.fill(summary, computer, language)
            .replacingOccurrences(of: "{project}", with: project ?? "")
            .replacingOccurrences(of: "{title}", with: title)
        let why = PocketIonComputerWords.fill(language.isChinese ? detailZh : detail, computer, language)
        return why.isEmpty ? said : "\(said)\n\(why)"
    }
}

/// Expiry status for Cloud Automation delegated credentials (`RemoteTrigger.credential_expiration_time`).
public enum TriggerCredentialExpiryStatus: String, ResilientStringEnum, Equatable {
    case none = "NONE"
    case expiringSoon = "EXPIRING_SOON"
    case expired = "EXPIRED"

    public static var unknownFallback: TriggerCredentialExpiryStatus { .none }
}

/// Upstream `TriggerOption` descriptor returned by `ListTriggerOptions`.
public struct CloudTriggerOption: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var displayName: String
    public var description: String
    public var category: Int
    public var oauthConsentRequired: Bool
    public var oauthAuthorizeUri: String?

    public init(
        id: String,
        displayName: String,
        description: String = "",
        category: Int = 1,
        oauthConsentRequired: Bool = false,
        oauthAuthorizeUri: String? = nil
    ) {
        self.id = id
        self.displayName = displayName
        self.description = description
        self.category = category
        self.oauthConsentRequired = oauthConsentRequired
        self.oauthAuthorizeUri = oauthAuthorizeUri
    }
}

/// Snapshot of Cloud Automation (Remote Trigger) offline OAuth consent state from `ListTriggerOptions`.
///
/// Security contract: `oauthAuthorizeUri` is a one-time Google OAuth consent link opened strictly in
/// the system browser (`https://accounts.google.com/...`) and scrubbed from memory immediately on use.
/// PocketIon never intercepts, receives, or persists OAuth tokens from this flow.
public struct CloudTriggerAuthState: Codable, Sendable, Equatable {
    public static let credentialExpiringSoonWindowMs: Int64 = 604_800_000

    public var options: [CloudTriggerOption]
    public var oauthConsentRequired: Bool
    public var oauthAuthorizeUri: String?

    public init(
        options: [CloudTriggerOption] = [],
        oauthConsentRequired: Bool = false,
        oauthAuthorizeUri: String? = nil
    ) {
        self.options = options
        self.oauthConsentRequired = oauthConsentRequired
        self.oauthAuthorizeUri = oauthAuthorizeUri
    }

    public var isGlobalOAuthConsentRequired: Bool {
        oauthConsentRequired && (!options.isEmpty || !(oauthAuthorizeUri ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
    }

    public func pendingOptionIds(for automations: [AutomationItem]) -> [String] {
        guard !isGlobalOAuthConsentRequired, !options.isEmpty else { return [] }
        var seen = Set<String>()
        var result: [String] = []
        for item in automations where item.isEnabled {
            let oid = (item.optionId ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            guard !oid.isEmpty, seen.insert(oid).inserted else { continue }
            if options.contains(where: { $0.id == oid && $0.oauthConsentRequired }) {
                result.append(oid)
            }
        }
        return result
    }

    public func pendingOptionNames(for automations: [AutomationItem]) -> [String] {
        guard !isGlobalOAuthConsentRequired, !options.isEmpty else { return [] }
        return pendingOptionIds(for: automations).map { oid in
            if let match = options.first(where: { $0.id == oid }),
               !match.displayName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return match.displayName
            }
            return oid
        }
    }

    public func needsOAuthConsent(for automations: [AutomationItem]) -> Bool {
        isGlobalOAuthConsentRequired || !pendingOptionIds(for: automations).isEmpty
    }

    public func needsOAuthConsentForNewCloudTrigger(optionId: String = "cron") -> Bool {
        isGlobalOAuthConsentRequired || options.contains(where: { $0.id == optionId && $0.oauthConsentRequired })
    }

    public func resolveAuthorizeUri(optionId: String? = nil) -> String? {
        if isGlobalOAuthConsentRequired {
            let trimmed = (oauthAuthorizeUri ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            return trimmed.isEmpty ? nil : trimmed
        }
        let target: CloudTriggerOption? = {
            if let optionId, !optionId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return options.first(where: { $0.id == optionId && $0.oauthConsentRequired })
            }
            return options.first(where: { $0.oauthConsentRequired })
        }()
        let trimmed = (target?.oauthAuthorizeUri ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }

    public func clearingOneTimeAuthorizeUri(optionId: String? = nil) -> CloudTriggerAuthState {
        if isGlobalOAuthConsentRequired || (optionId ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return CloudTriggerAuthState(
                options: options.map { opt in
                    var copy = opt
                    copy.oauthAuthorizeUri = nil
                    return copy
                },
                oauthConsentRequired: oauthConsentRequired,
                oauthAuthorizeUri: nil
            )
        }
        return CloudTriggerAuthState(
            options: options.map { opt in
                var copy = opt
                if copy.id == optionId {
                    copy.oauthAuthorizeUri = nil
                }
                return copy
            },
            oauthConsentRequired: oauthConsentRequired,
            oauthAuthorizeUri: nil
        )
    }

    public static func credentialExpiryStatus(
        for automations: [AutomationItem],
        now: Date = Date()
    ) -> TriggerCredentialExpiryStatus {
        let nowMs = Int64(now.timeIntervalSince1970 * 1000.0)
        var expiringSoon = false
        for item in automations {
            guard let expiresAt = item.credentialExpirationTimeEpochMs, expiresAt > 0 else { continue }
            let remaining = expiresAt - nowMs
            if remaining <= 0 {
                return .expired
            }
            if remaining <= credentialExpiringSoonWindowMs {
                expiringSoon = true
            }
        }
        return expiringSoon ? .expiringSoon : .none
    }
}

/// Decoded response from `RenewTriggerCredentials`.
public struct CloudTriggerRenewCredentialsResult: Codable, Sendable, Equatable {
    public var renewedCount: Int
    public var triggerCount: Int
    public var agentCredentialExpireTimeEpochMs: Int64?
    public var agentCredentialRefreshRequired: Bool

    public init(
        renewedCount: Int = 0,
        triggerCount: Int = 0,
        agentCredentialExpireTimeEpochMs: Int64? = nil,
        agentCredentialRefreshRequired: Bool = false
    ) {
        self.renewedCount = renewedCount
        self.triggerCount = triggerCount
        self.agentCredentialExpireTimeEpochMs = agentCredentialExpireTimeEpochMs
        self.agentCredentialRefreshRequired = agentCredentialRefreshRequired
    }
}

/// Strict validator for Google OAuth offline consent URLs returned by `ListTriggerOptions`.
/// Mirrors Antigravity Browser's exact check: `https:` + `accounts.google.com` + empty userinfo.
public enum CloudTriggerOAuthValidator: Sendable {
    private static let allowedHost = "accounts.google.com"

    public static func validateAuthorizeURL(_ raw: String?) -> URL? {
        guard let raw else { return nil }
        let candidate = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !candidate.isEmpty else { return nil }
        for scalar in candidate.unicodeScalars {
            if scalar.value <= 0x20 || scalar.value == 0x7F {
                return nil
            }
        }
        guard candidate.lowercased().hasPrefix("https://") else { return nil }
        let afterScheme = candidate.dropFirst(8)
        let authorityEnd = afterScheme.firstIndex(where: { $0 == "/" || $0 == "?" || $0 == "#" }) ?? afterScheme.endIndex
        let authority = String(afterScheme[..<authorityEnd])
        guard !authority.isEmpty, !authority.contains("@"), !authority.contains("\\") else { return nil }
        if let colon = authority.firstIndex(of: ":") {
            let port = String(authority[authority.index(after: colon)...])
            guard port == "443" else { return nil }
            let host = String(authority[..<colon])
            guard host.caseInsensitiveCompare(allowedHost) == .orderedSame else { return nil }
        } else {
            guard authority.caseInsensitiveCompare(allowedHost) == .orderedSame else { return nil }
        }
        guard let comps = URLComponents(string: candidate),
              comps.scheme?.caseInsensitiveCompare("https") == .orderedSame,
              comps.host?.caseInsensitiveCompare(allowedHost) == .orderedSame,
              (comps.user ?? "").isEmpty,
              (comps.password ?? "").isEmpty,
              comps.port == nil || comps.port == 443,
              let url = comps.url else {
            return nil
        }
        return url
    }

    public static func redactedForLogs(_ raw: String?) -> String {
        guard let url = validateAuthorizeURL(raw),
              var comps = URLComponents(url: url, resolvingAgainstBaseURL: false) else {
            return "<invalid-oauth-uri>"
        }
        comps.query = nil
        comps.fragment = nil
        return comps.string ?? "https://accounts.google.com"
    }
}

/// Pure-Swift codec for Antigravity 2.0 scheduled sidecar `args`, 5-field `CRON_TZ` expressions,
/// human-readable next-run calculation, and natural-language quick-create parsing.
public enum AutomationScheduleCodec: Sendable {
    public struct ParsedNaturalSchedule: Sendable, Equatable {
        public let sidecarId: String
        public let displayName: String
        public let cronExpression: String
        public let prompt: String
        public let humanScheduleLabel: String

        public init(
            sidecarId: String,
            displayName: String,
            cronExpression: String,
            prompt: String,
            humanScheduleLabel: String
        ) {
            self.sidecarId = sidecarId
            self.displayName = displayName
            self.cronExpression = cronExpression
            self.prompt = prompt
            self.humanScheduleLabel = humanScheduleLabel
        }
    }

    /// Generates a filesystem-safe kebab-case sidecar directory ID for `~/.gemini/config/sidecars/<id>/`.
    public static func makeSidecarId(from rawTitle: String, suffix: String? = nil) -> String {
        let lower = rawTitle.lowercased()
        var parts: [String] = []
        var current = ""
        for scalar in lower.unicodeScalars {
            if (scalar.value >= 97 && scalar.value <= 122) || (scalar.value >= 48 && scalar.value <= 57) {
                current.unicodeScalars.append(scalar)
            } else if !current.isEmpty {
                parts.append(current)
                current = ""
            }
        }
        if !current.isEmpty {
            parts.append(current)
        }
        let joined = parts.prefix(5).joined(separator: "-")
        let shortSuffix = suffix ?? String(UUID().uuidString.prefix(6)).lowercased()
        if joined.isEmpty {
            return "auto-\(shortSuffix)"
        }
        let clipped = String(joined.prefix(36)).trimmingCharacters(in: CharacterSet(charactersIn: "-"))
        return "\(clipped)-\(shortSuffix)"
    }

    /// Builds official Antigravity 2.0 `builtin: "schedule"` sidecar `args` array:
    /// `["CRON_TZ=<IANA> <min hour dom mon dow>", "agentapi", "new-conversation", ...flags, "--", "<prompt>"]`.
    public static func buildScheduleArgs(
        cron: String,
        prompt: String,
        modelArg: String? = nil
    ) -> [String] {
        var args: [String] = [cron.trimmingCharacters(in: .whitespacesAndNewlines), "agentapi", "new-conversation"]
        if let modelArg = modelArg?.trimmingCharacters(in: .whitespacesAndNewlines), !modelArg.isEmpty {
            args.append("--model=\(modelArg)")
        }
        args.append("--")
        args.append(prompt.trimmingCharacters(in: .whitespacesAndNewlines))
        return args
    }

    /// Extracts `(cron, prompt, modelLabel)` from both modern (`--` separated) and legacy positional
    /// Antigravity `schedule` sidecar `args`.
    public static func parseScheduleArgs(_ args: [String]) -> (cron: String, prompt: String, modelLabel: String?) {
        guard !args.isEmpty else { return ("", "", nil) }
        let cron = args[0].trimmingCharacters(in: .whitespacesAndNewlines)
        var modelLabel: String? = nil
        var prompt = ""

        if let dashIndex = args.firstIndex(of: "--"), dashIndex + 1 < args.count {
            prompt = args[(dashIndex + 1)...].joined(separator: " ").trimmingCharacters(in: .whitespacesAndNewlines)
            for idx in 1..<dashIndex {
                if let m = extractModelLabel(fromArg: args[idx], nextArg: (idx + 1 < dashIndex) ? args[idx + 1] : nil) {
                    modelLabel = m
                }
            }
        } else if args.count >= 4 {
            var i = 1
            if i < args.count && args[i] == "agentapi" { i += 1 }
            if i < args.count && args[i] == "new-conversation" { i += 1 }
            var positional: [String] = []
            while i < args.count {
                let token = args[i]
                if token.hasPrefix("--model=") {
                    modelLabel = formatModelBadge(String(token.dropFirst("--model=".count)))
                    i += 1
                } else if token == "--model", i + 1 < args.count {
                    modelLabel = formatModelBadge(args[i + 1])
                    i += 2
                } else if token.hasPrefix("--title=") {
                    i += 1
                } else if token == "--title", i + 1 < args.count {
                    i += 2
                } else if token.hasPrefix("--") {
                    i += 1
                } else {
                    positional.append(token)
                    i += 1
                }
            }
            prompt = positional.joined(separator: " ").trimmingCharacters(in: .whitespacesAndNewlines)
        }

        return (cron, prompt, modelLabel)
    }

    /// The model a schedule was saved with, exactly as the host wrote it: `--model=X` or `--model X`.
    public static func modelArgument(in args: [String]) -> String? {
        let flags = args.prefix { $0 != "--" }
        guard let index = flags.firstIndex(where: { $0 == "--model" || $0.hasPrefix("--model=") }) else { return nil }
        let value = flags[index] == "--model"
            ? (index + 1 < flags.endIndex ? flags[index + 1] : "")
            : String(flags[index].dropFirst("--model=".count))
        let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }

    private static func extractModelLabel(fromArg arg: String, nextArg: String?) -> String? {
        if arg.hasPrefix("--model=") {
            return formatModelBadge(String(arg.dropFirst("--model=".count)))
        }
        if arg == "--model", let nextArg, !nextArg.isEmpty {
            return formatModelBadge(nextArg)
        }
        return nil
    }

    public static func formatModelBadge(_ raw: String) -> String {
        let lower = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if lower.isEmpty { return "Flash" }
        if lower.contains("flash-lite") || lower.contains("flash_lite") || lower.contains("flash lite") {
            return "Flash Lite"
        }
        if lower.contains("flash") { return "Flash" }
        if lower.contains("opus") { return "Opus" }
        if lower.contains("sonnet") { return "Sonnet" }
        if lower.contains("pro") { return "Pro" }
        return raw.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// Strips optional `CRON_TZ=<IANA>` / `TZ=<IANA>` prefix and returns `(timeZone, fiveFieldCron)`; `zone` when it names none.
    public static func splitCronAndTimeZone(_ raw: String, in zone: TimeZone = .current) -> (timeZone: TimeZone, cron: String) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        let tokens = trimmed.split(whereSeparator: { $0.isWhitespace }).map(String.init)
        guard !tokens.isEmpty else { return (zone, "") }
        var tz = zone
        var startIdx = 0
        if tokens[0].hasPrefix("CRON_TZ=") {
            let tzId = String(tokens[0].dropFirst("CRON_TZ=".count))
            if let parsed = TimeZone(identifier: tzId) {
                tz = parsed
            }
            startIdx = 1
        } else if tokens[0].hasPrefix("TZ=") {
            let tzId = String(tokens[0].dropFirst("TZ=".count))
            if let parsed = TimeZone(identifier: tzId) {
                tz = parsed
            }
            startIdx = 1
        }
        let expr = tokens[startIdx...].joined(separator: " ")
        return (tz, expr)
    }

    /// Extracts an explicit `CRON_TZ=<IANA>` / `TZ=<IANA>` identifier if present, or empty string.
    public static func extractExplicitTimeZoneIdentifier(from raw: String) -> String {
        let first = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            .split(whereSeparator: { $0.isWhitespace })
            .first
            .map(String.init) ?? ""
        if first.hasPrefix("CRON_TZ=") {
            return String(first.dropFirst("CRON_TZ=".count)).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if first.hasPrefix("TZ=") {
            return String(first.dropFirst("TZ=".count)).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        return ""
    }

    /// Extracts a concise 12-hour time label (`"9:00 PM"`, `"2:00 AM"`) from a 5-field cron expression
    /// when both minute and hour are fixed integers, or empty string otherwise.
    public static func extractTimeLabel(from rawCron: String) -> String {
        let (_, expr) = splitCronAndTimeZone(rawCron)
        let fields = expr.split(whereSeparator: { $0.isWhitespace }).map(String.init)
        guard fields.count >= 5,
              let min = Int(fields[0]),
              let hour = Int(fields[1]),
              (0...23).contains(hour),
              (0...59).contains(min) else {
            return ""
        }
        let amPm = hour < 12 ? "AM" : "PM"
        let hour12 = hour == 0 ? 12 : (hour > 12 ? hour - 12 : hour)
        return String(format: "%d:%02d %@", hour12, min, amPm)
    }

    /// How often a 5-field cron expression (with optional `CRON_TZ=`) runs: `"Daily at 02:00"`, `"Weekdays at 09:00"`,
    /// `"Mondays at 09:00"`, `"Hourly"`. Hosts get it in English. What the app shows passes its own language.
    public static func humanReadableSchedule(
        from rawCron: String,
        language: AppLanguage = .english,
        clock: AutomationClock = .list
    ) -> String {
        let (_, expr) = splitCronAndTimeZone(rawCron)
        let fields = expr.split(whereSeparator: { $0.isWhitespace }).map(String.init)
        guard fields.count == 5 else {
            return expr.isEmpty ? language.t("Custom schedule", "自定义时间") : expr
        }
        let minF = fields[0], hourF = fields[1], dowF = fields[4]
        guard fields[2] == "*", fields[3] == "*" else { return expr }

        if hourF == "*", dowF == "*" {
            if minF.hasPrefix("*/") {
                guard let step = Int(minF.dropFirst(2)) else { return expr }
                return language.t("Every \(step)m", "每 \(step) 分钟")
            }
            // `*` is every minute, `1,31` twice an hour: no words for these.
            guard let minute = Int(minF), (0...59).contains(minute) else { return expr }
            if minute == 0 { return language.t("Hourly", "每小时") }
            return language.t(String(format: "Hourly at :%02d", minute), "每小时第 \(minute) 分钟")
        }
        if hourF.hasPrefix("*/"), dowF == "*" {
            guard let step = Int(hourF.dropFirst(2)) else { return expr }
            return language.t("Every \(step)h", "每 \(step) 小时")
        }
        guard let minute = Int(minF), (0...59).contains(minute),
              let hour = Int(hourF), (0...23).contains(hour),
              let days = runDays(dowF, language) else { return expr }
        let time = clock.time(hour: hour, minute: minute, language)
        return language.t("\(days) at \(time)", "\(days) \(time)")
    }

    /// `Daily`, `Weekdays`, `Mondays` for the weekday field of a cron expression, `nil` when it can't be read.
    private static func runDays(_ field: String, _ language: AppLanguage) -> String? {
        if field == "*" { return language.t("Daily", "每天") }
        guard let days = parseCronWeekdayField(field) else { return nil }
        if days == Set(1...5) { return language.t("Weekdays", "工作日") }
        if days == [0, 6] { return language.t("Weekends", "周末") }
        if days.count == 1, let day = days.first { return weekdayPlural(day, language) }
        // The week begins on Monday, as in the form.
        let names = days.sorted { ($0 + 6) % 7 < ($1 + 6) % 7 }.map { weekdayName($0, language) }
        return language.t(names.joined(separator: ", "), "每" + names.joined(separator: "、"))
    }

    /// `Mon`, `周一`. `0` is Sunday.
    public static func weekdayName(_ weekday: Int, _ language: AppLanguage) -> String {
        let names = [
            ("Sun", "周日"), ("Mon", "周一"), ("Tue", "周二"), ("Wed", "周三"), ("Thu", "周四"), ("Fri", "周五"), ("Sat", "周六")
        ]
        let name = names[((weekday % 7) + 7) % 7]
        return language.t(name.0, name.1)
    }

    private static func weekdayPlural(_ weekday: Int, _ language: AppLanguage) -> String {
        let english = ["Sundays", "Mondays", "Tuesdays", "Wednesdays", "Thursdays", "Fridays", "Saturdays"]
        return language.t(english[weekday % 7], "每" + weekdayName(weekday, language))
    }

    /// Computes the next matching firing `Date` for a standard 5-field cron expression, in `zone` when it names none.
    public static func nextFireDate(from rawCron: String, after now: Date = Date(), in zone: TimeZone = .current) -> Date? {
        let (tz, expr) = splitCronAndTimeZone(rawCron, in: zone)
        let fields = expr.split(whereSeparator: { $0.isWhitespace }).map(String.init)
        guard fields.count == 5 else { return nil }

        guard let minutes = parseCronField(fields[0], min: 0, max: 59),
              let hours = parseCronField(fields[1], min: 0, max: 23),
              let doms = parseCronField(fields[2], min: 1, max: 31),
              let months = parseCronField(fields[3], min: 1, max: 12),
              let dows = parseCronWeekdayField(fields[4]) else {
            return nil
        }

        let domWildcard = (fields[2] == "*")
        let dowWildcard = (fields[4] == "*")

        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = tz

        // Advance to next whole minute after `now`
        guard let start = cal.date(byAdding: .minute, value: 1, to: now) else { return nil }
        var comps = cal.dateComponents([.year, .month, .day, .hour, .minute], from: start)
        comps.second = 0
        guard var cursor = cal.date(from: comps) else { return nil }

        // Scan up to 370 days ahead (jumping by day/hour when non-matching for O(1) fast execution)
        let maxIterations = 60 * 24 * 32
        var steps = 0
        while steps < maxIterations {
            steps += 1
            let c = cal.dateComponents([.year, .month, .day, .hour, .minute, .weekday], from: cursor)
            guard let mon = c.month, let day = c.day, let hr = c.hour, let min = c.minute, let wd = c.weekday else {
                return nil
            }
            if !months.contains(mon) {
                guard let nextMonth = cal.date(byAdding: .month, value: 1, to: cursor) else { return nil }
                var reset = cal.dateComponents([.year, .month], from: nextMonth)
                reset.day = 1; reset.hour = 0; reset.minute = 0; reset.second = 0
                guard let advanced = cal.date(from: reset) else { return nil }
                cursor = advanced
                continue
            }
            // Convert Gregorian weekday (1=Sun..7=Sat) to cron (0=Sun..6=Sat)
            let cronDow = (wd - 1) % 7
            let dayMatches: Bool = {
                if domWildcard && dowWildcard { return true }
                if domWildcard { return dows.contains(cronDow) }
                if dowWildcard { return doms.contains(day) }
                return doms.contains(day) || dows.contains(cronDow)
            }()
            if !dayMatches {
                guard let nextDay = cal.date(byAdding: .day, value: 1, to: cursor) else { return nil }
                var reset = cal.dateComponents([.year, .month, .day], from: nextDay)
                reset.hour = 0; reset.minute = 0; reset.second = 0
                guard let advanced = cal.date(from: reset) else { return nil }
                cursor = advanced
                continue
            }
            if !hours.contains(hr) {
                guard let nextHour = cal.date(byAdding: .hour, value: 1, to: cursor) else { return nil }
                var reset = cal.dateComponents([.year, .month, .day, .hour], from: nextHour)
                reset.minute = 0; reset.second = 0
                guard let advanced = cal.date(from: reset) else { return nil }
                cursor = advanced
                continue
            }
            if minutes.contains(min) {
                return cursor
            }
            guard let nextMin = cal.date(byAdding: .minute, value: 1, to: cursor) else { return nil }
            cursor = nextMin
        }
        return nil
    }

    /// The next run in the phone's own time zone: `"Today, 14:00"`, `"Tonight, 22:00"`, `"Tomorrow, 09:00"`,
    /// `"Mon, 09:00"`. What the app shows is made by `AutomationItem.nextRunText(for:after:)`.
    public static func nextFireDescription(from rawCron: String, after now: Date = Date()) -> String {
        AutomationNextRun(cron: rawCron, after: now)?.text(.english, clock: .list)
            ?? humanReadableSchedule(from: rawCron)
    }

    /// Parses natural-language English or Chinese schedule input into a native `CRON_TZ` schedule + title + prompt.
    public static func parseNaturalLanguagePrompt(
        _ rawInput: String,
        timeZoneId: String = TimeZone.current.identifier
    ) -> ParsedNaturalSchedule {
        let trimmed = rawInput.trimmingCharacters(in: .whitespacesAndNewlines)
        let lower = trimmed.lowercased()

        // 1. Detect time of day (hour + minute)
        var hour = 9
        var minute = 0
        var detectedTime = false

        // Match HH:MM (with optional am/pm)
        if let match = firstRegexMatch(in: lower, pattern: #"(?:at\s+)?(\d{1,2}):(\d{2})\s*(am|pm)?"#),
           match.count >= 3,
           var h = Int(match[1]),
           let m = Int(match[2]),
           h <= 23, m <= 59 {
            let ampm = match.count > 3 ? match[3] : ""
            if ampm == "pm" && h < 12 { h += 12 }
            if ampm == "am" && h == 12 { h = 0 }
            hour = h
            minute = m
            detectedTime = true
        } else if let match = firstRegexMatch(in: lower, pattern: #"(?:at\s+)(\d{1,2})\s*(am|pm)?\b"#),
                  match.count >= 2,
                  var h = Int(match[1]),
                  h <= 23 {
            let ampm = match.count > 2 ? match[2] : ""
            if ampm == "pm" && h < 12 { h += 12 }
            if ampm == "am" && h == 12 { h = 0 }
            hour = h
            minute = 0
            detectedTime = true
        } else if let match = firstRegexMatch(in: lower, pattern: #"\b(\d{1,2})\s*(am|pm)\b"#),
                  match.count >= 3,
                  var h = Int(match[1]),
                  h <= 12 {
            if match[2] == "pm" && h < 12 { h += 12 }
            if match[2] == "am" && h == 12 { h = 0 }
            hour = h
            minute = 0
            detectedTime = true
        } else if let match = firstRegexMatch(in: trimmed, pattern: #"(早上|上午|中午|下午|晚上|凌晨)?\s*(\d{1,2})\s*[点时](?:(\d{1,2})\s*分?|半)?"#),
                  match.count >= 3,
                  var h = Int(match[2]),
                  h <= 23 {
            let period = match[1]
            if (period == "下午" || period == "晚上") && h < 12 { h += 12 }
            if period == "凌晨" && h == 12 { h = 0 }
            var m = 0
            if match[0].contains("半") {
                m = 30
            } else if match.count >= 4, let parsedM = Int(match[3]), parsedM <= 59 {
                m = parsedM
            }
            hour = h
            minute = m
            detectedTime = true
        }

        if !detectedTime {
            if lower.contains("nightly") || lower.contains("midnight") || lower.contains("every night") || trimmed.contains("每晚") || trimmed.contains("凌晨") {
                hour = 2
                minute = 0
            } else if lower.contains("evening") || trimmed.contains("傍晚") {
                hour = 18
                minute = 0
            }
        }

        // 2. Detect cadence / weekday
        let cronFiveField: String
        if let minStepMatch = firstRegexMatch(in: lower, pattern: #"every\s+(\d{1,2})\s*(?:min|mins|minute|minutes)"#),
           minStepMatch.count >= 2, let step = Int(minStepMatch[1]), step >= 1, step <= 59 {
            cronFiveField = "*/\(step) * * * *"
        } else if let zhMinMatch = firstRegexMatch(in: trimmed, pattern: #"每\s*(\d{1,2})\s*分钟"#),
                  zhMinMatch.count >= 2, let step = Int(zhMinMatch[1]), step >= 1, step <= 59 {
            cronFiveField = "*/\(step) * * * *"
        } else if lower.contains("hourly") || lower.contains("every hour") || trimmed.contains("每小时") {
            cronFiveField = "\(minute) * * * *"
        } else if let hourStepMatch = firstRegexMatch(in: lower, pattern: #"every\s+(\d{1,2})\s*(?:h|hr|hrs|hour|hours)"#),
                  hourStepMatch.count >= 2, let step = Int(hourStepMatch[1]), step >= 1, step <= 23 {
            cronFiveField = "\(minute) */\(step) * * *"
        } else if lower.contains("weekday") || lower.contains("mon-fri") || trimmed.contains("工作日") {
            cronFiveField = "\(minute) \(hour) * * 1-5"
        } else if lower.contains("weekend") || trimmed.contains("周末") {
            cronFiveField = "\(minute) \(hour) * * 0,6"
        } else if lower.contains("monday") || trimmed.contains("周一") || trimmed.contains("星期一") {
            cronFiveField = "\(minute) \(hour) * * 1"
        } else if lower.contains("tuesday") || trimmed.contains("周二") || trimmed.contains("星期二") {
            cronFiveField = "\(minute) \(hour) * * 2"
        } else if lower.contains("wednesday") || trimmed.contains("周三") || trimmed.contains("星期三") {
            cronFiveField = "\(minute) \(hour) * * 3"
        } else if lower.contains("thursday") || trimmed.contains("周四") || trimmed.contains("星期四") {
            cronFiveField = "\(minute) \(hour) * * 4"
        } else if lower.contains("friday") || trimmed.contains("周五") || trimmed.contains("星期五") {
            cronFiveField = "\(minute) \(hour) * * 5"
        } else if lower.contains("saturday") || trimmed.contains("周六") || trimmed.contains("星期六") {
            cronFiveField = "\(minute) \(hour) * * 6"
        } else if lower.contains("sunday") || trimmed.contains("周日") || trimmed.contains("星期日") || trimmed.contains("星期天") {
            cronFiveField = "\(minute) \(hour) * * 0"
        } else {
            cronFiveField = "\(minute) \(hour) * * *"
        }

        let cronExpr = "CRON_TZ=\(timeZoneId) \(cronFiveField)"
        let title = trimmed.isEmpty ? "Scheduled Automation" : String(trimmed.prefix(64))
        let sidecarId = makeSidecarId(from: title)
        let human = humanReadableSchedule(from: cronExpr)
        return ParsedNaturalSchedule(
            sidecarId: sidecarId,
            displayName: title,
            cronExpression: cronExpr,
            prompt: trimmed.isEmpty ? title : trimmed,
            humanScheduleLabel: human
        )
    }

    private static func firstRegexMatch(in text: String, pattern: String) -> [String]? {
        guard let regex = try? NSRegularExpression(pattern: pattern, options: []) else { return nil }
        let nsRange = NSRange(text.startIndex..<text.endIndex, in: text)
        guard let match = regex.firstMatch(in: text, options: [], range: nsRange) else { return nil }
        var groups: [String] = []
        for idx in 0..<match.numberOfRanges {
            let r = match.range(at: idx)
            if r.location != NSNotFound, let swiftRange = Range(r, in: text) {
                groups.append(String(text[swiftRange]))
            } else {
                groups.append("")
            }
        }
        return groups
    }

    private static func parseCronWeekdayField(_ field: String) -> Set<Int>? {
        let mapped = field
            .uppercased()
            .replacingOccurrences(of: "SUN", with: "0")
            .replacingOccurrences(of: "MON", with: "1")
            .replacingOccurrences(of: "TUE", with: "2")
            .replacingOccurrences(of: "WED", with: "3")
            .replacingOccurrences(of: "THU", with: "4")
            .replacingOccurrences(of: "FRI", with: "5")
            .replacingOccurrences(of: "SAT", with: "6")
        guard let raw = parseCronField(mapped, min: 0, max: 7) else { return nil }
        var normalized = Set<Int>()
        for v in raw {
            normalized.insert(v == 7 ? 0 : v)
        }
        return normalized
    }

    private static func parseCronField(_ field: String, min: Int, max: Int) -> Set<Int>? {
        var out = Set<Int>()
        for part in field.split(separator: ",") {
            let token = String(part)
            let stepParts = token.split(separator: "/", maxSplits: 1).map(String.init)
            guard let rangeSpec = stepParts.first else { return nil }
            let step: Int = {
                if stepParts.count == 2, let s = Int(stepParts[1]), s > 0 { return s }
                return 1
            }()

            if rangeSpec == "*" {
                var v = min
                while v <= max {
                    out.insert(v)
                    v += step
                }
            } else if rangeSpec.contains("-") {
                let bounds = rangeSpec.split(separator: "-", maxSplits: 1).map(String.init)
                guard bounds.count == 2,
                      let lo = Int(bounds[0]),
                      let hi = Int(bounds[1]),
                      lo >= min, hi <= max, lo <= hi else {
                    return nil
                }
                var v = lo
                while v <= hi {
                    out.insert(v)
                    v += step
                }
            } else if let exact = Int(rangeSpec), exact >= min, exact <= max {
                if stepParts.count == 2 {
                    var v = exact
                    while v <= max {
                        out.insert(v)
                        v += step
                    }
                } else {
                    out.insert(exact)
                }
            } else {
                return nil
            }
        }
        return out.isEmpty ? nil : out
    }
}

// MARK: - Add Context Sheet Models (UE08)

/// Category tiles at the top of `AddContextSheetView` & `@` mention picker (`UE08`).
public enum ContextCategory: String, ResilientStringEnum, CaseIterable, Identifiable {
    case files = "Files"
    case folder = "Folder"
    case mentions = "Mentions"
    case rules = "Rules"
    case plugins = "Plugins"
    case actions = "Actions"
    case skills = "Skills"
    case drive = "Drive"

    public var id: String { rawValue }
    public static var unknownFallback: ContextCategory { .files }
}

/// Selectable file, folder, mention, rule, plugin, action, or skill item in `AddContextSheetView` & `@` mentions (`UE08`).
public struct ContextCandidateItem: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var category: ContextCategory
    public var title: String
    public var subtitle: String
    public var chipLabel: String
    public var isActionTrigger: Bool
    public var isSelected: Bool
    public var targetUri: String?
    public var isRecent: Bool
    public var arrivedLate: Bool
    /// A conversation's last change, `nil` for everything else.
    public var updatedAt: Date?

    public init(
        id: String,
        category: ContextCategory,
        title: String,
        subtitle: String,
        chipLabel: String,
        isActionTrigger: Bool = false,
        isSelected: Bool = false,
        targetUri: String? = nil,
        isRecent: Bool = false,
        arrivedLate: Bool = false,
        updatedAt: Date? = nil
    ) {
        self.id = id
        self.category = category
        self.title = title
        self.subtitle = subtitle
        self.chipLabel = chipLabel
        self.isActionTrigger = isActionTrigger
        self.isSelected = isSelected
        self.targetUri = targetUri
        self.isRecent = isRecent
        self.arrivedLate = arrivedLate
        self.updatedAt = updatedAt
    }

    /// The second line: the project and how long ago, `ledger-svc · 2h ago`. The page that shows it says how long ago.
    public func subtitleText(ago: String?) -> String {
        let place = subtitle.trimmingCharacters(in: .whitespacesAndNewlines)
        return [place.isEmpty ? nil : place, ago].compactMap { $0 }.joined(separator: " · ")
    }

    public var attachmentKind: ComposerAttachmentChip.Kind {
        switch category {
        case .files: return .fileMention
        case .folder: return .folder
        case .mentions:
            return title.lowercased().contains("terminal") ? .terminalLog : .conversationMention
        case .rules: return .ruleMention
        case .plugins: return .pluginMention
        case .actions: return .action
        case .skills: return .skill
        case .drive: return .folder
        }
    }
}
