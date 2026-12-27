import AntigravityData
import SwiftUI

extension ApprovalCheckFailure {
    func text(_ lang: AppLanguage, computer: String?) -> String {
        let why: String? = switch self {
        case .hostUnreachable:
            PocketIonComputerWords.fill(lang.t("{name} can’t be reached", "连不上 {name}"), computer, lang)
        case .signInRequired: PocketIonWords.signInNeeded(lang)
        case .timedOut: lang.t("It took too long", "等待时间过长")
        case .noResult:
            PocketIonComputerWords.fill(lang.t("No answer from {name} yet", "{name} 还没有返回结果"), computer, lang)
        case .other: nil
        }
        return [PocketIonWords.couldnt(lang.t("check", "核对"), lang), why].compactMap { $0 }.joined(separator: " · ")
    }
}

extension ApprovalCheckProgress {
    /// One line about an approval whose outcome is not known yet.
    func text(_ lang: AppLanguage, computer: String?) -> String {
        if isChecking { return lang.t("Checking approval…", "正在核对审批结果…") }
        return failure?.text(lang, computer: computer) ?? lang.t("Approval unconfirmed", "审批结果待核对")
    }
}

@MainActor
extension AntigravitySessionStore {
    /// Says that the device of this conversation cannot be reached, in the words of the header. Nil while it can.
    func connectionLostText(for summary: CascadeSummary, _ lang: AppLanguage) -> String? {
        let state = displaySyncState(for: summary)
        guard state.isConnectionLost else { return nil }
        if !isDeviceNetworkReachable { return PocketIonWords.noNetwork(lang) }
        if isSignInNeeded(hostId: summary.originInstanceUuid) { return PocketIonWords.signInNeeded(lang) }
        return state == .reconnecting
            ? PocketIonWords.reconnecting(lang)
            : PocketIonComputerWords.isOffline(computerName(of: summary, lang), lang)
    }

    /// What a sentence calls the computer of a conversation in a list. The one in the cloud is called Cloud.
    func computerName(of summary: CascadeSummary, _ lang: AppLanguage) -> String {
        if summary.isCloud { return PocketIonWords.cloud(lang) }
        return resolvedHostName(forInstanceUuid: summary.originInstanceUuid, fallback: summary.originHostName)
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
                if isChecking { PocketIonRingSpinner(size: PocketIonSpec.Ring.row) }
                Text(title(connectionLost: connectionLost, progress: progress))
                    .pocketIonFont(.footnoteSemibold, maxPointSize: 18)
                    .multilineTextAlignment(.center)
                    // Without an action this is still the line that says what is going on, so it stays readable.
                    .foregroundStyle(canCheck ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkSecondary)
            }
            .frame(maxWidth: .infinity, minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .disabled(!canCheck)
        .accessibilityIdentifier("btn-chat-check-approval")
    }

    private func title(connectionLost: String?, progress: ApprovalCheckProgress) -> String {
        if let connectionLost {
            return lang.t("\(connectionLost) · Checks again once connected", "\(connectionLost) · 恢复后自动核对")
        }
        let said = progress.text(lang, computer: store.openConversationComputerName(lang))
        if progress.isChecking { return said }
        return said + lang.t(" · Check status", " · 核对状态")
    }
}
