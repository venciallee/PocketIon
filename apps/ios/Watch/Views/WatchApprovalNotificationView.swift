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

/// Screen `W08_APPROVAL_NOTIFICATION` (Boards `147_Watch_按住批准_静止` & `148_Watch_按住批准_按住中`):
/// Watch · 按住批准. Used both as the in-app pending command approval gate and as the watchOS
/// custom Long-Look Notification view.
///
/// Above the fold matches Boards `147` & `148` 1:1 (`20×20 r6` PocketIon badge + `"PocketIon"` / `"now"`,
/// bold `#F4F5F6` prompt title, translucent `#FFFFFF 8% r10` monospace command well, centered
/// `Deny` + `On iPhone` secondary row, and `40pt` monochrome `Hold to allow` capsule with smooth
/// `0% → 100%` `#6FD8A6` emerald left-to-right progress fill and progressive haptics).
/// Scrolling down reveals progressive disclosures (`Show details`, `Reply by voice`, and low-risk
/// `Always allow` / guarded spoken `Yes / No`).
public struct WatchApprovalNotificationView: View {
    public let approval: WatchPendingApproval
    public var linkState: WatchLinkState
    public var snapshotGeneratedAt: Date?
    public var isVoiceConfirmListening: Bool
    public var voiceConfirmCountdownSeconds: Double
    public var allowsTapToApprove: Bool
    public var previewHoldProgress: Double?
    public var onAllow: @MainActor () -> Void
    public var onAlwaysAllow: (@MainActor () -> Void)?
    public var onDeny: @MainActor () -> Void
    public var onOpenOnPhone: (@MainActor () -> Void)?
    public var onReplyByVoice: @MainActor () -> Void
    public var onStartVoiceConfirm: (@MainActor () -> Void)?
    public var onCancelVoiceCountdown: (@MainActor () -> Void)?

    @Environment(\.watchOpenOnPhone) private var environmentOpenOnPhone
    @State private var isShowingDetails: Bool = false

    public init(
        approval: WatchPendingApproval,
        linkState: WatchLinkState = .ok,
        snapshotGeneratedAt: Date? = nil,
        isVoiceConfirmListening: Bool = false,
        voiceConfirmCountdownSeconds: Double = 0,
        allowsTapToApprove: Bool? = nil,
        previewHoldProgress: Double? = nil,
        onAllow: @MainActor @escaping () -> Void,
        onAlwaysAllow: (@MainActor () -> Void)? = nil,
        onDeny: @MainActor @escaping () -> Void,
        onOpenOnPhone: (@MainActor () -> Void)? = nil,
        onReplyByVoice: @MainActor @escaping () -> Void,
        onStartVoiceConfirm: (@MainActor () -> Void)? = nil,
        onCancelVoiceCountdown: (@MainActor () -> Void)? = nil
    ) {
        self.approval = approval
        self.linkState = linkState
        self.snapshotGeneratedAt = snapshotGeneratedAt
        self.isVoiceConfirmListening = isVoiceConfirmListening
        self.voiceConfirmCountdownSeconds = voiceConfirmCountdownSeconds
        self.allowsTapToApprove = allowsTapToApprove ?? Self.detectVerificationTapFallback()
        self.previewHoldProgress = previewHoldProgress ?? Self.detectPreviewHoldProgress()
        self.onAllow = onAllow
        self.onAlwaysAllow = onAlwaysAllow
        self.onDeny = onDeny
        self.onOpenOnPhone = onOpenOnPhone
        self.onReplyByVoice = onReplyByVoice
        self.onStartVoiceConfirm = onStartVoiceConfirm
        self.onCancelVoiceCountdown = onCancelVoiceCountdown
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

    private var showsAlwaysAllow: Bool {
        !linkState.isBlockedForApproval && approval.allowsAlwaysAllow && onAlwaysAllow != nil
    }

    private var showsVoiceConfirm: Bool {
        !linkState.isBlockedForApproval && approval.allowsVoiceConfirmation && onStartVoiceConfirm != nil
    }

    private var displayedAgeLabel: String {
        if !linkState.isOk, approval.relativeTimeLabel.lowercased() == "now", let generatedAt = snapshotGeneratedAt {
            let synthetic = WatchCompanionSnapshot(
                generatedAt: generatedAt,
                activeDeviceId: "",
                activeDeviceName: "",
                devices: [],
                sessions: []
            )
            return synthetic.cachedAgeLabel(fallbackMinutesForFixture: 12)
        }
        return approval.relativeTimeLabel
    }

    private var riskTone: WatchIconTone {
        switch approval.riskLevel {
        case .low: return .emerald
        case .standard: return .ionBlue
        case .high: return .coral
        }
    }

    public var body: some View {
        Group {
            if isShowingDetails {
                WatchApprovalDetailsSheetView(approval: approval) {
                    isShowingDetails = false
                }
            } else {
                approvalMainScrollBody
            }
        }
        .watchBackdrop()
        .ignoresSafeArea(.container, edges: [.top, .bottom])
        .toolbar(.hidden, for: .automatic)
    }

    private var approvalMainScrollBody: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: WatchSpacing.md) {
                // Primary 1:1 Above-the-Fold Frame (`147` Idle & `148` Holding)
                VStack(alignment: .leading, spacing: WatchMetrics.contentStackGap) {
                    headerRow
                        .padding(.top, WatchMetrics.topSafeInsetCompact)

                    Text(approval.promptTitle)
                        .font(WatchTypography.screenTitle)
                        .foregroundStyle(WatchTheme.v2InkPrimary)
                        .lineLimit(2)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("watch.approval.title")

                    WatchCodeWell(
                        approval.commandLine,
                        lineLimit: 3,
                        accessibilityId: "watch.approval.command"
                    )

                    if voiceConfirmCountdownSeconds > 0 {
                        voiceCountdownCancelPill
                    }

                    Spacer(minLength: WatchSpacing.xs)

                    bottomHoldDock
                        .padding(.bottom, WatchMetrics.bottomBezelInset)
                }
                .padding(.horizontal, WatchMetrics.contentHorizontalInset)
                .containerRelativeFrame(.vertical)

                // Below-the-Fold Progressive Disclosures & Tiered Controls (`WTC-09`, `WTC-17`)
                secondaryOptionsSection
                    .padding(.horizontal, WatchMetrics.contentHorizontalInset)
                    .padding(.bottom, WatchMetrics.scrollBottomClearanceList)
            }
        }
        .contentMargins(.vertical, 0, for: .scrollContent)
    }

    private var headerRow: some View {
        HStack(spacing: WatchMetrics.glassPillSpacing) {
            WatchAppIconTile(size: WatchMetrics.appIconTileSize)
            Text("PocketIon")
                .font(WatchTypography.meta)
                .foregroundStyle(WatchTheme.v2InkSecondary)
                .lineLimit(1)
            Spacer(minLength: WatchSpacing.xs)
            Text(displayedAgeLabel)
                .font(WatchTypography.meta)
                .foregroundStyle(WatchTheme.v2InkSecondary)
                .lineLimit(1)
        }
    }

    @ViewBuilder
    private var bottomHoldDock: some View {
        if linkState.isBlockedForApproval {
            WatchLockedApprovalDock(
                linkState: linkState,
                buttonTitle: "Hold to allow",
                accessibilityId: "watch.approval.allow"
            )
            .padding(.horizontal, WatchSpacing.xxs)
        } else {
            VStack(spacing: WatchMetrics.bottomActionGap) {
                HStack(spacing: WatchMetrics.secondaryActionGap) {
                    WatchSecondaryTextAction(
                        "Deny",
                        accessibilityId: "watch.approval.deny"
                    ) {
                        onDeny()
                    }

                    WatchSecondaryTextAction(
                        "On iPhone",
                        systemName: "iphone",
                        accessibilityId: "watch.approval.openOnPhone"
                    ) {
                        if let onOpenOnPhone {
                            onOpenOnPhone()
                        } else {
                            environmentOpenOnPhone?()
                        }
                    }
                }
                .frame(maxWidth: .infinity)

                WatchHoldToConfirmButton(
                    "Hold to allow",
                    systemName: "checkmark",
                    holdDuration: WatchMetrics.holdConfirmDuration,
                    isEnabled: true,
                    allowsTapCompletion: allowsTapToApprove,
                    previewProgress: previewHoldProgress,
                    accessibilityId: "watch.approval.allow",
                    onConfirm: onAllow
                )
                .padding(.horizontal, WatchSpacing.xxs)
            }
        }
    }

    private var voiceCountdownCancelPill: some View {
        Button {
            WatchHaptics.click()
            onCancelVoiceCountdown?()
        } label: {
            HStack(spacing: WatchSpacing.sm) {
                Image(systemName: "xmark.circle.fill")
                    .font(.system(size: WatchMetrics.badgeCompactIconSize, weight: .bold))
                Text(String(format: "Allowing %.1fs · Cancel", voiceConfirmCountdownSeconds))
                    .font(WatchTypography.metaCompact)
                    .fontWeight(.semibold)
                    .lineLimit(1)
            }
            .foregroundStyle(WatchTheme.slotCoralGlyph)
            .frame(maxWidth: .infinity)
            .frame(height: WatchMetrics.compactCTAHeight)
            .background(
                Capsule()
                    .fill(WatchIconTone.coral.pillFillColor)
                    .overlay(
                        Capsule()
                            .strokeBorder(WatchIconTone.coral.badgeBorderColor, lineWidth: 1)
                    )
            )
        }
        .buttonStyle(WatchTactileButtonStyle())
        .accessibilityIdentifier("watch.approval.voiceCancelCountdown")
    }

    private var secondaryOptionsSection: some View {
        VStack(alignment: .leading, spacing: WatchMetrics.listStackGap) {
            Button {
                WatchHaptics.click()
                isShowingDetails = true
            } label: {
                WatchPlatterCard(
                    cornerRadius: WatchMetrics.contentCardCornerRadius,
                    horizontalPadding: WatchMetrics.sessionRowHorizontalPadding,
                    verticalPadding: WatchMetrics.sessionRowVerticalPadding
                ) {
                    HStack(spacing: WatchMetrics.compactRowGap) {
                        Text("Show details")
                            .font(WatchTypography.secondaryAction)
                            .foregroundStyle(WatchTheme.v2InkPrimary)
                            .lineLimit(1)
                        Spacer(minLength: WatchSpacing.xs)
                        if approval.riskLevel == .low || approval.riskLevel == .high {
                            WatchStatusPill(
                                approval.riskLevel.badgeTitle,
                                tone: riskTone
                            )
                        }
                        Image(systemName: "chevron.right")
                            .font(.system(size: WatchMetrics.trailingChevronSize, weight: .semibold))
                            .foregroundStyle(WatchTheme.v2InkSecondary)
                    }
                }
            }
            .buttonStyle(WatchTactileButtonStyle())
            .accessibilityIdentifier("watch.approval.showDetails")

            if showsAlwaysAllow, let onAlwaysAllow {
                Button {
                    WatchHaptics.click()
                    onAlwaysAllow()
                } label: {
                    WatchPlatterCard(
                        cornerRadius: WatchMetrics.contentCardCornerRadius,
                        fill: WatchIconTone.emerald.pillFillColor,
                        horizontalPadding: WatchMetrics.sessionRowHorizontalPadding,
                        verticalPadding: WatchMetrics.sessionRowVerticalPadding
                    ) {
                        HStack(spacing: WatchMetrics.compactRowGap) {
                            Image(systemName: "checkmark.shield")
                                .font(.system(size: WatchMetrics.badgeCompactIconSize, weight: .semibold))
                                .foregroundStyle(WatchIconTone.emerald.glyphColor)
                            Text("Always allow")
                                .font(WatchTypography.secondaryAction)
                                .foregroundStyle(WatchIconTone.emerald.glyphColor)
                                .lineLimit(1)
                            Spacer(minLength: 0)
                        }
                    }
                }
                .buttonStyle(WatchTactileButtonStyle())
                .accessibilityIdentifier("watch.approval.alwaysAllow")
            }

            if showsVoiceConfirm, let onStartVoiceConfirm {
                Button {
                    WatchHaptics.click()
                    onStartVoiceConfirm()
                } label: {
                    WatchPlatterCard(
                        cornerRadius: WatchMetrics.contentCardCornerRadius,
                        fill: isVoiceConfirmListening ? WatchTheme.v2InkPrimary : WatchIconTone.ionBlue.pillFillColor,
                        horizontalPadding: WatchMetrics.sessionRowHorizontalPadding,
                        verticalPadding: WatchMetrics.sessionRowVerticalPadding
                    ) {
                        HStack(spacing: WatchMetrics.compactRowGap) {
                            Image(systemName: isVoiceConfirmListening ? "waveform" : "mic.fill")
                                .font(.system(size: WatchMetrics.badgeCompactIconSize, weight: .semibold))
                                .foregroundStyle(
                                    isVoiceConfirmListening
                                        ? WatchTheme.v2InkOnPrimaryCTA
                                        : WatchIconTone.ionBlue.glyphColor
                                )
                            Text(isVoiceConfirmListening ? "Listening · Yes / No" : "Say Yes / No")
                                .font(WatchTypography.secondaryAction)
                                .foregroundStyle(
                                    isVoiceConfirmListening
                                        ? WatchTheme.v2InkOnPrimaryCTA
                                        : WatchIconTone.ionBlue.glyphColor
                                )
                                .lineLimit(1)
                            Spacer(minLength: 0)
                        }
                    }
                }
                .buttonStyle(WatchTactileButtonStyle())
                .accessibilityIdentifier("watch.approval.voiceConfirm")
            }

            Button {
                WatchHaptics.click()
                onReplyByVoice()
            } label: {
                WatchPlatterCard(
                    cornerRadius: WatchMetrics.contentCardCornerRadius,
                    horizontalPadding: WatchMetrics.sessionRowHorizontalPadding,
                    verticalPadding: WatchMetrics.sessionRowVerticalPadding
                ) {
                    HStack(spacing: WatchMetrics.compactRowGap) {
                        Image(systemName: "mic")
                            .font(.system(size: WatchMetrics.badgeCompactIconSize, weight: .semibold))
                            .foregroundStyle(WatchTheme.v2InkPrimary)
                        Text("Reply by voice")
                            .font(WatchTypography.secondaryAction)
                            .foregroundStyle(WatchTheme.v2InkPrimary)
                            .lineLimit(1)
                        Spacer(minLength: 0)
                    }
                }
            }
            .buttonStyle(WatchTactileButtonStyle())
            .accessibilityIdentifier("watch.approval.replyByVoice")
        }
    }
}

/// Progressive-disclosure view presented inline from `Show details` on `W08` (works both in-app and inside
/// watchOS interactive Long-Look Notifications) showing full command, working directory, risk tier, and scope rules.
public struct WatchApprovalDetailsSheetView: View {
    public let approval: WatchPendingApproval
    public var onDismiss: () -> Void

    public init(approval: WatchPendingApproval, onDismiss: @escaping () -> Void) {
        self.approval = approval
        self.onDismiss = onDismiss
    }

    private var riskTone: WatchIconTone {
        switch approval.riskLevel {
        case .low: return .emerald
        case .standard: return .ionBlue
        case .high: return .coral
        }
    }

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: WatchMetrics.contentStackGap) {
                WatchTopChromeBar {
                    WatchGlassCircleButton(
                        systemName: "chevron.left",
                        accessibilityLabel: "Back",
                        accessibilityId: "watch.approval.detailsDone",
                        action: onDismiss
                    )
                } trailing: {
                    WatchStatusPill(
                        approval.riskLevel.badgeTitle,
                        tone: riskTone,
                        accessibilityId: "watch.approval.detailsRiskBadge"
                    )
                }

                VStack(alignment: .leading, spacing: WatchMetrics.contentStackGap) {
                    Text(approval.contextSubtitle)
                        .font(WatchTypography.metaCompact)
                        .foregroundStyle(WatchTheme.v2InkSecondary)
                        .lineLimit(1)

                    Text(approval.riskReason)
                        .font(WatchTypography.meta)
                        .foregroundStyle(WatchTheme.v2InkBody)
                        .fixedSize(horizontal: false, vertical: true)

                    VStack(alignment: .leading, spacing: WatchSpacing.xs) {
                        Text("COMMAND")
                            .font(WatchTypography.fileLetter)
                            .foregroundStyle(WatchTheme.v2InkMuted)
                        WatchCodeWell(approval.commandLine, lineLimit: nil)
                    }

                    if let cwd = approval.workingDirectory, !cwd.isEmpty {
                        VStack(alignment: .leading, spacing: WatchSpacing.xs) {
                            Text("DIRECTORY")
                                .font(WatchTypography.fileLetter)
                                .foregroundStyle(WatchTheme.v2InkMuted)
                            WatchCodeWell(cwd, lineLimit: nil, accessibilityId: "watch.approval.detailsCwd")
                        }
                    }

                    if let detail = approval.detailSummary, !detail.isEmpty {
                        Text(detail)
                            .font(WatchTypography.meta)
                            .foregroundStyle(WatchTheme.v2InkBody)
                            .fixedSize(horizontal: false, vertical: true)
                    }

                    Text(
                        approval.allowsAlwaysAllow
                            ? "Always allow applies to this safe command across your paired workspace."
                            : "Requires wrist-unlocked hold or Double Tap. Voice auto-approval is disabled for this risk level."
                    )
                    .font(WatchTypography.metaCompact)
                    .foregroundStyle(WatchTheme.v2InkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
                }
                .padding(.horizontal, WatchMetrics.contentHorizontalInset)
                .padding(.bottom, WatchMetrics.scrollBottomClearanceList)
            }
        }
        .contentMargins(.vertical, 0, for: .scrollContent)
        .watchBackdrop()
        .ignoresSafeArea(.container, edges: [.top, .bottom])
        .toolbar(.hidden, for: .automatic)
        // Without `.contain` the sheet id overrides Done, the risk badge and cwd for VoiceOver.
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("watch.approval.detailsSheet")
    }
}

#if os(watchOS)
/// Outcome shown inside the Watch Long-Look notification scene right after the user acts,
/// preventing duplicate submissions and mirroring Dynamic Island's instant confirmation feedback.
public enum WatchApprovalResolutionOutcome: String, Sendable, Equatable {
    case allowed
    case alwaysAllowed
    case denied
    case replied
    case handedOffToPhone
}

/// Observable UI state backing the interactive Long-Look notification scene (`W08`).
@MainActor
@Observable
public final class WatchApprovalNotificationState {
    public var approval: WatchPendingApproval
    public var linkState: WatchLinkState = .ok
    public var isReplyingByVoice: Bool = false
    public var replyText: String = ""
    public var statusMessage: String? = nil
    public var isAuthorizing: Bool = false
    public var resolvedOutcome: WatchApprovalResolutionOutcome? = nil

    public init(approval: WatchPendingApproval = WatchVerificationFixtures.makePendingApproval()) {
        self.approval = approval
    }
}

/// Interactive SwiftUI root hosted by `WatchApprovalNotificationController`, supporting `Hold to allow`,
/// `Deny`, `On iPhone`, low-risk `Always allow`, `Show details`, and inline watchOS dictation/Scribble
/// `Reply by voice` without leaving the notification scene.
public struct WatchApprovalNotificationSceneView: View {
    @Bindable public var state: WatchApprovalNotificationState
    public var onAllow: @MainActor () -> Void
    public var onAlwaysAllow: (@MainActor () -> Void)?
    public var onDeny: @MainActor () -> Void
    public var onOpenOnPhone: @MainActor () -> Void
    public var onSendVoiceReply: @MainActor (String) -> Void

    public init(
        state: WatchApprovalNotificationState,
        onAllow: @MainActor @escaping () -> Void,
        onAlwaysAllow: (@MainActor () -> Void)? = nil,
        onDeny: @MainActor @escaping () -> Void,
        onOpenOnPhone: @MainActor @escaping () -> Void = {},
        onSendVoiceReply: @MainActor @escaping (String) -> Void
    ) {
        self.state = state
        self.onAllow = onAllow
        self.onAlwaysAllow = onAlwaysAllow
        self.onDeny = onDeny
        self.onOpenOnPhone = onOpenOnPhone
        self.onSendVoiceReply = onSendVoiceReply
    }

    public var body: some View {
        ZStack(alignment: .bottom) {
            if let outcome = state.resolvedOutcome {
                resolvedFeedbackView(outcome)
            } else if state.isReplyingByVoice {
                notificationVoiceReplyView
            } else {
                WatchApprovalNotificationView(
                    approval: state.approval,
                    linkState: state.linkState,
                    onAllow: onAllow,
                    onAlwaysAllow: state.approval.allowsAlwaysAllow ? onAlwaysAllow : nil,
                    onDeny: onDeny,
                    onOpenOnPhone: onOpenOnPhone,
                    onReplyByVoice: {
                        WatchHaptics.click()
                        state.statusMessage = nil
                        state.isReplyingByVoice = true
                    }
                )
            }

            if state.resolvedOutcome == nil, let status = state.statusMessage {
                WatchToastBanner(status)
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
        case .alwaysAllowed:
            tone = .emerald
            symbol = "checkmark.shield.fill"
            headline = isZh ? "已始终允许" : "Always allowed"
        case .denied:
            tone = .coral
            symbol = "xmark.circle.fill"
            headline = isZh ? "已拒绝此命令" : "Command denied"
        case .replied:
            tone = .ionBlue
            symbol = "paperplane.circle.fill"
            headline = isZh ? "语音回复已发送" : "Reply sent"
        case .handedOffToPhone:
            tone = .neutral
            symbol = "iphone"
            headline = isZh ? "已在 iPhone 打开" : "Opened on iPhone"
        }

        return VStack(spacing: WatchMetrics.contentStackGap) {
            Spacer(minLength: WatchSpacing.xs)
            WatchIconBadge(systemName: symbol, tone: tone, size: .standard)
            Text(headline)
                .font(WatchTypography.screenTitle)
                .foregroundStyle(tone.glyphColor)
                .multilineTextAlignment(.center)
                .lineLimit(2)
            Text(state.approval.cascadeTitle)
                .font(WatchTypography.metaCompact)
                .fontWeight(.semibold)
                .foregroundStyle(WatchTheme.v2InkPrimary)
                .lineLimit(1)
            WatchCodeWell(state.approval.commandLine, lineLimit: 2)
            Spacer(minLength: WatchSpacing.xs)
        }
        .padding(.horizontal, WatchMetrics.contentHorizontalInset)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .watchBackdrop()
        .accessibilityIdentifier("watch.approval.resolvedBanner")
    }

    private var notificationVoiceReplyView: some View {
        let trimmedReply = state.replyText.trimmingCharacters(in: .whitespacesAndNewlines)
        return VStack(alignment: .leading, spacing: WatchMetrics.contentStackGap) {
            WatchTopChromeBar(title: "Reply") {
                WatchGlassCircleButton(
                    systemName: "chevron.left",
                    accessibilityLabel: "Back",
                    accessibilityId: "watch.approval.voiceBack",
                    action: {
                        state.isReplyingByVoice = false
                    }
                )
            }

            VStack(alignment: .leading, spacing: WatchMetrics.contentStackGap) {
                Text("Reply to \(state.approval.cascadeTitle)")
                    .font(WatchTypography.voiceTargetCaption)
                    .foregroundStyle(WatchTheme.v2InkSecondary)
                    .lineLimit(1)

                TextField("Tap to dictate…", text: $state.replyText)
                    .font(WatchTypography.voiceTranscript)
                    .foregroundStyle(WatchTheme.v2InkPrimary)
                    .accessibilityIdentifier("watch.approval.voiceField")

                Spacer(minLength: WatchSpacing.xs)

                WatchPrimaryCTAButton(
                    "Send",
                    systemName: "arrow.up",
                    isEnabled: !trimmedReply.isEmpty,
                    enableDoubleTap: !trimmedReply.isEmpty,
                    accessibilityId: "watch.approval.voiceSend"
                ) {
                    onSendVoiceReply(trimmedReply)
                }
                .padding(.bottom, WatchMetrics.bottomBezelInset)
            }
            .padding(.horizontal, WatchMetrics.contentHorizontalInset)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .watchBackdrop()
        .ignoresSafeArea(.container, edges: [.top, .bottom])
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
                Self.performWristVerifiedApproval(state: state, scope: .once)
            },
            onAlwaysAllow: { [state] in
                guard state.approval.allowsAlwaysAllow else { return }
                Self.performWristVerifiedApproval(state: state, scope: .always)
            },
            onDeny: { [state] in
                guard !state.isAuthorizing, state.resolvedOutcome == nil else { return }
                let approval = state.approval
                state.isAuthorizing = true
                Task { @MainActor in
                    defer { state.isAuthorizing = false }
                    let ack = await Self.dispatchLiveApprovalCommand(
                        WatchRemoteCommand(
                            kind: .denyCommand,
                            cascadeId: approval.cascadeId,
                            stepIndex: approval.stepIndex
                        )
                    )
                    guard ack.accepted else {
                        WatchHaptics.failure()
                        state.statusMessage = ack.reason ?? "Not sent · Try again"
                        return
                    }
                    WatchHaptics.click()
                    state.statusMessage = "Denied"
                    state.resolvedOutcome = .denied
                }
            },
            onOpenOnPhone: { [state] in
                guard state.resolvedOutcome == nil else { return }
                let approval = state.approval
                WatchHaptics.click()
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
                guard state.resolvedOutcome == nil else { return }
                let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !trimmed.isEmpty else { return }
                let approval = state.approval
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
        state: WatchApprovalNotificationState,
        scope: WatchApprovalGrantScope
    ) {
        guard !state.isAuthorizing, state.resolvedOutcome == nil else { return }
        state.isAuthorizing = true
        let approval = state.approval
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
                    approvalScope: scope,
                    wristVerified: true
                )
            )
            guard ack.accepted else {
                WatchHaptics.failure()
                state.statusMessage = ack.reason ?? "Not sent · Try again"
                return
            }
            WatchHaptics.success()
            state.statusMessage = scope == .always ? "Always allowed" : "Allowed"
            state.resolvedOutcome = scope == .always ? .alwaysAllowed : .allowed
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

    /// Sends approval-class commands over live `sendMessage` with a reply handler ONLY. Never queues via `transferUserInfo`.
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
