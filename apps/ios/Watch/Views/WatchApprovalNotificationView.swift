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

private struct WatchApprovalCommandFitsKey: PreferenceKey {
    static let defaultValue: Bool = true
    static func reduce(value: inout Bool, nextValue: () -> Bool) {
        value = nextValue()
    }
}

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
    public var onReplyByVoice: @MainActor () -> Void

    @Environment(\.watchOpenOnPhone) private var environmentOpenOnPhone
    @State private var commandFitsViewport: Bool = true

    public init(
        approval: WatchPendingApproval,
        linkState: WatchLinkState = .ok,
        snapshotGeneratedAt: Date? = nil,
        allowsTapToApprove: Bool? = nil,
        previewHoldProgress: Double? = nil,
        onDismiss: (@MainActor () -> Void)? = nil,
        onAllow: @MainActor @escaping () -> Void,
        onDeny: @MainActor @escaping () -> Void,
        onOpenOnPhone: (@MainActor () -> Void)? = nil,
        onReplyByVoice: @MainActor @escaping () -> Void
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
        self.onReplyByVoice = onReplyByVoice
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

    private var questionTitle: String {
        if approval.canAllowOnWatch {
            if let host = approval.hostName?.trimmingCharacters(in: .whitespacesAndNewlines), !host.isEmpty {
                return "Run on \(host)?"
            }
            return "Run this command?"
        }
        return approval.promptTitle
    }

    /// White primary `On iPhone` pill when unlocked and `Hold to allow` is NOT offered (too long or not a command).
    private var isPhonePillPrimaryWhite: Bool {
        !linkState.isBlockedForApproval && (!approval.canAllowOnWatch || !commandFitsViewport)
    }

    private var tooLongCaption: String {
        let explicitLines = approval.commandLine
            .components(separatedBy: .newlines)
            .filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }
            .count
        let hiddenLines = explicitLines - 2
        if hiddenLines > 1 {
            return "\(hiddenLines) more lines. Too long here."
        } else if hiddenLines == 1 {
            return "1 more line. Too long here."
        }
        return "Too long here."
    }

    public var body: some View {
        WatchFrame(
            title: approval.cascadeTitle,
            scrollable: false,
            leftControl: {
                WatchGlassCircleButton(
                    systemName: "chevron.left",
                    accessibilityLabel: "Back",
                    accessibilityId: "watch.nav.back",
                    action: {
                        onDismiss?()
                    }
                )
            },
            rightControl: {
                onIPhonePill
            },
            bodyContent: {
                GeometryReader { geo in
                    ScrollView {
                        VStack(spacing: 0) {
                            approvalViewportBody
                                .frame(width: geo.size.width, height: geo.size.height, alignment: .topLeading)

                            if !linkState.isBlockedForApproval {
                                replyByVoiceFooter
                            }
                        }
                    }
                    .contentMargins(.vertical, 0, for: .scrollContent)
                }
                .clipped()
            }
        )
        .onPreferenceChange(WatchApprovalCommandFitsKey.self) { fits in
            commandFitsViewport = fits
        }
    }

    private var onIPhonePill: some View {
        Button {
            if let onOpenOnPhone {
                onOpenOnPhone()
            } else {
                environmentOpenOnPhone?()
            }
        } label: {
            HStack(spacing: WatchMetrics.pair) {
                Text("On iPhone")
                    .watchFont(.act, weight: .semibold)
                    .lineLimit(1)
                Spacer(minLength: 0)
                Image(systemName: "iphone")
                    .font(.system(size: 14, weight: .semibold))
            }
            .foregroundStyle(isPhonePillPrimaryWhite ? WatchTheme.v2InkOnPrimaryCTA : WatchTheme.ink)
            .padding(.leading, 14)
            .padding(.trailing, WatchMetrics.sibling)
            .frame(maxWidth: .infinity)
            .frame(height: WatchMetrics.control)
            .background {
                if isPhonePillPrimaryWhite {
                    Capsule().fill(WatchTheme.ink)
                } else {
                    WatchGlassCapsuleBackground()
                }
            }
        }
        .buttonStyle(WatchTactileButtonStyle())
        .accessibilityIdentifier("watch.approval.openOnPhone")
    }

    @ViewBuilder
    private var approvalViewportBody: some View {
        if linkState.isBlockedForApproval {
            lockedApprovalBody
                .preference(key: WatchApprovalCommandFitsKey.self, value: true)
        } else if !approval.canAllowOnWatch {
            nonCommandApprovalBody
                .preference(key: WatchApprovalCommandFitsKey.self, value: false)
        } else {
            ViewThatFits(in: .vertical) {
                wholeCommandFitsBody
                    .preference(key: WatchApprovalCommandFitsKey.self, value: true)

                tooLongCommandBody
                    .preference(key: WatchApprovalCommandFitsKey.self, value: false)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
    }

    private var wholeCommandFitsBody: some View {
        VStack(alignment: .leading, spacing: 0) {
            questionText
                .padding(.horizontal, WatchMetrics.wordEdge)

            WatchCodeWell(
                approval.commandLine,
                lineLimit: nil,
                verticalPadding: 6,
                lineSpacing: 0,
                accessibilityId: "watch.approval.command"
            )
            .padding(.horizontal, WatchMetrics.shapeEdge)
            .padding(.top, WatchMetrics.sibling)

            Spacer(minLength: 4)

            HStack(spacing: WatchMetrics.sibling) {
                denyButton(fullWidth: false)

                WatchHoldToConfirmButton(
                    "Hold to allow",
                    systemName: nil,
                    holdDuration: WatchMotion.holdToAllowDuration,
                    isEnabled: true,
                    allowsTapCompletion: allowsTapToApprove,
                    previewProgress: previewHoldProgress,
                    accessibilityId: "watch.approval.allow",
                    onConfirm: onAllow
                )
            }
            .padding(.horizontal, WatchMetrics.shapeEdge)
            .padding(.bottom, WatchMetrics.shapeEdge)
        }
        .frame(maxWidth: .infinity, alignment: .topLeading)
    }

    private var tooLongCommandBody: some View {
        VStack(alignment: .leading, spacing: 0) {
            questionText
                .padding(.horizontal, WatchMetrics.wordEdge)

            WatchCodeWell(
                approval.commandLine,
                lineLimit: 2,
                verticalPadding: 6,
                lineSpacing: 0,
                accessibilityId: "watch.approval.command"
            )
            .padding(.horizontal, WatchMetrics.shapeEdge)
            .padding(.top, WatchMetrics.sibling)

            Text(tooLongCaption)
                .watchFont(.glance)
                .foregroundStyle(WatchTheme.soft)
                .lineLimit(1)
                .padding(.horizontal, WatchMetrics.wordEdge)
                .padding(.top, WatchMetrics.sibling)
                .accessibilityIdentifier("watch.approval.tooLongCaption")

            Spacer(minLength: WatchMetrics.sibling)

            denyButton(fullWidth: true)
                .padding(.horizontal, WatchMetrics.shapeEdge)
                .padding(.bottom, WatchMetrics.shapeEdge)
        }
        .frame(maxWidth: .infinity, alignment: .topLeading)
    }

    private var replyByVoiceFooter: some View {
        WatchQuietLink(
            "Reply by voice",
            systemName: "mic",
            accessibilityId: "watch.approval.replyByVoice",
            action: onReplyByVoice
        )
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, WatchMetrics.wordEdge - WatchMetrics.pair)
        .padding(.top, WatchMetrics.pair)
        .padding(.bottom, WatchMetrics.shapeEdge)
    }

    private var nonCommandApprovalBody: some View {
        VStack(alignment: .leading, spacing: 0) {
            questionText
                .padding(.horizontal, WatchMetrics.wordEdge)

            WatchCodeWell(
                approval.commandLine,
                lineLimit: 4,
                verticalPadding: 6,
                lineSpacing: 0,
                accessibilityId: "watch.approval.command"
            )
            .padding(.horizontal, WatchMetrics.shapeEdge)
            .padding(.top, WatchMetrics.sibling)

            Spacer(minLength: WatchMetrics.sibling)

            denyButton(fullWidth: true)
                .padding(.horizontal, WatchMetrics.shapeEdge)
                .padding(.bottom, WatchMetrics.shapeEdge)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    private var lockedApprovalBody: some View {
        VStack(alignment: .leading, spacing: 0) {
            questionText
                .padding(.horizontal, WatchMetrics.wordEdge)

            WatchCodeWell(
                approval.commandLine,
                lineLimit: 3,
                verticalPadding: 6,
                lineSpacing: 0,
                accessibilityId: "watch.approval.command"
            )
            .padding(.horizontal, WatchMetrics.shapeEdge)
            .padding(.top, WatchMetrics.sibling)

            Spacer(minLength: WatchMetrics.sibling)

            WatchLockedApprovalDock(
                linkState: linkState,
                buttonTitle: "Hold to allow",
                accessibilityId: "watch.approval.allow"
            )
            .padding(.horizontal, WatchMetrics.shapeEdge)
            .padding(.bottom, WatchMetrics.shapeEdge)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    private var questionText: some View {
        Text(questionTitle)
            .watchFont(.read, weight: .semibold)
            .foregroundStyle(WatchTheme.ink)
            .lineLimit(1)
            .minimumScaleFactor(0.85)
            .accessibilityIdentifier("watch.approval.title")
    }

    private func denyButton(fullWidth: Bool) -> some View {
        Button(action: onDeny) {
            Text("Deny")
                .watchFont(.act, weight: .semibold)
                .foregroundStyle(WatchTheme.ink)
                .lineLimit(1)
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
    case replied
    case handedOffToPhone
}

@MainActor
@Observable
public final class WatchApprovalNotificationState {
    public var approval: WatchPendingApproval?
    public var linkState: WatchLinkState = .ok
    public var isReplyingByVoice: Bool = false
    public var replyText: String = ""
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
    public var onSendVoiceReply: @MainActor (String) -> Void

    public init(
        state: WatchApprovalNotificationState,
        onAllow: @MainActor @escaping () -> Void,
        onDeny: @MainActor @escaping () -> Void,
        onOpenOnPhone: @MainActor @escaping () -> Void = {},
        onSendVoiceReply: @MainActor @escaping (String) -> Void
    ) {
        self.state = state
        self.onAllow = onAllow
        self.onDeny = onDeny
        self.onOpenOnPhone = onOpenOnPhone
        self.onSendVoiceReply = onSendVoiceReply
    }

    public var body: some View {
        ZStack(alignment: .bottom) {
            if let outcome = state.resolvedOutcome {
                resolvedFeedbackView(outcome)
            } else if let approval = state.approval {
                if state.isReplyingByVoice {
                    notificationVoiceReplyView(approval: approval)
                } else {
                    WatchApprovalNotificationView(
                        approval: approval,
                        linkState: state.linkState,
                        onAllow: onAllow,
                        onDeny: onDeny,
                        onOpenOnPhone: onOpenOnPhone,
                        onReplyByVoice: {
                            state.statusMessage = nil
                            state.isReplyingByVoice = true
                        }
                    )
                }
            } else {
                awaitingPayloadView
            }

            if state.resolvedOutcome == nil, let status = state.statusMessage {
                WatchToast(status)
            }
        }
        .watchBackdrop()
    }

    private func resolvedFeedbackView(_ outcome: WatchApprovalResolutionOutcome) -> some View {
        let isZh = Locale.preferredLanguages.first?.lowercased().hasPrefix("zh") == true
        let tone: WatchIconTone
        let symbol: String
        let headline: String
        switch outcome {
        case .allowed:
            tone = .emerald
            symbol = "checkmark.circle.fill"
            headline = isZh ? "已确认 · 继续执行" : "Allowed · Continuing"
        case .denied:
            tone = .coral
            symbol = "xmark.circle.fill"
            headline = isZh ? "已拒绝此命令" : "Command denied"
        case .replied:
            tone = .blue
            symbol = "paperplane.circle.fill"
            headline = isZh ? "语音回复已发送" : "Reply sent"
        case .handedOffToPhone:
            tone = .neutral
            symbol = "iphone"
            headline = isZh ? "已在 iPhone 打开" : "Opened on iPhone"
        }

        return WatchWords(spacing: WatchMetrics.sibling) {
            Spacer(minLength: WatchMetrics.pair)
            WatchMark.tile(symbol, tone: tone)
            Text(headline)
                .watchFont(.read, weight: .semibold)
                .foregroundStyle(tone.color)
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
            WatchMark.tile("bell.badge", tone: .neutral)
            Text("Approval request")
                .watchFont(.read, weight: .semibold)
                .foregroundStyle(WatchTheme.ink)
            Text("Open on iPhone to review details.")
                .watchFont(.glance)
                .foregroundStyle(WatchTheme.soft)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: WatchMetrics.pair)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .watchBackdrop()
        .accessibilityIdentifier("watch.approval.awaitingPayload")
    }

    private func notificationVoiceReplyView(approval: WatchPendingApproval) -> some View {
        let trimmedReply = state.replyText.trimmingCharacters(in: .whitespacesAndNewlines)
        return WatchFrame(
            title: "Reply",
            hasBottomDock: true,
            leftControl: {
                WatchGlassCircleButton(
                    systemName: "chevron.left",
                    accessibilityLabel: "Back",
                    accessibilityId: "watch.approval.voiceBack",
                    action: {
                        state.isReplyingByVoice = false
                    }
                )
            },
            bodyContent: {
                WatchWords(spacing: WatchMetrics.sibling) {
                    Text("Reply to \(approval.cascadeTitle)")
                        .watchFont(.glance)
                        .foregroundStyle(WatchTheme.soft)
                        .lineLimit(1)

                    TextField("Tap to dictate…", text: $state.replyText)
                        .watchFont(.read)
                        .foregroundStyle(WatchTheme.ink)
                        .accessibilityIdentifier("watch.approval.voiceField")
                }
            },
            bottomDock: {
                WatchButton(
                    "Send",
                    systemName: "arrow.up",
                    isEnabled: !trimmedReply.isEmpty,
                    enableDoubleTap: !trimmedReply.isEmpty,
                    accessibilityId: "watch.approval.voiceSend"
                ) {
                    onSendVoiceReply(trimmedReply)
                }
            }
        )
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
                        )
                    )
                    guard ack.accepted else {
                        WatchHaptics.failure()
                        state.statusMessage = ack.reason ?? "Not sent · Try again"
                        return
                    }
                    state.statusMessage = "Denied"
                    state.resolvedOutcome = .denied
                }
            },
            onOpenOnPhone: { [state] in
                guard state.resolvedOutcome == nil, let approval = state.approval else { return }
                state.statusMessage = "Opened on iPhone"
                state.resolvedOutcome = .handedOffToPhone
                Self.dispatchNotificationCommand(
                    WatchRemoteCommand(
                        kind: .openOnPhone,
                        cascadeId: approval.cascadeId,
                        handoffTarget: .chat
                    )
                )
            },
            onSendVoiceReply: { [state] text in
                guard state.resolvedOutcome == nil, let approval = state.approval else { return }
                let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !trimmed.isEmpty else { return }
                WatchHaptics.success()
                state.replyText = ""
                state.isReplyingByVoice = false
                state.statusMessage = "Sent"
                state.resolvedOutcome = .replied
                Self.dispatchNotificationCommand(
                    WatchRemoteCommand(
                        kind: .sendVoiceReply,
                        cascadeId: approval.cascadeId,
                        text: trimmed
                    )
                )
            }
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
                reason: "Approve \(approval.cascadeTitle) command"
            )
            guard verified else {
                WatchHaptics.failure()
                state.statusMessage = "Unlock Watch on wrist to approve"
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
                )
            )
            guard ack.accepted else {
                WatchHaptics.failure()
                state.statusMessage = ack.reason ?? "Not sent · Try again"
                return
            }
            WatchHaptics.success()
            state.statusMessage = "Allowed"
            state.resolvedOutcome = .allowed
        }
    }

    public override func didReceive(_ notification: UNNotification) {
        let userInfo = notification.request.content.userInfo
        if let parsed = WatchConnectivityCodec.pendingApproval(fromNotificationUserInfo: userInfo) {
            state.approval = parsed
            state.isReplyingByVoice = false
            state.replyText = ""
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
            state.linkState = WatchLinkState.resolve(
                isPhoneReachable: session.isReachable,
                phoneOnline: cachedSnap?.phoneOnline ?? true,
                hostOnline: cachedSnap?.activeDeviceOnline ?? true,
                hostName: cachedSnap?.activeDeviceName ?? "Host"
            )
        }
        #endif
    }

    private static func dispatchLiveApprovalCommand(_ command: WatchRemoteCommand) async -> WatchCommandAck {
        #if canImport(WatchConnectivity)
        guard WCSession.isSupported(),
              let data = WatchConnectivityCodec.encodeCommand(command) else {
            return WatchCommandAck(accepted: false, reason: "Needs iPhone to approve")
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
            return WatchCommandAck(accepted: false, reason: "Needs iPhone to approve")
        }
        let payload: [String: Any] = [WatchConnectivityCodec.commandKey: data]
        return await withCheckedContinuation { continuation in
            session.sendMessageNonisolated(
                payload,
                replyHandler: { reply in
                    continuation.resume(returning: WatchConnectivityCodec.decodeCommandAckPayload(reply))
                },
                errorHandler: { _ in
                    continuation.resume(returning: WatchCommandAck(accepted: false, reason: "Not sent · Try again"))
                }
            )
        }
        #else
        return WatchCommandAck(accepted: false, reason: "Needs iPhone to approve")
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
