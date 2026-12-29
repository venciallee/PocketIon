import Foundation
import SwiftUI
import AntigravityData

/// Extends `AntigravityData.ESDDVerifySceneCase` with ESDD state & claim metadata.
public extension ESDDVerifySceneCase {
    var stateId: String {
        rawValue
    }

    var claimId: String {
        switch self {
        case .agentsHome:         return "CLAIM-01"
        case .sidebarDrawer:      return "CLAIM-14"
        case .displayOptions:     return "CLAIM-02"
        case .contextMenuPin:     return "CLAIM-03"
        case .createProject:      return "CLAIM-05"
        case .automations:        return "CLAIM-06"
        case .automationDetail:   return "CLAIM-15"
        case .automationEdit:     return "CLAIM-15"
        case .chatAndComposer:    return "CLAIM-07"
        case .permissionsPreset:  return "CLAIM-16"
        case .addContext:         return "CLAIM-08"
        case .slashMenu:          return "CLAIM-17"
        case .modelAndMode:       return "CLAIM-09"
        case .structuredQuestion: return "CLAIM-10"
        case .planReview:         return "CLAIM-11"
        case .turnDiffReview:     return "CLAIM-12"
        case .liveActivitySpec:   return "CLAIM-13"
        case .rulesAndSkills:     return "CLAIM-18"
        case .settings:           return "CLAIM-19"
        }
    }
}

/// Resolves `pocketion://verify/<case>` (and legacy `pocketagy://` / `antigravity://` verify) deep links
/// and `--ui-verify` CLI arguments into deterministic offline scenes without requiring external network credentials.
public enum DebugSceneFactory {
    #if DEBUG
    /// Leaves files for the app like the share sheet does, for UI tests. They do not open the real sheet: that
    /// means driving Photos, whose screens change with the iOS version.
    /// `ANTIGRAVITY_UITEST_SHARED_FILES` is a JSON object of file names and their bytes in Base64.
    static func leaveSharedFiles(
        environment: [String: String] = ProcessInfo.processInfo.environment,
        bridge: SharedAppGroupBridge = .shared
    ) async {
        guard let json = environment["ANTIGRAVITY_UITEST_SHARED_FILES"],
              let files = try? JSONDecoder().decode([String: Data].self, from: Data(json.utf8)) else { return }
        await bridge.clearShares()
        let copies = files.sorted { $0.key < $1.key }.compactMap { name, bytes in
            try? bridge.fileInbox.add(bytes, name: name)
        }
        await bridge.saveSharePayload(PendingSharePayload(text: "", files: copies))
    }
    #endif

    public static func resolveDeepLink(_ url: URL) -> ESDDVerifySceneCase? {
        guard let scheme = url.scheme?.lowercased(),
              (scheme == "pocketion" || scheme == "pocketagy" || scheme == "antigravity"),
              url.host?.lowercased() == "verify" else {
            return nil
        }
        let slug = url.lastPathComponent
        return resolveIdentifier(slug)
    }

    public static func launchVerifyCase(
        arguments: [String] = ProcessInfo.processInfo.arguments
    ) -> ESDDVerifySceneCase? {
        for (index, arg) in arguments.enumerated() {
            if arg == "--ui-verify", index + 1 < arguments.count {
                if let resolved = resolveIdentifier(arguments[index + 1]) {
                    return resolved
                }
            } else if arg.hasPrefix("--ui-verify=") {
                let value = String(arg.dropFirst("--ui-verify=".count))
                if let resolved = resolveIdentifier(value) {
                    return resolved
                }
            }
        }
        return nil
    }

    public static func resolveIdentifier(_ rawSlug: String) -> ESDDVerifySceneCase? {
        let trimmed = rawSlug.trimmingCharacters(in: .whitespacesAndNewlines)
        if let exact = ESDDVerifySceneCase(rawValue: trimmed) {
            return exact
        }
        if let upper = ESDDVerifySceneCase(rawValue: trimmed.uppercased()) {
            return upper
        }

        switch trimmed.lowercased() {
        case "ue01", "agents-home", "workspace-home", "new-conversation":
            return .agentsHome
        case "ue01b", "sidebar-drawer", "drawer":
            return .sidebarDrawer
        case "ue02", "display-options":
            return .displayOptions
        case "ue03", "context-menu-pin", "context-menu":
            return .contextMenuPin
        case "ue05", "create-project", "new-project":
            return .createProject
        case "ue06", "automations":
            return .automations
        case "ue06b", "automation-detail":
            return .automationDetail
        case "ue06c", "automation-edit":
            return .automationEdit
        case "ue07", "chat-and-composer", "cascade-streaming":
            return .chatAndComposer
        case "ue07b", "permissions-preset", "preset":
            return .permissionsPreset
        case "ue08", "add-context":
            return .addContext
        case "ue08b", "slash-menu", "slash":
            return .slashMenu
        case "ue09", "model-and-mode", "model":
            return .modelAndMode
        case "ue10", "structured-question", "ask-question":
            return .structuredQuestion
        case "ue11", "plan-review", "artifact-plan":
            return .planReview
        case "ue12", "turn-diff-review", "turn-diff":
            return .turnDiffReview
        case "ue13", "live-activity-spec", "live-activity":
            return .liveActivitySpec
        case "ue14", "rules-and-skills", "customizations":
            return .rulesAndSkills
        case "ue15", "settings", "pairing-settings":
            return .settings
        default:
            return nil
        }
    }

    /// Detects `--ui-verify settings` (offline Settings tab capture for Light/Dark visual verification).
    public static func isVerifySettingsLaunch(
        arguments: [String] = ProcessInfo.processInfo.arguments
    ) -> Bool {
        for (index, arg) in arguments.enumerated() {
            if arg == "--ui-verify", index + 1 < arguments.count {
                let val = arguments[index + 1].trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                if val == "settings" || val == "pairing-settings" {
                    return true
                }
            } else if arg.hasPrefix("--ui-verify=") {
                let val = String(arg.dropFirst("--ui-verify=".count)).trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                if val == "settings" || val == "pairing-settings" {
                    return true
                }
            }
        }
        return false
    }

    /// Resolves optional `--ui-appearance dark|light|system` CLI argument or `ANTIGRAVITY_UI_APPEARANCE` env var.
    public static func launchAppearanceOverride(
        arguments: [String] = ProcessInfo.processInfo.arguments,
        environment: [String: String] = ProcessInfo.processInfo.environment
    ) -> AppAppearanceMode? {
        for (index, arg) in arguments.enumerated() {
            if arg == "--ui-appearance", index + 1 < arguments.count {
                if let parsed = parseAppearanceMode(arguments[index + 1]) {
                    return parsed
                }
            } else if arg.hasPrefix("--ui-appearance=") {
                let value = String(arg.dropFirst("--ui-appearance=".count))
                if let parsed = parseAppearanceMode(value) {
                    return parsed
                }
            }
        }
        if let envVal = environment["ANTIGRAVITY_UI_APPEARANCE"],
           let parsed = parseAppearanceMode(envVal) {
            return parsed
        }
        return nil
    }

    /// `--ui-language en|zh-Hans`: the app has its own language setting, so `-AppleLanguages` alone doesn't change a scene.
    public static func launchLanguageOverride(
        arguments: [String] = ProcessInfo.processInfo.arguments
    ) -> AppLanguage? {
        guard let flag = arguments.firstIndex(of: "--ui-language"), flag + 1 < arguments.count else { return nil }
        return AppLanguage.fromTag(arguments[flag + 1])
    }

    /// Resolves optional `?appearance=light|dark|system` query item on `antigravity://verify/<case>` deep links.
    public static func resolveDeepLinkAppearance(_ url: URL) -> AppAppearanceMode? {
        guard let components = URLComponents(url: url, resolvingAgainstBaseURL: false),
              let item = components.queryItems?.first(where: { $0.name.lowercased() == "appearance" }),
              let raw = item.value else {
            return nil
        }
        return parseAppearanceMode(raw)
    }

    public static func parseAppearanceMode(_ raw: String) -> AppAppearanceMode? {
        switch raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
        case "system", "auto":
            return .system
        case "dark":
            return .dark
        case "light":
            return .light
        default:
            return nil
        }
    }

    /// Resolves optional `pocketion://verify/<showcase-case>` deep links for extra non-ESDD
    /// showcase & performance stress scenes (e.g. `rich-media-stress`).
    public static func resolveShowcaseDeepLink(_ url: URL) -> ShowcaseSceneCase? {
        guard let scheme = url.scheme?.lowercased(),
              (scheme == "pocketion" || scheme == "pocketagy" || scheme == "antigravity"),
              url.host?.lowercased() == "verify" else {
            return nil
        }
        return ShowcaseSceneCase.resolve(url.lastPathComponent)
    }

    /// Resolves optional `--ui-showcase <case>` CLI argument for extra non-ESDD feature captures
    /// (Welcome, Connect to Remote Host, Global Search, Conversation Overview, Model Usage, Real Dynamic Island).
    public static func launchShowcaseCase(
        arguments: [String] = ProcessInfo.processInfo.arguments
    ) -> ShowcaseSceneCase? {
        for (index, arg) in arguments.enumerated() {
            if arg == "--ui-showcase", index + 1 < arguments.count {
                if let resolved = ShowcaseSceneCase.resolve(arguments[index + 1]) {
                    return resolved
                }
            } else if arg.hasPrefix("--ui-showcase=") {
                let value = String(arg.dropFirst("--ui-showcase=".count))
                if let resolved = ShowcaseSceneCase.resolve(value) {
                    return resolved
                }
            }
        }
        return nil
    }
}

/// App-local showcase routes for capturing newer or system-integrated screens outside the 19 core ESDD boards.
public enum ShowcaseSceneCase: String, CaseIterable, Sendable {
    case welcome = "UE00_WELCOME"
    case connectHost = "UE00B_CONNECT_HOST"
    case pairQR = "UE00C_PAIR_QR"
    case pairQRForeign = "UE00D_PAIR_QR_FOREIGN"
    case pairQROffline = "UE00E_PAIR_QR_OFFLINE"
    case pairQRBackOnline = "UE00F_PAIR_QR_BACK_ONLINE"
    case pairQRNoCamera = "UE00G_PAIR_QR_NO_CAMERA"
    case linkExpired = "UE00H_LINK_EXPIRED"
    case pairQRNoCameraOffline = "UE00I_PAIR_QR_NO_CAMERA_OFFLINE"
    case signInOpening = "UE00K_SIGN_IN_OPENING"
    case signInSlow = "UE00L_SIGN_IN_SLOW"
    case signInPage = "UE00M_SIGN_IN_PAGE"
    case signInDone = "UE00N_SIGN_IN_DONE"
    case signInContinue = "UE00O_SIGN_IN_CONTINUE"
    case signInError = "UE00P_SIGN_IN_ERROR"
    case welcomeConnecting = "UE00Q_WELCOME_CONNECTING"
    case signInReturning = "UE00R_SIGN_IN_RETURNING"
    case globalSearch = "UE01C_GLOBAL_SEARCH"
    case hostStatus = "UE01D_HOST_STATUS"
    case sidebarPinned = "UE01E_SIDEBAR_PINNED"
    case sidebarOffline = "UE01F_SIDEBAR_OFFLINE"
    case sidebarFolded = "UE01G_SIDEBAR_FOLDED"
    case newAutomation = "UE06_NEW_AUTOMATION"
    case newAutomationOffline = "UE06_NEW_AUTOMATION_OFFLINE"
    case newAutomationNoInternet = "UE06_NEW_AUTOMATION_NO_INTERNET"
    case newConversation = "UE06_NEW_CONVERSATION"
    case newConversationOffline = "UE06_NEW_CONVERSATION_OFFLINE"
    case newConversationOneComputer = "UE06_NEW_CONVERSATION_ONE_COMPUTER"
    case conversationOverview = "UE07C_CONVERSATION_OVERVIEW"
    case artifactsLoading = "UE07C_ARTIFACTS_LOADING"
    case artifactsEmpty = "UE07C_ARTIFACTS_EMPTY"
    case artifactsFailed = "UE07C_ARTIFACTS_FAILED"
    case artifactsOffline = "UE07C_ARTIFACTS_OFFLINE"
    case sheetSearch = "UE20_SHEET_SEARCH"
    case sheetForm = "UE20_SHEET_FORM"
    case sheetFormTyped = "UE20_SHEET_FORM_TYPED"
    case sheetFormPages = "UE20_SHEET_FORM_PAGES"
    case sheetFew = "UE20_SHEET_FEW"
    case sheetFewLoads = "UE20_SHEET_FEW_LOADS"
    case sheetShort = "UE20_SHEET_SHORT"
    case sheetShortPinned = "UE20_SHEET_SHORT_PINNED"
    case pickHome = "UE21_HOME"
    case pickSearchNoMatches = "UE21_SEARCH_EMPTY"
    case pickSearchNothing = "UE21_SEARCH_NOTHING"
    case pickBranch = "UE21_BRANCH"
    case pickBranchLoading = "UE21_BRANCH_LOADING"
    case pickBranchFailed = "UE21_BRANCH_ERROR"
    case pickBranchOffline = "UE21_BRANCH_OFFLINE"
    case pickProject = "UE21_PROJECT"
    case pickModel = "UE21_MODEL"
    case pickModelLocked = "UE21_MODEL_LOCKED"
    case activity = "UE22_ACTIVITY"
    case activityOffline = "UE22_ACTIVITY_OFFLINE"
    case activityFailed = "UE22_ACTIVITY_FAILED"
    case swarmLoading = "UE22_SWARM_LOADING"
    case folderMissing = "UE22_FOLDER_MISSING"
    case location = "UE22_LOCATION"
    case locationOffline = "UE22_LOCATION_OFFLINE"
    case locationLong = "UE22_LOCATION_LONG"
    case addContext = "UE22_CONTEXT"
    case permissions = "UE22_PERMISSIONS"
    case displayOptions = "UE22_DISPLAY_OPTIONS"
    case compat = "UE22_COMPAT"
    case sideQuestion = "UE22_SIDE_QUESTION"
    case agentQuestion = "UE22_AGENT_QUESTION"
    case newQuestion = "UE22_NEW_QUESTION"
    case feedback = "UE22_FEEDBACK"
    case commandOutput = "UE22_COMMAND_OUTPUT"
    case fileChanges = "UE22_FILE_CHANGES"
    case licences = "UE22_LICENCES"
    case appUpdate = "UE22_APP_UPDATE"
    case modelUsage = "UE09B_MODEL_USAGE"
    case liveActivityLive = "UE13B_LIVE_ACTIVITY_LIVE"
    case widgets = "UE13D_WIDGETS"
    case islandNotice = "UE13E_ISLAND_NOTICE"
    case islandNoticeLive = "UE13F_ISLAND_NOTICE_LIVE"
    case richMediaStress = "UE07D_RICH_MEDIA_STRESS"
    case markdownPreviewStress = "UE07I_MARKDOWN_PREVIEW_STRESS"
    case stepsRailRunning = "UE07E_STEPS_RAIL_RUNNING"
    case stepsRailDone = "UE07F_STEPS_RAIL_DONE"
    case stepsRailOpen = "UE07G_STEPS_RAIL_OPEN"
    case stepsRailWaiting = "UE07H_STEPS_RAIL_WAITING"
    /// Which one is said by `--ui-popup`, see `PopupShowcaseScene`.
    case popups = "UE23_POPUPS"
    case tableGroups = "UE07I_TABLE_GROUPS"
    case tableWide = "UE07J_TABLE_WIDE"
    case tableNames = "UE07K_TABLE_NAMES"
    case partsButtons = "UE18_PARTS_BUTTONS"
    case wordStates = "UE16_WORD_STATES"
    case topOfList = "UE07L_TOP_OF_LIST"
    case activitySwarm = "UE07M_ACTIVITY_SWARM"
    case composerChips = "UE07N_COMPOSER_CHIPS"
    case topBar = "UE18_TOP_BAR"
    case artifactPage = "UE18B_ARTIFACT_PAGE"
    case waitingAndEmpty = "UE18_WAITING_AND_EMPTY"

    public static func resolve(_ raw: String) -> ShowcaseSceneCase? {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if let exact = ShowcaseSceneCase(rawValue: trimmed) ?? ShowcaseSceneCase(rawValue: trimmed.uppercased()) {
            return exact
        }
        switch trimmed.lowercased() {
        case "ue00", "welcome":
            return .welcome
        case "ue00b", "connect-host", "connect":
            return .connectHost
        case "ue00c", "pair-qr":
            return .pairQR
        case "ue00d", "pair-qr-foreign":
            return .pairQRForeign
        case "ue00e", "pair-qr-offline":
            return .pairQROffline
        case "ue00f", "pair-qr-back-online":
            return .pairQRBackOnline
        case "ue00g", "pair-qr-no-camera":
            return .pairQRNoCamera
        case "ue00h", "link-expired":
            return .linkExpired
        case "ue00i", "pair-qr-no-camera-offline":
            return .pairQRNoCameraOffline
        case "ue00k", "sign-in-opening":
            return .signInOpening
        case "ue00l", "sign-in-slow":
            return .signInSlow
        case "ue00m", "sign-in-page":
            return .signInPage
        case "ue00n", "sign-in-done":
            return .signInDone
        case "ue00o", "sign-in-continue":
            return .signInContinue
        case "ue00p", "sign-in-error":
            return .signInError
        case "ue00q", "welcome-connecting":
            return .welcomeConnecting
        case "ue00r", "sign-in-returning":
            return .signInReturning
        case "ue01c", "global-search", "search":
            return .globalSearch
        case "ue01d", "host-status":
            return .hostStatus
        case "ue01e", "sidebar-pinned":
            return .sidebarPinned
        case "ue01f", "sidebar-offline":
            return .sidebarOffline
        case "ue01g", "sidebar-folded":
            return .sidebarFolded
        case "ue06-new-automation", "new-automation":
            return .newAutomation
        case "ue06-new-automation-offline", "new-automation-offline":
            return .newAutomationOffline
        case "ue06-new-automation-no-internet", "new-automation-no-internet":
            return .newAutomationNoInternet
        case "ue06-new-conversation", "new-conversation":
            return .newConversation
        case "ue06-new-conversation-offline", "new-conversation-offline":
            return .newConversationOffline
        case "ue06-new-conversation-one-computer", "new-conversation-one-computer":
            return .newConversationOneComputer
        case "ue07c", "conversation-overview", "overview":
            return .conversationOverview
        case "ue07c-loading", "artifacts-loading":
            return .artifactsLoading
        case "ue07c-empty", "artifacts-empty":
            return .artifactsEmpty
        case "ue07c-failed", "artifacts-failed":
            return .artifactsFailed
        case "ue07c-offline", "artifacts-offline":
            return .artifactsOffline
        case "ue20-search", "sheet-search":
            return .sheetSearch
        case "ue20-form", "sheet-form":
            return .sheetForm
        case "ue20-form-typed", "sheet-form-typed":
            return .sheetFormTyped
        case "ue20-form-pages", "sheet-form-pages":
            return .sheetFormPages
        case "ue20-few", "sheet-few":
            return .sheetFew
        case "ue20-few-loads", "sheet-few-loads":
            return .sheetFewLoads
        case "ue20-short", "sheet-short":
            return .sheetShort
        case "ue20-short-pinned", "sheet-short-pinned":
            return .sheetShortPinned
        case "ue21-home":
            return .pickHome
        case "ue21-search-empty":
            return .pickSearchNoMatches
        case "ue21-search-nothing":
            return .pickSearchNothing
        case "ue21-branch":
            return .pickBranch
        case "ue21-branch-loading":
            return .pickBranchLoading
        case "ue21-branch-error":
            return .pickBranchFailed
        case "ue21-branch-offline":
            return .pickBranchOffline
        case "ue21-project":
            return .pickProject
        case "ue21-model":
            return .pickModel
        case "ue21-model-locked":
            return .pickModelLocked
        case "ue22-activity":
            return .activity
        case "ue22-activity-offline":
            return .activityOffline
        case "ue22-location":
            return .location
        case "ue22-location-offline":
            return .locationOffline
        case "ue22-location-long":
            return .locationLong
        case "ue22-context":
            return .addContext
        case "ue22-permissions":
            return .permissions
        case "ue22-display-options":
            return .displayOptions
        case "ue22-compat":
            return .compat
        case "ue09b", "model-usage", "usage":
            return .modelUsage
        case "ue13b", "live-activity-live", "dynamic-island":
            return .liveActivityLive
        case "ue13d", "widgets":
            return .widgets
        case "ue13e", "island-notice":
            return .islandNotice
        case "ue13f", "island-notice-live":
            return .islandNoticeLive
        case "ue07d", "rich-media-stress", "rich-media":
            return .richMediaStress
        case "ue07i", "markdown-preview-stress", "markdown-preview":
            return .markdownPreviewStress
        case "ue07e", "steps-rail-running":
            return .stepsRailRunning
        case "ue07f", "steps-rail-done":
            return .stepsRailDone
        case "ue07g", "steps-rail-open":
            return .stepsRailOpen
        case "ue07h", "steps-rail-waiting":
            return .stepsRailWaiting
        case "ue23", "popups":
            return .popups
        case "ue07i", "table-groups":
            return .tableGroups
        case "ue07j", "table-wide":
            return .tableWide
        case "ue07k", "table-names":
            return .tableNames
        case "parts-buttons":
            return .partsButtons
        case "ue16", "word-states":
            return .wordStates
        case "ue07l", "top-of-list":
            return .topOfList
        case "ue07m", "activity-swarm":
            return .activitySwarm
        case "ue07n", "composer-chips":
            return .composerChips
        case "ue18", "top-bar":
            return .topBar
        case "ue18b", "artifact-page":
            return .artifactPage
        case "waiting-and-empty":
            return .waitingAndEmpty
        default:
            return nil
        }
    }
}

extension ShowcaseSceneCase {
    /// What a scene needs of the store besides its data.
    @MainActor
    func prepare(_ store: AntigravitySessionStore) {
        setUpPickSheets(in: store)
        switch self {
        case .welcomeConnecting:
            store.isConnectingToBackend = true
            // The long way of saying it, which must not be on screen.
            store.connectionStatusText = "Pairing with MacBook Pro via Google Cloud Relay…"
        case .composerChips:
            let planRef = ComposerNameRef(
                kind: .slashCommand,
                label: "/plan",
                address: "plan",
                scopeKind: .slashCommand
            )
            let skillRef = ComposerNameRef(
                kind: .skill,
                label: "api-review",
                address: "api-review",
                scopeKind: .skill
            )
            let bucketRef = ComposerNameRef(
                kind: .file,
                label: "bucket.go",
                address: "file:///Users/dev/code/ledger-svc/internal/ratelimit/bucket.go",
                scopeKind: .file
            )
            let storeRef = ComposerNameRef(
                kind: .file,
                label: "store.go",
                address: "file:///Users/dev/code/ledger-svc/internal/ratelimit/store.go",
                scopeKind: .file
            )
            store.composerAttachments = []
            store.composerDraft = ComposerDraft(parts: [
                .name(planRef),
                .text(" "),
                .name(skillRef),
                .text(" Compare "),
                .name(bucketRef),
                .text(" with "),
                .name(storeRef),
                .text(", then fix the slower one"),
            ])
        case .newAutomation, .newAutomationOffline, .newAutomationNoInternet:
            store.hasPairedBackend = true
            store.openAutomationPromptDraft()
            store.isDeviceNetworkReachable = self != .newAutomationNoInternet
            if self == .newAutomationOffline { takeActiveComputerOffline(store) }
        case .newConversation, .newConversationOffline, .newConversationOneComputer:
            store.hasPairedBackend = true
            _ = store.createConversationInProject("ledger-svc")
            if self != .newConversation { takeActiveComputerOffline(store) }
            if self == .newConversationOneComputer {
                store.hosts = store.hosts.filter { $0.instanceId == store.activeHost.instanceId }
            }
        default:
            break
        }
    }

    @MainActor
    private func takeActiveComputerOffline(_ store: AntigravitySessionStore) {
        store.hosts = store.hosts.map { host in
            var host = host
            host.isOnline = host.instanceId != store.activeHost.instanceId
            return host
        }
    }
}

#if DEBUG
/// `ANTIGRAVITY_UITEST_LAUNCH`: XCTest waits until the app stands still and never sees its launch, so the app says what it
/// has shown. `page` and `background` cut it off in the middle, as another page or leaving the app does.
struct LaunchWitness: ViewModifier {
    let launch: LaunchMotion
    let store: AntigravitySessionStore

    @State private var seen: String?
    private let wanted = ProcessInfo.processInfo.environment["ANTIGRAVITY_UITEST_LAUNCH"]

    func body(content: Content) -> some View {
        content
            .overlay {
                if let seen {
                    Color.clear
                        .frame(width: 1, height: 1)
                        .allowsHitTesting(false)
                        .accessibilityElement()
                        .accessibilityLabel(seen)
                        .accessibilityIdentifier("launch-witness")
                }
            }
            .task {
                if let wanted { seen = await follow(wanted) }
            }
    }

    private func follow(_ wanted: String) async -> String {
        guard await launch.untilGo(), launch.show == .open else { return "nothing" }
        if wanted == "whole" {
            await launch.untilDone()
            return "opened"
        }
        // The first marks land a third of a second after go.
        try? await Task.sleep(for: .milliseconds(200))
        guard launch.flight != nil else { return "too late" }
        if wanted == "page" {
            store.activeRoute = .pairingSettings
            await launch.untilDone()
            try? await Task.sleep(for: .milliseconds(500))
            store.activeRoute = .tabRoot
        } else {
            launch.wentToBackground()
        }
        return "cut"
    }
}
#endif
