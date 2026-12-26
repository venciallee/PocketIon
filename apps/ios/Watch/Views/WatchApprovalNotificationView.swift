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

/// Screen `W08_APPROVAL_NOTIFICATION`: Watch v4 Approval enforcing the core safety invariant:
/// `Hold to allow` (`watch.approval.allow`) exists ONLY when BOTH:
/// (a) `approval.isWholeCommand == true` (`approval.canAllowOnWatch`), AND
/// (b) the entire command fits above the bottom buttons without scrolling, measured dynamically via `ViewThatFits(in: .vertical)`.
public struct WatchApprovalNotificationView: View {
    public let approval: WatchPendingApproval
    public var linkState: WatchLinkState
    public var snapshotGeneratedAt: Date?
    public var allowsTapToApprove: Bool
    public var previewHoldProgress: Double?
    public var onDismiss: (@MainActor () -> Void)?
    public var onAllow: @MainActor () -> Void
    public var onDeny: @MainActor () -> Void
    public var onOpenOnPhone: (@MainActor () -> Void)?

    @Environment(\.watchOpenOnPhone) private var environmentOpenOnPhone
    @Environment(\.watchLanguage) private var language
    @Environment(\.dynamicTypeSize) private var textSize
    /// Only for the look of On iPhone. Whether there is an Allow is up to what fits.
    @State private var isTooLong = false

    public init(
        approval: WatchPendingApproval,
        linkState: WatchLinkState = .ok,
        snapshotGeneratedAt: Date? = nil,
        allowsTapToApprove: Bool? = nil,
        previewHoldProgress: Double? = nil,
        onDismiss: (@MainActor () -> Void)? = nil,
        onAllow: @MainActor @escaping () -> Void,
        onDeny: @MainActor @escaping () -> Void,
        onOpenOnPhone: (@MainActor () -> Void)? = nil
    ) {
        self.approval = approval
        self.linkState = linkState
        self.snapshotGeneratedAt = snapshotGeneratedAt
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

    /// White when the only way on is the iPhone: too long, or not a command.
    private var isPhoneTheWayOn: Bool {
        !linkState.isBlockedForApproval && (!approval.canAllowOnWatch || isTooLong)
    }

    private var tooLongCaption: String {
        let lines = approval.commandLine
            .components(separatedBy: .newlines)
            .filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }
            .count
        let hidden = lines - Self.linesWhenTooLong
        let tooLong = PocketIonWords.tooLongHere(language)
        guard hidden > 0 else { return tooLong }
        return PocketIonWords.moreLines(hidden, language) + (language == .english ? " " : "") + tooLong
    }

    private static let linesWhenTooLong = 2
    /// Pages of words begin a little higher than rows.
    private static let wordsTop = WatchVoiceMetrics.wordsY - WatchMetrics.contentStartY

    public var body: some View {
        WatchFrame(
            title: approval.cascadeTitle,
            scrollable: false,
            leftControl: {
                WatchGlassCircleButton(
                    systemName: "chevron.left",
                    accessibilityLabel: PocketIonWords.back(language),
                    accessibilityId: "watch.nav.back",
                    action: { onDismiss?() }
                )
            },
            rightControl: {
                WatchPill(
                    PocketIonWords.onIPhone(language),
                    systemName: "iphone",
                    isPrimary: isPhoneTheWayOn,
                    accessibilityId: "watch.approval.openOnPhone",
                    action: { (onOpenOnPhone ?? environmentOpenOnPhone)?() }
                )
            },
            bodyContent: {
                content
                    // The 0 keeps the page from growing past the glass for a version that isn't shown.
                    .frame(maxWidth: .infinity, minHeight: 0, maxHeight: .infinity, alignment: .topLeading)
                    .padding(.top, Self.wordsTop)
                    .clipped()
            }
        )
    }

    @ViewBuilder
    private var content: some View {
        if linkState.isBlockedForApproval {
            ViewThatFits(in: .vertical) {
                page(commandLines: 3) { WatchLockedApprovalDock(linkState: linkState) }
                scrollingPage(commandLines: 3) { WatchLockedApprovalDock(linkState: linkState) }
            }
        } else if !approval.canAllowOnWatch {
            ViewThatFits(in: .vertical) {
                page(commandLines: 4) { denyButton(fullWidth: true) }
                scrollingPage(commandLines: 4) { denyButton(fullWidth: true) }
            }
        } else {
            // The whole command and what it can do, or no Allow. A page that scrolls never has one.
            ViewThatFits(in: .vertical) {
                page(commandLines: nil) { denyAndAllow }
                    .onAppear { isTooLong = false }
                page(commandLines: Self.linesWhenTooLong, caption: tooLongCaption) { denyButton(fullWidth: true) }
                    .onAppear { isTooLong = true }
                scrollingPage(commandLines: Self.linesWhenTooLong, caption: tooLongCaption) { denyButton(fullWidth: true) }
                    .onAppear { isTooLong = true }
            }
        }
    }

    private func page<Dock: View>(
        commandLines: Int?,
        caption: String? = nil,
        @ViewBuilder dock: () -> Dock
    ) -> some View {
        VStack(spacing: 0) {
            words(commandLines: commandLines, caption: caption)
            // Counts when it is measured whether all of it fits above the buttons.
            Spacer(minLength: WatchMetrics.pair)
            pinned(dock)
        }
    }

    /// For large text: the words move, the buttons stay.
    private func scrollingPage<Dock: View>(
        commandLines: Int?,
        caption: String? = nil,
        @ViewBuilder dock: () -> Dock
    ) -> some View {
        VStack(spacing: WatchMetrics.pair) {
            ScrollView {
                words(commandLines: commandLines, caption: caption)
            }
            .contentMargins(.vertical, 0, for: .scrollContent)
            pinned(dock)
        }
    }

    private func pinned<Dock: View>(_ dock: () -> Dock) -> some View {
        dock()
            .frame(maxWidth: .infinity)
            .padding(.horizontal, WatchMetrics.shapeEdge)
            .padding(.bottom, WatchMetrics.padding)
    }

    private func words(commandLines: Int?, caption: String?) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(approval.question(language))
                .watchFont(.read, weight: .semibold)
                .foregroundStyle(WatchTheme.ink)
                .lineLimit(textSize.isAccessibilitySize ? 2 : 1)
                .minimumScaleFactor(0.85)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, WatchMetrics.wordEdge)
                .accessibilityIdentifier("watch.approval.title")

            WatchCodeWell(
                approval.commandLine,
                lineLimit: commandLines,
                verticalPadding: 6,
                lineSpacing: 0,
                accessibilityId: "watch.approval.command"
            )
            .padding(.horizontal, WatchMetrics.shapeEdge)
            .padding(.top, WatchMetrics.sibling)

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
                .padding(.horizontal, WatchMetrics.wordEdge)
                .padding(.top, WatchMetrics.sibling)
            }

            if let caption {
                Text(caption)
                    .watchFont(.glance)
                    .foregroundStyle(WatchTheme.soft)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, WatchMetrics.wordEdge)
                    .padding(.top, WatchMetrics.sibling)
                    .accessibilityIdentifier("watch.approval.tooLongCaption")
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var denyAndAllow: some View {
        HStack(spacing: WatchMetrics.sibling) {
            denyButton(fullWidth: false)
            WatchHoldToConfirmButton(
                PocketIonWords.holdToAllow(language),
                systemName: nil,
                holdDuration: WatchMotion.holdToAllowDuration,
                isEnabled: true,
                allowsTapCompletion: allowsTapToApprove,
                previewProgress: previewHoldProgress,
                accessibilityId: "watch.approval.allow",
                onConfirm: onAllow
            )
        }
    }

    private func denyButton(fullWidth: Bool) -> some View {
        Button(action: onDeny) {
            Text(PocketIonWords.deny(language))
                .watchFont(.act, weight: .semibold)
                .foregroundStyle(WatchTheme.ink)
                .lineLimit(1)
                .minimumScaleFactor(0.85)
                .frame(maxWidth: fullWidth ? .infinity : nil)
                .frame(width: fullWidth ? nil : 60, height: WatchMetrics.button)
                .background(WatchGlassCapsuleBackground())
        }
        .buttonStyle(WatchTactileButtonStyle())
        .accessibilityIdentifier("watch.approval.deny")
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

    public init(approval: WatchPendingApproval? = nil) {
        self.approval = approval
    }
}

public struct WatchApprovalNotificationSceneView: View {
    @Bindable public var state: WatchApprovalNotificationState
    public var onAllow: @MainActor () -> Void
    public var onDeny: @MainActor () -> Void
    public var onOpenOnPhone: @MainActor () -> Void
    public var onDismiss: @MainActor () -> Void

    public init(
        state: WatchApprovalNotificationState,
        onAllow: @MainActor @escaping () -> Void,
        onDeny: @MainActor @escaping () -> Void,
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
                    onDismiss: onDismiss,
                    onAllow: onAllow,
                    onDeny: onDeny,
                    onOpenOnPhone: onOpenOnPhone
                )
            } else {
                awaitingPayloadView
            }

            if state.resolvedOutcome == nil, let status = state.statusMessage {
                WatchToast(status)
            }
        }
        .watchBackdrop()
        .environment(\.watchLanguage, state.language)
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
            onAllow: { [state] in
                Self.performWristVerifiedApproval(state: state)
            },
            onDeny: { [state] in
                guard !state.isAuthorizing, state.resolvedOutcome == nil, let approval = state.approval else { return }
                state.isAuthorizing = true
                Task { @MainActor in
                    defer { state.isAuthorizing = false }
                    let ack = await Self.dispatchLiveApprovalCommand(
                        WatchRemoteCommand(
                            kind: .denyCommand,
                            cascadeId: approval.cascadeId,
                            stepIndex: approval.stepIndex,
                            approvalRequestId: approval.requestId
                        ),
                        state.language
                    )
                    guard ack.accepted else {
                        WatchHaptics.failure()
                        state.statusMessage = ack.reason ?? PocketIonWords.notSent(state.language)
                        return
                    }
                    state.statusMessage = PocketIonWords.denied(state.language)
                    state.resolvedOutcome = .denied
                }
            },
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

    private static func performWristVerifiedApproval(
        state: WatchApprovalNotificationState
    ) {
        guard !state.isAuthorizing, state.resolvedOutcome == nil, let approval = state.approval else { return }
        guard approval.canAllowOnWatch else { return }
        state.isAuthorizing = true
        Task { @MainActor in
            defer { state.isAuthorizing = false }
            let verified = await WatchWristUnlockGuard().verifyUnlockedOnWrist(
                reason: approval.question(state.language)
            )
            guard verified else {
                WatchHaptics.failure()
                state.statusMessage = PocketIonWords.unlockWatch(state.language)
                return
            }
            let ack = await Self.dispatchLiveApprovalCommand(
                WatchRemoteCommand(
                    kind: .approveCommand,
                    cascadeId: approval.cascadeId,
                    stepIndex: approval.stepIndex,
                    approvalRequestId: approval.requestId,
                    approvalScope: .once,
                    wristVerified: true
                ),
                state.language
            )
            guard ack.accepted else {
                WatchHaptics.failure()
                state.statusMessage = ack.reason ?? PocketIonWords.notSent(state.language)
                return
            }
            WatchHaptics.success()
            state.statusMessage = PocketIonWords.allowed(state.language)
            state.resolvedOutcome = .allowed
        }
    }

    public override func didReceive(_ notification: UNNotification) {
        let userInfo = notification.request.content.userInfo
        if let parsed = WatchConnectivityCodec.pendingApproval(fromNotificationUserInfo: userInfo) {
            state.approval = parsed
            state.statusMessage = nil
            state.resolvedOutcome = nil
        }
        #if canImport(WatchConnectivity)
        if WCSession.isSupported() {
            let session = WCSession.default
            if session.activationState != .activated {
                session.activate()
            }
            let cachedSnap = WatchConnectivityCodec.decodeSnapshotPayload(session.receivedApplicationContext)
            if let cachedSnap { state.language = cachedSnap.language }
            // The computer that asks need not be the chosen one.
            let host = cachedSnap?.devices.first { $0.name == state.approval?.hostName }
            state.linkState = WatchLinkState.resolve(
                isPhoneReachable: session.isReachable,
                phoneOnline: cachedSnap?.phoneOnline ?? true,
                hostOnline: host?.isOnline ?? cachedSnap?.activeDeviceOnline ?? true,
                hostName: host?.name ?? cachedSnap?.activeDeviceName ?? ""
            )
        }
        #endif
    }

    private static func dispatchLiveApprovalCommand(
        _ command: WatchRemoteCommand,
        _ language: AppLanguage
    ) async -> WatchCommandAck {
        #if canImport(WatchConnectivity)
        guard WCSession.isSupported(),
              let data = WatchConnectivityCodec.encodeCommand(command) else {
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
        guard session.activationState == .activated, session.isReachable else {
            return WatchCommandAck(accepted: false, reason: PocketIonWords.needsIPhoneToApprove(language))
        }
        let payload: [String: Any] = [WatchConnectivityCodec.commandKey: data]
        return await withCheckedContinuation { continuation in
            session.sendMessageNonisolated(
                payload,
                replyHandler: { reply in
                    continuation.resume(returning: WatchConnectivityCodec.decodeCommandAckPayload(reply))
                },
                errorHandler: { _ in
                    continuation.resume(returning: WatchCommandAck(accepted: false, reason: PocketIonWords.notSent(language)))
                }
            )
        }
        #else
        return WatchCommandAck(accepted: false, reason: PocketIonWords.needsIPhoneToApprove(language))
        #endif
    }

    private static func dispatchNotificationCommand(_ command: WatchRemoteCommand) {
        #if canImport(WatchConnectivity)
        guard !command.kind.requiresLivePathOnly else { return }
        guard WCSession.isSupported(),
              let data = WatchConnectivityCodec.encodeCommand(command) else { return }
        let session = WCSession.default
        if session.activationState == .activated {
            sendEncodedPayload(data, via: session)
            return
        }
        if session.delegate == nil {
            WatchNotificationSessionFallbackDelegate.shared.enqueue(data)
            session.delegate = WatchNotificationSessionFallbackDelegate.shared
            session.activate()
            return
        }
        session.activate()
        Task { @MainActor in
            for _ in 0..<14 {
                if WCSession.default.activationState == .activated {
                    sendEncodedPayload(data, via: WCSession.default)
                    return
                }
                try? await Task.sleep(for: .milliseconds(150))
            }
        }
        #endif
    }

    #if canImport(WatchConnectivity)
    private static func sendEncodedPayload(_ data: Data, via session: WCSession) {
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
