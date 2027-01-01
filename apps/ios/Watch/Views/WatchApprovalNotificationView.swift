import SwiftUI
import Observation
import AntigravityData
#if os(watchOS)
import UserNotifications
import WatchKit
#if canImport(WatchConnectivity)
import WatchConnectivity
#endif
#endif

/// Screen `W08_APPROVAL_NOTIFICATION`: whose and what, the command, and one line of buttons.
/// `Hold to allow` (`watch.approval.allow`) exists ONLY when BOTH:
/// (a) the iPhone says that the text is everything that would be allowed (`approval.canAllowOnWatch`), AND
/// (b) the question, all of the text and what it can break fit above the buttons without scrolling, measured with
///     `ViewThatFits(in: .vertical)`.
public struct WatchApprovalNotificationView: View {
    private enum Decision { case allow, deny }

    public let approval: WatchPendingApproval
    public var linkState: WatchLinkState
    public var allowsTapToApprove: Bool
    public var previewHoldProgress: Double?
    public var onDismiss: (@MainActor () -> Void)?
    /// Both say whether the answer has arrived. Until then the page shows that it is on its way.
    public var onAllow: @MainActor () async -> Bool
    public var onDeny: @MainActor () async -> Bool
    public var onOpenOnPhone: (@MainActor () -> Void)?

    @Environment(\.watchOpenOnPhone) private var environmentOpenOnPhone
    @Environment(\.watchLanguage) private var language
    @State private var sending: Decision?

    public init(
        approval: WatchPendingApproval,
        linkState: WatchLinkState = .ok,
        allowsTapToApprove: Bool? = nil,
        previewHoldProgress: Double? = nil,
        onDismiss: (@MainActor () -> Void)? = nil,
        onAllow: @MainActor @escaping () async -> Bool,
        onDeny: @MainActor @escaping () async -> Bool,
        onOpenOnPhone: (@MainActor () -> Void)? = nil
    ) {
        self.approval = approval
        self.linkState = linkState
        self.allowsTapToApprove = allowsTapToApprove ?? Self.detectVerificationTapFallback()
        self.previewHoldProgress = previewHoldProgress ?? Self.detectPreviewHoldProgress()
        self.onDismiss = onDismiss
        self.onAllow = onAllow
        self.onDeny = onDeny
        self.onOpenOnPhone = onOpenOnPhone
    }

    private static func detectVerificationTapFallback() -> Bool {
        if let envVal = ProcessInfo.processInfo.environment["POCKETION_WATCH_VERIFY"]?
            .trimmingCharacters(in: .whitespacesAndNewlines),
           !envVal.isEmpty {
            return true
        }
        return CommandLine.arguments.contains("--watch-verify")
    }

    private static func detectPreviewHoldProgress() -> Double? {
        if let raw = ProcessInfo.processInfo.environment["POCKETION_WATCH_APPROVAL_HOLD_PROGRESS"]?
            .trimmingCharacters(in: .whitespacesAndNewlines),
           let value = Double(raw) {
            return min(max(value, 0.0), 1.0)
        }
        let args = CommandLine.arguments
        if let idx = args.firstIndex(of: "--watch-approval-hold-progress"),
           idx + 1 < args.count,
           let value = Double(args[idx + 1]) {
            return min(max(value, 0.0), 1.0)
        }
        return nil
    }

    private var commandLines: [String] {
        var lines = approval.commandLine.components(separatedBy: .newlines)
        while lines.last?.trimmingCharacters(in: .whitespaces).isEmpty == true {
            lines.removeLast()
        }
        return lines
    }

    private static var closeTop: CGFloat {
        WatchTypography.isCompactWatch ? 6 : 9
    }

    private static var askTop: CGFloat {
        guard WatchTypography.isCompactWatch else { return 49 }
        return WatchTypography.screenWidth < 170 ? 42 : 44
    }

    public var body: some View {
        ZStack(alignment: .topLeading) {
            content
                .padding(.top, onDismiss == nil ? WatchMetrics.sibling : Self.askTop)
                // The 0 keeps the page from growing past the glass for a version that isn't shown.
                .frame(maxWidth: .infinity, minHeight: 0, maxHeight: .infinity, alignment: .topLeading)
                .clipped()
            if let onDismiss {
                WatchGlassCircleButton(
                    systemName: "xmark",
                    iconSize: 13,
                    iconWeight: .semibold,
                    expandsTouchTarget: false,
                    accessibilityLabel: PocketIonWords.close(language),
                    accessibilityId: "watch.nav.back",
                    action: onDismiss
                )
                .padding(.leading, WatchMetrics.shapeEdge)
                .padding(.top, Self.closeTop)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .watchBackdrop()
        .ignoresSafeArea(.container, edges: .all)
        .navigationBarBackButtonHidden(true)
        #if os(watchOS) || os(iOS)
        .toolbar(.hidden, for: .navigationBar)
        #else
        .toolbar(.hidden, for: .automatic)
        #endif
    }

    @ViewBuilder
    private var content: some View {
        if linkState.isBlockedForApproval {
            fittingPages(
                wholeDock: { WatchLockedApprovalDock(linkState: linkState) },
                trimmedDock: { WatchLockedApprovalDock(linkState: linkState) }
            )
        } else if !approval.canAllowOnWatch {
            fittingPages(
                wholeDock: { denyAndOnPhone },
                trimmedDock: { denyAndOnPhone }
            )
        } else {
            // Everything that would be allowed and what it can break, or no Allow. A page that scrolls never has one.
            fittingPages(
                wholeDock: { denyAndAllow },
                trimmedDock: { denyAndOnPhone }
            )
        }
    }

    private func fittingPages<WholeDock: View, TrimmedDock: View>(
        @ViewBuilder wholeDock: @escaping () -> WholeDock,
        @ViewBuilder trimmedDock: @escaping () -> TrimmedDock
    ) -> some View {
        ViewThatFits(in: .vertical) {
            page(showsName: true, shownLines: nil, dock: wholeDock)
            page(showsName: false, shownLines: nil, dock: wholeDock)
            page(showsName: true, shownLines: 3, dock: trimmedDock)
            page(showsName: true, shownLines: 2, dock: trimmedDock)
            page(showsName: false, shownLines: 2, dock: trimmedDock)
            page(showsName: true, shownLines: 1, dock: trimmedDock)
            page(showsName: false, shownLines: 1, dock: trimmedDock)
            scrollingPage(dock: trimmedDock)
        }
    }

    private func page<Dock: View>(
        showsName: Bool,
        shownLines: Int?,
        @ViewBuilder dock: () -> Dock
    ) -> some View {
        VStack(spacing: 0) {
            VStack(alignment: .leading, spacing: WatchMetrics.sibling) {
                words(showsName: showsName, shownLines: shownLines)
                danger
            }
            // Counts when it is measured whether all of it fits above the buttons.
            Spacer(minLength: WatchMetrics.sibling)
            pinned(dock)
        }
    }

    /// For very large text: the words move. What it can break and the buttons stay.
    private func scrollingPage<Dock: View>(@ViewBuilder dock: () -> Dock) -> some View {
        VStack(spacing: WatchMetrics.sibling) {
            ScrollView {
                VStack(alignment: .leading, spacing: WatchMetrics.sibling) {
                    words(showsName: true, shownLines: nil)
                }
            }
            .contentMargins(.vertical, 0, for: .scrollContent)
            VStack(spacing: WatchMetrics.sibling) {
                danger
                pinned(dock)
            }
            // Larger, and nothing would be left of what it is about.
            .dynamicTypeSize(...Self.largestPinnedText)
        }
    }

    private static let largestPinnedText = DynamicTypeSize.accessibility1

    private func pinned<Dock: View>(_ dock: () -> Dock) -> some View {
        dock()
            .frame(maxWidth: .infinity)
            .padding(.horizontal, WatchMetrics.shapeEdge)
            .padding(.bottom, WatchMetrics.padding)
    }

    @ViewBuilder
    private func words(showsName: Bool, shownLines: Int?) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            if showsName, !approval.cascadeTitle.isEmpty {
                Text(approval.cascadeTitle)
                    .watchFont(.glance, weight: .semibold)
                    .foregroundStyle(WatchTheme.soft)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .accessibilityIdentifier("watch.approval.name")
            }
            WatchAskQuestion(question: approval.question(language))
        }
        .padding(.horizontal, WatchMetrics.wordEdge)

        commandWell(shownLines: shownLines)
            .padding(.horizontal, WatchMetrics.shapeEdge)
    }

    private func commandWell(shownLines: Int?) -> some View {
        let text: String
        let lineLimit: Int?
        let moreLines: String?
        if let keep = shownLines {
            let lines = commandLines
            if lines.count > keep {
                // A line is a line of the command, not of the glass: a wrapped one counts once and is shown whole.
                text = lines.prefix(keep).joined(separator: "\n")
                lineLimit = nil
                moreLines = PocketIonWords.moreLines(lines.count - keep, language)
            } else {
                // One endless line ends in "…" and has no count.
                text = approval.commandLine
                lineLimit = keep
                moreLines = nil
            }
        } else {
            text = approval.commandLine
            lineLimit = nil
            moreLines = nil
        }

        return WatchCodeWell(
            text,
            moreLines: moreLines,
            lineLimit: lineLimit,
            verticalPadding: WatchMetrics.sibling,
            lineSpacing: 0,
            accessibilityId: "watch.approval.command"
        )
    }

    @ViewBuilder
    private var danger: some View {
        if let danger = approval.dangerWords(language) {
            HStack(alignment: .firstTextBaseline, spacing: 5) {
                Image(systemName: "exclamationmark.triangle")
                    .watchSign(11)
                    .accessibilityHidden(true)
                Text(danger)
                    .watchFont(.glance, weight: .semibold)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("watch.approval.danger")
            }
            .foregroundStyle(WatchTheme.coral)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, WatchMetrics.wordEdge)
        }
    }

    private var denyAndAllow: some View {
        HStack(spacing: WatchMetrics.sibling) {
            denyButton
            WatchHoldToConfirmButton(
                PocketIonWords.holdToAllow(language),
                holdDuration: WatchMotion.holdToAllowDuration,
                isEnabled: sending != .deny,
                allowsTapCompletion: allowsTapToApprove,
                previewProgress: previewHoldProgress,
                accessibilityId: "watch.approval.allow",
                onConfirm: { await decide(.allow, onAllow) }
            )
        }
    }

    private var denyAndOnPhone: some View {
        HStack(spacing: WatchMetrics.sibling) {
            denyButton
            WatchOnIPhoneButton(isEnabled: sending == nil, accessibilityId: "watch.approval.openOnPhone") {
                (onOpenOnPhone ?? environmentOpenOnPhone)?()
            }
        }
    }

    private var denyButton: some View {
        WatchDenyButton(isSending: sending == .deny, isEnabled: sending != .allow) {
            Task { await decide(.deny, onDeny) }
        }
    }

    /// One answer at a time. After a yes the page goes, so the button doesn't come back first.
    @discardableResult
    private func decide(_ decision: Decision, _ act: @MainActor () async -> Bool) async -> Bool {
        guard sending == nil else { return false }
        sending = decision
        let hasArrived = await act()
        if !hasArrived { sending = nil }
        return hasArrived
    }
}

/// The question over a command, whole. A name that is a little too long makes it smaller, a longer one takes a second
/// line, and that line counts when it is measured whether everything fits.
private struct WatchAskQuestion: View {
    /// 12 pt is the smallest on the smallest Watch.
    private static let floor: CGFloat = 12
    @ScaledMetric(relativeTo: .body) private var scaledRead: CGFloat = WatchTypeStyle.read.baseSize(compact: WatchTypography.isCompactWatch)

    let question: String

    var body: some View {
        ViewThatFits(in: .horizontal) {
            line(size: scaledRead).lineLimit(1)
            line(size: max(Self.floor, scaledRead * WatchTypography.shrink)).lineLimit(1)
            line(size: max(Self.floor, scaledRead * 0.75)).lineLimit(1)
            line(size: Self.floor).lineLimit(1)
            line(size: scaledRead).fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func line(size: CGFloat) -> some View {
        Text(question)
            .font(.system(size: size, weight: .semibold))
            .foregroundStyle(WatchTheme.ink)
            .accessibilityIdentifier("watch.approval.title")
    }
}

#if os(watchOS)
public enum WatchApprovalResolutionOutcome: String, Sendable, Equatable {
    case allowed
    case denied
    case handedOffToPhone
}

@MainActor
@Observable
public final class WatchApprovalNotificationState {
    public var approval: WatchPendingApproval?
    public var linkState: WatchLinkState = .ok
    public var language: AppLanguage = WatchCompanionSnapshot.emptyAwaitingSync.language
    public var statusMessage: String? = nil
    public var isAuthorizing: Bool = false
    public var resolvedOutcome: WatchApprovalResolutionOutcome? = nil
    public var hasConfirmedDeliveryFailure: Bool = false

    public init(approval: WatchPendingApproval? = nil) {
        self.approval = approval
    }

    /// Whether the way to the computer that asks is open right now.
    func updateLink() {
        #if canImport(WatchConnectivity)
        guard WCSession.isSupported() else { return }
        let session = WCSession.default
        let isActivated = (session.activationState == .activated)
        if isActivated && session.isReachable {
            hasConfirmedDeliveryFailure = false
        }
        let latest = WatchConnectivityCodec.decodeSnapshotPayload(session.receivedApplicationContext)
        if let latest, latest.language != language { language = latest.language }
        // The computer that asks need not be the chosen one.
        let host = latest?.devices.first { $0.name == approval?.hostName }
        let isPhoneReachable = WatchSyncDeliveryPolicy.resolveNotificationPhoneReachable(
            isActivated: isActivated,
            sessionReachable: session.isReachable,
            isCompanionAppInstalled: session.isCompanionAppInstalled,
            needsUnlockAfterReboot: session.iOSDeviceNeedsUnlockAfterRebootForReachability,
            hasConfirmedDeliveryFailure: hasConfirmedDeliveryFailure
        )
        let link = WatchLinkState.resolve(
            isPhoneReachable: isPhoneReachable,
            phoneOnline: latest?.phoneOnline ?? true,
            hostOnline: host?.isOnline ?? latest?.activeDeviceOnline ?? true,
            hostName: host?.name ?? latest?.activeDeviceName ?? "",
            needsSignIn: host.map { $0.needsSignIn == true } ?? latest?.needsSignIn ?? false
        )
        if link != linkState { linkState = link }
        #endif
    }
}

public struct WatchApprovalNotificationSceneView: View {
    @Bindable public var state: WatchApprovalNotificationState
    /// With the request that was on the page: another notification can take its place at any time.
    public var onAllow: @MainActor (WatchPendingApproval) async -> Bool
    public var onDeny: @MainActor (WatchPendingApproval) async -> Bool
    public var onOpenOnPhone: @MainActor () -> Void
    public var onDismiss: @MainActor () -> Void

    public init(
        state: WatchApprovalNotificationState,
        onAllow: @MainActor @escaping (WatchPendingApproval) async -> Bool,
        onDeny: @MainActor @escaping (WatchPendingApproval) async -> Bool,
        onOpenOnPhone: @MainActor @escaping () -> Void = {},
        onDismiss: @MainActor @escaping () -> Void = {}
    ) {
        self.state = state
        self.onAllow = onAllow
        self.onDeny = onDeny
        self.onOpenOnPhone = onOpenOnPhone
        self.onDismiss = onDismiss
    }

    public var body: some View {
        ZStack(alignment: .bottom) {
            if let outcome = state.resolvedOutcome {
                resolvedFeedbackView(outcome)
            } else if let approval = state.approval {
                WatchApprovalNotificationView(
                    approval: approval,
                    linkState: state.linkState,
                    onAllow: { await onAllow(approval) },
                    onDeny: { await onDeny(approval) },
                    onOpenOnPhone: onOpenOnPhone
                )
                .id(approval.requestKey)
            } else {
                awaitingPayloadView
            }

            if state.resolvedOutcome == nil, let status = state.statusMessage {
                WatchToast(status)
            }
        }
        .watchBackdrop()
        .environment(\.watchLanguage, state.language)
        .task(id: state.statusMessage) {
            // It lies over the buttons, which are needed again after a no.
            guard state.statusMessage != nil else { return }
            try? await Task.sleep(for: .milliseconds(PocketIonSpec.Toast.plain))
            if !Task.isCancelled { state.statusMessage = nil }
        }
        .task {
            // The iPhone often comes into reach only after the notification is there.
            while !Task.isCancelled, state.resolvedOutcome == nil {
                state.updateLink()
                try? await Task.sleep(for: .seconds(1))
            }
        }
    }

    private func resolvedFeedbackView(_ outcome: WatchApprovalResolutionOutcome) -> some View {
        let color: Color
        let symbol: String
        let headline: String
        switch outcome {
        case .allowed:
            (color, symbol, headline) = (WatchTheme.emerald, "checkmark", PocketIonWords.allowed(state.language))
        case .denied:
            (color, symbol, headline) = (WatchTheme.ink, "xmark", PocketIonWords.denied(state.language))
        case .handedOffToPhone:
            (color, symbol, headline) = (WatchTheme.ink, "iphone", PocketIonWords.onIPhone(state.language))
        }

        return WatchWords(spacing: WatchMetrics.sibling) {
            Spacer(minLength: WatchMetrics.pair)
            WatchMark.tile(symbol)
            Text(headline)
                .watchFont(.read, weight: .semibold)
                .foregroundStyle(color)
                .lineLimit(2)
            if let approval = state.approval {
                Text(approval.cascadeTitle)
                    .watchFont(.glance, weight: .semibold)
                    .foregroundStyle(WatchTheme.ink)
                    .lineLimit(1)
                WatchCodeWell(approval.commandLine, lineLimit: 2)
            }
            Spacer(minLength: WatchMetrics.pair)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .watchBackdrop()
        .accessibilityIdentifier("watch.approval.resolvedBanner")
    }

    private var awaitingPayloadView: some View {
        WatchWords(spacing: WatchMetrics.sibling) {
            Spacer(minLength: WatchMetrics.pair)
            WatchMark.tile("bell.badge")
            Text(PocketIonConversationState.needsYou.word(state.language) ?? "")
                .watchFont(.read, weight: .semibold)
                .foregroundStyle(WatchTheme.ink)
            Text(PocketIonWords.approveOnIPhone(state.language))
                .watchFont(.glance)
                .foregroundStyle(WatchTheme.soft)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: WatchMetrics.pair)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .watchBackdrop()
        .accessibilityIdentifier("watch.approval.awaitingPayload")
    }
}

#if canImport(WatchConnectivity)
private final class WatchNotificationSessionFallbackDelegate: NSObject, WCSessionDelegate, @unchecked Sendable {
    static let shared = WatchNotificationSessionFallbackDelegate()
    private let lock = NSLock()
    private var pendingPayloads: [Data] = []

    func enqueue(_ data: Data) {
        lock.lock()
        pendingPayloads.append(data)
        lock.unlock()
    }

    private func drainPayloads() -> [Data] {
        lock.lock()
        let items = pendingPayloads
        pendingPayloads.removeAll()
        lock.unlock()
        return items
    }

    nonisolated func session(
        _ session: WCSession,
        activationDidCompleteWith activationState: WCSessionActivationState,
        error: (any Error)?
    ) {
        guard activationState == .activated else { return }
        for data in drainPayloads() {
            guard let command = WatchConnectivityCodec.decodeCommand(from: data),
                  !command.kind.requiresLivePathOnly else {
                continue
            }
            let payload: [String: Any] = [WatchConnectivityCodec.commandKey: data]
            if session.isReachable {
                session.sendMessageNonisolated(payload, replyHandler: nil) { _ in
                    WCSession.default.transferUserInfo([WatchConnectivityCodec.commandKey: data])
                }
            } else {
                session.transferUserInfo(payload)
            }
        }
    }
}
#endif

/// watchOS custom Long-Look Notification controller for `POCKETION_APPROVAL_REQUEST`.
public final class WatchApprovalNotificationController: WKUserNotificationHostingController<WatchApprovalNotificationSceneView> {
    public override class var isInteractive: Bool { true }

    private let state = WatchApprovalNotificationState()

    public override var body: WatchApprovalNotificationSceneView {
        WatchApprovalNotificationSceneView(
            state: state,
            onAllow: { [state] in await Self.allow($0, state) },
            onDeny: { [state] in await Self.deny($0, state) },
            onOpenOnPhone: { [state] in
                guard state.resolvedOutcome == nil, let approval = state.approval else { return }
                state.resolvedOutcome = .handedOffToPhone
                Self.dispatchNotificationCommand(
                    WatchRemoteCommand(
                        kind: .openOnPhone,
                        cascadeId: approval.cascadeId,
                        handoffTarget: .chat
                    )
                )
            },
            onDismiss: { [weak self] in self?.performDismissAction() }
        )
    }

    private static func allow(_ approval: WatchPendingApproval, _ state: WatchApprovalNotificationState) async -> Bool {
        guard canAnswer(approval, state), approval.canAllowOnWatch else { return false }
        state.isAuthorizing = true
        defer { state.isAuthorizing = false }
        guard await WatchWristUnlockGuard().verifyUnlockedOnWrist(reason: approval.question(state.language)) else {
            return refuse(PocketIonWords.unlockWatch(state.language), approval, state)
        }
        let ack = await dispatchLiveApprovalCommand(
            WatchRemoteCommand(
                kind: .approveCommand,
                cascadeId: approval.cascadeId,
                stepIndex: approval.stepIndex,
                approvalRequestId: approval.requestId,
                approvalScope: .once,
                wristVerified: true
            ),
            state
        )
        guard ack.accepted else { return refuse(ack.reason ?? PocketIonWords.notSent(state.language), approval, state) }
        WatchHaptics.success()
        finish(.allowed, approval, state)
        return true
    }

    private static func deny(_ approval: WatchPendingApproval, _ state: WatchApprovalNotificationState) async -> Bool {
        guard canAnswer(approval, state) else { return false }
        state.isAuthorizing = true
        defer { state.isAuthorizing = false }
        let ack = await dispatchLiveApprovalCommand(
            WatchRemoteCommand(
                kind: .denyCommand,
                cascadeId: approval.cascadeId,
                stepIndex: approval.stepIndex,
                approvalRequestId: approval.requestId
            ),
            state
        )
        guard ack.accepted else { return refuse(ack.reason ?? PocketIonWords.notSent(state.language), approval, state) }
        finish(.denied, approval, state)
        return true
    }

    private static func canAnswer(_ approval: WatchPendingApproval, _ state: WatchApprovalNotificationState) -> Bool {
        !state.isAuthorizing && state.resolvedOutcome == nil && isShown(approval, state)
    }

    private static func isShown(_ approval: WatchPendingApproval, _ state: WatchApprovalNotificationState) -> Bool {
        state.approval?.isSameRequest(as: approval) == true
    }

    /// The answer can come when the next request is already on the page. That one is still open.
    private static func finish(
        _ outcome: WatchApprovalResolutionOutcome,
        _ approval: WatchPendingApproval,
        _ state: WatchApprovalNotificationState
    ) {
        if isShown(approval, state) { state.resolvedOutcome = outcome }
    }

    /// Over the page of the next request it says which one it was.
    private static func refuse(
        _ words: String,
        _ approval: WatchPendingApproval,
        _ state: WatchApprovalNotificationState
    ) -> Bool {
        WatchHaptics.failure()
        state.statusMessage = isShown(approval, state) ? words : "\(approval.cascadeTitle) · \(words)"
        return false
    }

    public override func didReceive(_ notification: UNNotification) {
        let userInfo = notification.request.content.userInfo
        if let parsed = WatchConnectivityCodec.pendingApproval(fromNotificationUserInfo: userInfo) {
            state.approval = parsed
            state.statusMessage = nil
            state.resolvedOutcome = nil
            state.hasConfirmedDeliveryFailure = false
        }
        #if canImport(WatchConnectivity)
        if WCSession.isSupported(), WCSession.default.activationState != .activated {
            WCSession.default.activate()
            Task { @MainActor [state] in
                for _ in 0..<10 {
                    if WCSession.default.activationState == .activated { break }
                    try? await Task.sleep(for: .milliseconds(120))
                }
                state.updateLink()
            }
        }
        #endif
        state.updateLink()
    }

    private static func dispatchLiveApprovalCommand(
        _ command: WatchRemoteCommand,
        _ state: WatchApprovalNotificationState
    ) async -> WatchCommandAck {
        let language = state.language
        #if canImport(WatchConnectivity)
        guard WCSession.isSupported() else {
            return WatchCommandAck(accepted: false, reason: PocketIonWords.needsIPhoneToApprove(language))
        }
        let session = WCSession.default
        if session.activationState != .activated {
            session.activate()
            for _ in 0..<10 {
                if session.activationState == .activated { break }
                try? await Task.sleep(for: .milliseconds(120))
            }
        }
        guard session.activationState == .activated,
              WatchSyncDeliveryPolicy.resolveNotificationPhoneReachable(
                  isActivated: true,
                  sessionReachable: session.isReachable,
                  isCompanionAppInstalled: session.isCompanionAppInstalled,
                  needsUnlockAfterReboot: session.iOSDeviceNeedsUnlockAfterRebootForReachability
              ) else {
            state.hasConfirmedDeliveryFailure = true
            state.updateLink()
            return WatchCommandAck(accepted: false, reason: PocketIonWords.needsIPhoneToApprove(language))
        }
        let outcome: (ack: WatchCommandAck, transportSucceeded: Bool) = await withCheckedContinuation { continuation in
            WatchAppStore.transportQueue.async {
                guard let data = WatchConnectivityCodec.encodeCommand(command) else {
                    continuation.resume(returning: (WatchCommandAck(accepted: false, reason: PocketIonWords.needsIPhoneToApprove(language)), false))
                    return
                }
                let payload: [String: Any] = [WatchConnectivityCodec.commandKey: data]
                let signpost = WatchPerfSignpost.begin(WatchPerfSignpost.watchCommandSend)
                WCSession.default.sendMessageNonisolated(
                    payload,
                    replyHandler: { reply in
                        WatchPerfSignpost.end(WatchPerfSignpost.watchCommandSend, signpost)
                        continuation.resume(returning: (WatchConnectivityCodec.decodeCommandAckPayload(reply), true))
                    },
                    errorHandler: { _ in
                        WatchPerfSignpost.end(WatchPerfSignpost.watchCommandSend, signpost)
                        let reason = WCSession.default.isReachable
                            ? PocketIonWords.notSent(language)
                            : PocketIonWords.needsIPhoneToApprove(language)
                        continuation.resume(returning: (WatchCommandAck(accepted: false, reason: reason), false))
                    }
                )
            }
        }
        if outcome.transportSucceeded {
            state.hasConfirmedDeliveryFailure = false
        } else if !WCSession.default.isReachable {
            state.hasConfirmedDeliveryFailure = true
            state.updateLink()
        }
        return outcome.ack
        #else
        return WatchCommandAck(accepted: false, reason: PocketIonWords.needsIPhoneToApprove(language))
        #endif
    }

    private static func dispatchNotificationCommand(_ command: WatchRemoteCommand) {
        #if canImport(WatchConnectivity)
        guard !command.kind.requiresLivePathOnly, WCSession.isSupported() else { return }
        WatchAppStore.transportQueue.async {
            guard let data = WatchConnectivityCodec.encodeCommand(command) else { return }
            let session = WCSession.default
            if session.activationState == .activated {
                Self.sendEncodedPayload(data, via: session)
                return
            }
            if session.delegate == nil {
                WatchNotificationSessionFallbackDelegate.shared.enqueue(data)
                session.delegate = WatchNotificationSessionFallbackDelegate.shared
                session.activate()
                return
            }
            session.activate()
            Task.detached(priority: .userInitiated) {
                for _ in 0..<14 {
                    if WCSession.default.activationState == .activated {
                        Self.sendEncodedPayload(data, via: WCSession.default)
                        return
                    }
                    try? await Task.sleep(for: .milliseconds(150))
                }
            }
        }
        #endif
    }

    #if canImport(WatchConnectivity)
    private nonisolated static func sendEncodedPayload(_ data: Data, via session: WCSession) {
        let payload: [String: Any] = [WatchConnectivityCodec.commandKey: data]
        if session.isReachable {
            session.sendMessageNonisolated(payload, replyHandler: nil) { _ in
                WCSession.default.transferUserInfo([WatchConnectivityCodec.commandKey: data])
            }
        } else {
            session.transferUserInfo(payload)
        }
    }
    #endif
}
#endif
