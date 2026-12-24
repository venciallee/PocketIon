import AntigravityData
import SwiftUI

extension ApprovalCheckFailure {
    func text(_ lang: AppLanguage) -> String {
        switch self {
        case .hostUnreachable: return lang.t("Couldn't check: host unreachable", "核对失败：主机连不上")
        case .signInRequired: return lang.t("Couldn't check: sign in again", "核对失败：请重新登录")
        case .timedOut: return lang.t("Couldn't check: timed out", "核对失败：连接超时")
        case .noResult: return lang.t("Couldn't check: no answer yet", "核对失败：主机还没返回结果")
        case .other: return lang.t("Couldn't check: try again", "核对失败，请重试")
        }
    }
}

extension ApprovalCheckProgress {
    /// One line about an approval whose outcome is not known yet.
    func text(_ lang: AppLanguage) -> String {
        if isChecking { return lang.t("Checking approval…", "正在核对审批结果…") }
        return failure?.text(lang) ?? lang.t("Approval unconfirmed", "审批结果待核对")
    }
}

@MainActor
extension AntigravitySessionStore {
    /// Says that the device of this conversation cannot be reached, in the words of the header. Nil while it can.
    func connectionLostText(for summary: CascadeSummary, _ lang: AppLanguage) -> String? {
        let state = displaySyncState(for: summary)
        guard state.isConnectionLost else { return nil }
        if !isDeviceNetworkReachable { return lang.t("No Network", "无网络") }
        if isSignInNeeded(hostId: summary.originInstanceUuid) { return lang.t("Sign in needed", "需要重新登录") }
        return state == .reconnecting ? state.hostStatusText(lang) : lang.t("Host offline", "主机离线")
    }

    /// The state of the selected device in the header. An expired sign-in reads the same there and on the cards.
    func selectedHostStatusText(_ lang: AppLanguage) -> String {
        let state = displaySyncState(for: selectedHostScope)
        var hostId: String?
        if case .localHost(let id, _) = selectedHostScope { hostId = id }
        guard state == .unavailable, isSignInNeeded(hostId: hostId) else { return state.hostStatusText(lang) }
        return lang.t("Sign in needed", "需要重新登录")
    }

    /// The sign-in belongs to the relay: a computer on the local network is reached without it.
    private func isSignInNeeded(hostId: String?) -> Bool {
        (isCloudReauthRequired && activeHost.channel == .cloudRelay)
            || hostId.map { hostSyncHealthTracker.snapshot(hostId: $0).authInvalidated } == true
    }
}

/// Takes the place of Allow and Deny in the chat until the outcome of the last decision is known.
struct ApprovalCheckButton: View {
    let store: AntigravitySessionStore
    let cascadeId: String

    private var lang: AppLanguage { store.appearancePreferences.language }

    var body: some View {
        let connectionLost = store.summaries.first { $0.cascadeId == cascadeId }
            .flatMap { store.connectionLostText(for: $0, lang) }
        let progress = store.approvalCheckProgress(cascadeId)
        let isChecking = connectionLost == nil && progress.isChecking
        let canCheck = connectionLost == nil && !isChecking
        Button {
            AntigravityHaptics.selection()
            Task { await store.requestApprovalCheck(cascadeId) }
        } label: {
            HStack(spacing: PocketIonSpacing.s8) {
                if isChecking { AntigravityRunningArcIndicatorView(isAnimated: true, size: 14) }
                Text(title(connectionLost: connectionLost, progress: progress))
                    .pocketIonFont(.footnoteSemibold, maxPointSize: 18)
                    .multilineTextAlignment(.center)
                    // Without an action this is still the line that says what is going on, so it stays readable.
                    .foregroundStyle(canCheck ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkSecondary)
            }
            .frame(maxWidth: .infinity, minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedOpacity: 0.6))
        .disabled(!canCheck)
        .accessibilityIdentifier("btn-chat-check-approval")
    }

    private func title(connectionLost: String?, progress: ApprovalCheckProgress) -> String {
        if let connectionLost {
            return lang.t("\(connectionLost) · Checks again once connected", "\(connectionLost) · 恢复后自动核对")
        }
        if progress.isChecking { return progress.text(lang) }
        return progress.text(lang) + lang.t(" · Check status", " · 核对状态")
    }
}
