import Foundation
import AntigravityData
#if canImport(UserNotifications)
import UserNotifications
#endif

/// Manages iOS & mirrored Apple Watch notifications for waiting approvals (`W08`), run completions, and errors
/// while respecting `AppAppearancePreferences` and routing Watch/iOS quick actions (`Allow`, `Deny`, `Reply by voice`)
/// directly back into `AntigravitySessionStore`.
@MainActor
public final class NotificationCoordinator: NSObject {
    public static let shared = NotificationCoordinator()

    private var deliveredEventIds: Set<String> = []
    private weak var attachedStore: AntigravitySessionStore?
    /// The language the buttons of a request were given to the system in.
    private var registeredLanguage: AppLanguage?
    private var hasAttemptedContextualAuthorization: Bool = false

    private override init() {
        super.init()
    }

    /// While the app is being made. The tap that starts it is only told to a delegate that is there by then, and the page
    /// it opens has to be on top before the launch goes into Home.
    public func attachEarly(store: AntigravitySessionStore) {
        attachedStore = store
        #if canImport(UserNotifications) && os(iOS)
        UNUserNotificationCenter.current().delegate = self
        #endif
    }

    public func attach(store: AntigravitySessionStore) {
        attachEarly(store: store)
        store.onLocalNotificationEvent = { [weak self, weak store] event in
            guard let self else { return }
            self.deliverIfNeeded(event: event, store: store)
            if let store {
                WatchConnectivityBridge.shared.sync(with: store, immediate: true)
            }
        }
        store.onUserTaskDispatched = { [weak self, weak store] in
            guard let self, let store else { return }
            self.requestAuthorizationIfNeeded(preferences: store.appearancePreferences, force: false)
        }
        registerApprovalCategoryIfNeeded()
    }

    private var language: AppLanguage {
        let isChinese = SharedAppGroupLanguageStore.resolveIsChinese(
            explicitLanguageTag: attachedStore?.appearancePreferences.language.rawValue
        )
        return isChinese ? .zhHans : .english
    }

    /// Before every request that is shown: the system keeps the words of the buttons, and the language can change.
    public func registerApprovalCategoryIfNeeded() {
        let lang = language
        guard registeredLanguage != lang else { return }
        registeredLanguage = lang
        #if canImport(UserNotifications) && os(iOS)
        let allowAction = UNNotificationAction(
            identifier: WatchConnectivityCodec.allowActionIdentifier,
            title: PocketIonWords.allow(lang),
            options: [.authenticationRequired]
        )
        let denyAction = UNNotificationAction(
            identifier: WatchConnectivityCodec.denyActionIdentifier,
            title: PocketIonWords.deny(lang),
            options: [.destructive]
        )
        let replyVoiceAction = UNTextInputNotificationAction(
            identifier: WatchConnectivityCodec.replyVoiceActionIdentifier,
            title: lang.t("Reply by voice", "语音回复"),
            options: [],
            textInputButtonTitle: PocketIonWords.send(lang),
            textInputPlaceholder: lang.t("Say what to do…", "说说要做什么…")
        )
        let approvalCategory = UNNotificationCategory(
            identifier: WatchConnectivityCodec.approvalNotificationCategory,
            actions: [allowAction, denyAction, replyVoiceAction],
            intentIdentifiers: [],
            options: [.customDismissAction]
        )
        UNUserNotificationCenter.current().setNotificationCategories([approvalCategory])
        #endif
    }

    public func requestAuthorizationIfNeeded(
        preferences: AppAppearancePreferences,
        force: Bool = true
    ) {
        guard preferences.notificationsEnabled else { return }
        let env = ProcessInfo.processInfo.environment
        if env["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] == "1"
            || env["XCTestConfigurationFilePath"] != nil {
            return
        }
        if !force {
            guard !hasAttemptedContextualAuthorization else { return }
            hasAttemptedContextualAuthorization = true
        }
        registerApprovalCategoryIfNeeded()
        #if canImport(UserNotifications) && os(iOS)
        let center = UNUserNotificationCenter.current()
        center.getNotificationSettings { settings in
            guard settings.authorizationStatus == .notDetermined else { return }
            center.requestAuthorization(options: [.alert, .sound, .badge]) { _, _ in }
        }
        #endif
    }

    public func deliverIfNeeded(
        event: LocalNotificationEvent,
        store: AntigravitySessionStore? = nil
    ) {
        guard !deliveredEventIds.contains(event.id) else { return }
        deliveredEventIds.insert(event.id)
        registerApprovalCategoryIfNeeded()

        #if canImport(UserNotifications) && os(iOS)
        let activeStore = store ?? attachedStore
        let summary = activeStore?.summaries.first(where: {
            $0.cascadeId == event.cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, event.cascadeId)
        })
        let waitingStep = event.approvalStep
        let isApproval = event.isApproval
            || summary?.status == .waiting
            || summary?.status == .blocked
            || waitingStep != nil
            || event.title.localizedCaseInsensitiveContains("approv")
            || event.title.localizedCaseInsensitiveContains("command")

        let content = UNMutableNotificationContent()
        content.title = event.title
        content.body = event.body
        content.sound = .default
        if !event.cascadeId.isEmpty {
            content.threadIdentifier = event.cascadeId
        }

        var info: [String: Any] = ["cascadeId": event.cascadeId]
        if isApproval {
            let lang = language
            content.categoryIdentifier = WatchConnectivityCodec.approvalNotificationCategory
            info["cascadeTitle"] = summary?.title ?? event.title
            info["stepIndex"] = waitingStep?.stepIndex ?? max(1, event.stepIndex)
            // `stepIndex` may be a progress number; only this names what Allow approves.
            if let waitingStep {
                info[WatchConnectivityCodec.approvalRequestIdKey] = ApprovalRequestReference(step: waitingStep).encoded
            }
            info["totalSteps"] = max(event.totalSteps, summary?.totalSteps ?? 1, waitingStep?.stepIndex ?? 1)
            let permSpec = waitingStep?.effectiveRequestedInteraction?.permission
            let wholeCommand = WatchAskProjector.command(in: waitingStep)
            let ask = WatchAskProjector.ask(in: waitingStep, lang)
            let lowerPermAction = permSpec?.action.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() ?? ""
            let dynamicPromptTitle: String = {
                if let desc = permSpec?.actionDescription?.trimmingCharacters(in: .whitespacesAndNewlines), !desc.isEmpty {
                    return desc
                }
                if lowerPermAction == "execute_url" {
                    return lang.t("Allow executing actions on this URL?", "允许在此网址执行操作？")
                }
                if lowerPermAction == "unsandboxed" {
                    return lang.t("Allow running outside sandbox?", "允许在沙箱外运行此命令？")
                }
                if wholeCommand != nil || lowerPermAction == "command" {
                    return PocketIonWords.runThisCommand(lang)
                }
                return ask?.question ?? PocketIonConversationState.needsYou.word(lang) ?? ""
            }()
            info["promptTitle"] = dynamicPromptTitle
            if let wholeCommand {
                info["commandLine"] = wholeCommand
                info["isWholeCommand"] = true
            } else {
                if let ask { info.merge(WatchConnectivityCodec.notificationUserInfo(for: ask.subject)) { $1 } }
                info["commandLine"] = ask?.text
                    ?? waitingStep.flatMap { WaitingInteractionPreviewFormatter.formatPreview(step: $0) }
                    ?? event.pendingActionPreview
                    ?? summary?.pendingInteractionTitle
                    ?? event.body
                info["isWholeCommand"] = false
            }
            let resolvedHostName: String? = {
                if summary?.isCloud == true {
                    return "Cloud"
                }
                let candidate = summary?.originHostName ?? activeStore?.activeHost.hostname
                let trimmed = candidate?.trimmingCharacters(in: .whitespacesAndNewlines)
                return (trimmed?.isEmpty == false) ? trimmed : nil
            }()
            if let resolvedHostName {
                info["hostName"] = resolvedHostName
            }
            if let cwd = waitingStep?.runCommand?.cwd.trimmingCharacters(in: .whitespacesAndNewlines), !cwd.isEmpty {
                info["workingDirectory"] = cwd
            }
            if let detail = (waitingStep?.effectiveRequestedInteraction?.rawSummary ?? event.pendingActionPreview)?
                .trimmingCharacters(in: .whitespacesAndNewlines),
               !detail.isEmpty {
                info["detailSummary"] = detail
            }
        }
        content.userInfo = info

        let trigger = UNTimeIntervalNotificationTrigger(timeInterval: 0.5, repeats: false)
        let request = UNNotificationRequest(identifier: event.id, content: content, trigger: trigger)
        UNUserNotificationCenter.current().add(request)
        if event.isApproval, activeStore?.isAppInForeground == true { feelRequestWithoutSound() }
        #endif
    }

    #if canImport(UserNotifications) && os(iOS)
    /// In the open app a notification with a sound can be felt already. One that may not show, or has no sound, can't.
    private func feelRequestWithoutSound() {
        Task {
            let settings = await UNUserNotificationCenter.current().notificationSettings()
            guard settings.authorizationStatus != .authorized || settings.soundSetting != .enabled else { return }
            AntigravityHaptics.needsYou()
        }
    }
    #endif

    public func deliverIfNeeded(
        event: (id: String, title: String, body: String, cascadeId: String)?,
        store: AntigravitySessionStore? = nil
    ) {
        guard let event else { return }
        let activeStore = store ?? attachedStore
        let summary = activeStore?.summaries.first(where: {
            $0.cascadeId == event.cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, event.cascadeId)
        })
        let isApproval = (summary?.status == .waiting || summary?.status == .blocked)
            || event.title.localizedCaseInsensitiveContains("approv")
            || event.title.localizedCaseInsensitiveContains("command")
        let structured = LocalNotificationEvent(
            id: event.id,
            cascadeId: event.cascadeId,
            title: event.title,
            body: event.body,
            newStatus: isApproval ? .waiting : (summary?.status ?? .done),
            isApproval: isApproval,
            stepIndex: max(1, summary?.currentStepIndex ?? 1),
            totalSteps: max(1, summary?.totalSteps ?? 1),
            pendingActionPreview: summary?.pendingInteractionTitle
        )
        deliverIfNeeded(event: structured, store: store)
    }

    /// Surgically removes ONLY delivered notifications belonging to `cascadeId`, preserving
    /// notifications for all other conversations in Notification Center and on Apple Watch.
    public func clearDeliveredNotifications(forCascadeId cascadeId: String) {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        #if canImport(UserNotifications) && os(iOS)
        let center = UNUserNotificationCenter.current()
        center.getDeliveredNotifications { notifications in
            let meta = notifications.map { item in
                NotificationPolicy.DeliveredNotificationMeta(
                    identifier: item.request.identifier,
                    threadIdentifier: item.request.content.threadIdentifier,
                    userInfoCascadeId: item.request.content.userInfo["cascadeId"] as? String
                )
            }
            let matching = NotificationPolicy.matchingIdentifiersToClear(
                forCascadeId: trimmed,
                delivered: meta
            )
            if !matching.isEmpty {
                center.removeDeliveredNotifications(withIdentifiers: matching)
            }
        }
        #endif
    }

    /// Tells the user that a background Allow / Deny was not sent, so it never fails silently.
    private func deliverApprovalNotSentNotice(cascadeId: String) {
        #if canImport(UserNotifications) && os(iOS)
        let lang = language
        let content = UNMutableNotificationContent()
        content.title = lang.t("Decision not sent", "操作未发送")
        if attachedStore?.isCloudReauthRequired == true {
            content.body = lang.t(
                "Your Google sign-in expired. Open the app, sign in again, then decide.",
                "Google 登录已过期。打开应用重新登录后再决定。"
            )
        } else {
            content.body = lang.t(
                "This request may have changed or could not be confirmed. Open the conversation to review it.",
                "这条请求可能已变化，或暂时无法确认。打开对话查看后再决定。"
            )
        }
        content.sound = .default
        content.userInfo = ["cascadeId": cascadeId]
        let request = UNNotificationRequest(
            identifier: NotificationPolicy.approvalNotSentIdentifier(forCascadeId: cascadeId),
            content: content,
            trigger: nil
        )
        UNUserNotificationCenter.current().add(request)
        #endif
    }

    private func clearApprovalNotSentNotice(cascadeId: String) {
        #if canImport(UserNotifications) && os(iOS)
        UNUserNotificationCenter.current().removeDeliveredNotifications(
            withIdentifiers: [NotificationPolicy.approvalNotSentIdentifier(forCascadeId: cascadeId)]
        )
        #endif
    }

    fileprivate func handleNotificationAction(
        actionIdentifier: String,
        cascadeId: String,
        requestId: String?,
        userText: String?
    ) async {
        // Only a tap on the notification itself opens the app.
        if actionIdentifier != UNNotificationDefaultActionIdentifier { LaunchMotion.appWorks() }
        let isApprovalDecision = actionIdentifier == WatchConnectivityCodec.allowActionIdentifier
            || actionIdentifier == WatchConnectivityCodec.denyActionIdentifier
        if isApprovalDecision {
            clearApprovalNotSentNotice(cascadeId: cascadeId)
        }
        guard let store = attachedStore else {
            if isApprovalDecision {
                deliverApprovalNotSentNotice(cascadeId: cascadeId)
            }
            return
        }
        if !cascadeId.isEmpty {
            clearDeliveredNotifications(forCascadeId: cascadeId)
        }
        switch actionIdentifier {
        case WatchConnectivityCodec.allowActionIdentifier:
            let sent = await store.resolveNotificationApprovalAction(
                cascadeId: cascadeId,
                requestId: requestId,
                allow: true
            )
            if !sent {
                deliverApprovalNotSentNotice(cascadeId: cascadeId)
            }
            WatchConnectivityBridge.shared.sync(with: store, immediate: true)
            return
        case WatchConnectivityCodec.denyActionIdentifier:
            let sent = await store.resolveNotificationApprovalAction(
                cascadeId: cascadeId,
                requestId: requestId,
                allow: false
            )
            if !sent {
                deliverApprovalNotSentNotice(cascadeId: cascadeId)
            }
            WatchConnectivityBridge.shared.sync(with: store, immediate: true)
            return
        case WatchConnectivityCodec.replyVoiceActionIdentifier:
            if !cascadeId.isEmpty, store.activeCascadeId != cascadeId {
                store.selectCascade(cascadeId)
            }
            if let text = userText?.trimmingCharacters(in: .whitespacesAndNewlines), !text.isEmpty {
                store.composerDraftText = text
                store.sendCurrentDraft()
            }
        case UNNotificationDefaultActionIdentifier:
            if !cascadeId.isEmpty {
                store.selectCascade(cascadeId, prioritizeLatestRefresh: true)
            }
        default:
            break
        }
        WatchConnectivityBridge.shared.sync(with: store, immediate: true)
    }
}

#if canImport(UserNotifications) && os(iOS)
extension NotificationCoordinator: UNUserNotificationCenterDelegate {
    public nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification
    ) async -> UNNotificationPresentationOptions {
        [.banner, .sound, .list]
    }

    public nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse
    ) async {
        let actionId = response.actionIdentifier
        let userInfo = response.notification.request.content.userInfo
        let cascadeId = (userInfo["cascadeId"] as? String) ?? ""
        let requestId = userInfo[WatchConnectivityCodec.approvalRequestIdKey] as? String
        let userText = (response as? UNTextInputNotificationResponse)?.userText
        await NotificationCoordinator.shared.handleNotificationAction(
            actionIdentifier: actionId,
            cascadeId: cascadeId,
            requestId: requestId,
            userText: userText
        )
    }
}
#endif
