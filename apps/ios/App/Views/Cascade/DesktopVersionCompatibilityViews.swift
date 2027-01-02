import SwiftUI
import UIKit
import AntigravityData

/// Compact, strictly non-blocking compatibility banner shown below the navigation bar
/// when PC is behind (State A/B) or when a real protocol/send error occurs (State C/D).
/// Never locks out chat, approvals, or the composer.
struct DesktopCompatBannerView: View {
    let assessment: DesktopCompatibilityAssessment
    let hostName: String
    let lang: AppLanguage
    let onOpenGuide: () -> Void
    let onRetry: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        PocketIonStatusBanner(
            title: headlineText,
            tone: tone,
            subtitle: subtitleText,
            language: lang,
            accessibilityIdentifier: "banner-desktop-version-compat",
            actionTitle: actionTitle,
            actionIdentifier: "btn-compat-banner-action",
            onAction: action,
            dismissIdentifier: "btn-compat-banner-dismiss",
            onDismiss: onDismiss,
            onOpen: opensOnWords ? onOpenGuide : nil
        )
        .monospacedDigit()
    }

    private var tone: PocketIonBannerTone {
        switch assessment.action {
        case .recommendDesktopUpgrade: return .warning
        case .requireDesktopUpgrade: return assessment.activeProtocolError != nil ? .error : .warning
        // The computer was reached, so it isn't offline, and nobody knows yet which side is too old.
        case .recommendMobileUpgrade, .verifyBothSides, .compatible: return .info
        }
    }

    private var actionTitle: String? {
        switch assessment.action {
        case .recommendDesktopUpgrade, .requireDesktopUpgrade: return lang.t("How to update", "查看更新步骤")
        case .recommendMobileUpgrade: return PocketIonWords.updatePocketIon(lang)
        case .verifyBothSides: return PocketIonWords.retry(lang)
        case .compatible: return nil
        }
    }

    private var action: (() -> Void)? {
        switch assessment.action {
        case .recommendDesktopUpgrade, .requireDesktopUpgrade, .recommendMobileUpgrade: return onOpenGuide
        case .verifyBothSides: return onRetry
        case .compatible: return nil
        }
    }

    /// Its one button is Retry. The versions and the diagnostics are in the sheet, which the button opens in the other cases.
    private var opensOnWords: Bool {
        if case .verifyBothSides = assessment.action { true } else { false }
    }

    private func named(_ sentence: String) -> String {
        PocketIonComputerWords.fill(sentence, hostName, lang)
    }

    private var headlineText: String {
        switch assessment.action {
        case .recommendDesktopUpgrade(let ver, _):
            if let ver {
                return named(lang.t("{name} has Antigravity \(ver)", "{name} 当前为 Antigravity \(ver)"))
            }
            return named(lang.t("{name} is missing newer features", "{name} 缺少部分新版能力"))
        case .requireDesktopUpgrade(let ver, let minReq):
            if assessment.activeProtocolError != nil {
                return named(lang.t("Request failed · {name} is on \(ver)", "请求失败 · {name} 当前版本 \(ver)"))
            }
            return named(lang.t(
                "{name} has Antigravity \(ver) (recommended \(minReq) or later)",
                "{name} 为 \(ver)（建议更新到 \(minReq) 或更高版本）"
            ))
        case .recommendMobileUpgrade(let ver, _, _):
            if let ver {
                return lang.t("Request failed on Antigravity \(ver)", "在 Antigravity \(ver) 上请求失败")
            }
            return lang.t("PocketIon update available", "PocketIon 有新版本可用")
        case .verifyBothSides(let ver, _):
            if let ver {
                return lang.t("Protocol error on Antigravity \(ver)", "与 Antigravity \(ver) 通信异常")
            }
            return lang.t("Couldn’t confirm the Antigravity version", "无法确认 Antigravity 版本")
        case .compatible:
            return ""
        }
    }

    private var subtitleText: String? {
        switch assessment.action {
        case .recommendDesktopUpgrade(_, let missing):
            let names = missing.prefix(2).map { $0.title(lang) }.joined(separator: " · ")
            if names.isEmpty {
                return lang.t(
                    "Update it for the newest features. Conversations keep working.",
                    "更新后可使用新功能，当前对话和审批不受影响。"
                )
            }
            return lang.t("\(names) needs a newer Antigravity", "\(names) 需要更新版本的 Antigravity")
        case .requireDesktopUpgrade(_, let minReq):
            if let err = assessment.activeProtocolError {
                return err
            }
            return lang.t(
                "Conversations still work. Update to \(minReq) or later for everything.",
                "对话仍可继续。更新到 \(minReq) 或更高版本即可使用全部功能。"
            )
        case .recommendMobileUpgrade(_, _, let err):
            return err
        case .verifyBothSides(_, let err):
            return err
        case .compatible:
            return nil
        }
    }
}

/// "How to update" and "Versions": which versions talk to each other, and what to do when they don't. Check again asks the
/// computer once more and closes; closing alone asks nothing. When nobody knows which side is too old, the diagnostics for a
/// bug report can be copied.
struct DesktopCompatUpdateGuideSheet: View {
    let assessment: DesktopCompatibilityAssessment
    let hostName: String
    let appVersion: String
    let lang: AppLanguage
    let onRetryCheck: () -> Void
    let onCopied: () -> Void
    var isUnpaired: Bool = false
    var onScanQR: (() -> Void)? = nil
    @Environment(\.dismiss) private var dismiss

    private var updateSteps: [String] {
        [
            PocketIonComputerWords.fill(
                lang.t("On {name}, open Antigravity.", "在 {name} 上打开 Antigravity。"),
                hostName,
                lang
            ),
            lang.t("Antigravity menu › Check for Updates…", "点击菜单栏 Antigravity › 检查更新…"),
            lang.t("Restart Antigravity when it asks. PocketIon reconnects by itself.", "按提示重启 Antigravity，PocketIon 会自动重连。")
        ]
    }

    var body: some View {
        PocketIonModalSheet(
            .short,
            header: .title(
                sheetTitle,
                subtitle: (!isUnpaired && assessment.settingsStatus == .updatePC) ? PocketIonComputerWords.label(hostName, lang) : nil
            ),
            action: sheetAction,
            identifiers: .init(close: "btn-compat-sheet-done")
        ) {
            versions
            advice
            if !isUnpaired, case let .recommendDesktopUpgrade(_, missing) = assessment.action, !missing.isEmpty {
                PocketIonSheetSection(lang.t("Turns on", "更新后可用")) {
                    ForEach(missing, id: \.self) { PocketIonListRow(title: $0.title(lang), titleLines: 2, titleWeight: .regular) }
                }
            }
            if !isUnpaired && assessment.settingsStatus == .checkVersions {
                PocketIonSheetSection { copyDiagnostics }
            }
        }
        .accessibilityIdentifier("sheet-desktop-version-compat")
    }

    private var sheetAction: PocketIonSheetAction? {
        if isUnpaired {
            guard let onScanQR else { return nil }
            return PocketIonSheetAction(PocketIonWords.scanQrCode(lang), systemImage: "qrcode.viewfinder") {
                onScanQR()
                dismiss()
            }
        }
        return checkAgain
    }

    private var checkAgain: PocketIonSheetAction {
        // Not in words: they would leave the title no room.
        .init(lang.t("Check again", "重新检查"), systemImage: "arrow.clockwise") {
            onRetryCheck()
            dismiss()
        }
    }

    private var versions: some View {
        VStack(alignment: .leading, spacing: PocketIonPopupSpec.underTitle) {
            PocketIonSheetSection {
                versionRow(
                    PocketIonComputerWords.fill(lang.t("{name} now", "{name} 当前版本"), isUnpaired ? nil : hostName, lang),
                    value: isUnpaired ? PocketIonWords.notConnected(lang) : (assessment.serverVersion ?? lang.t("Unknown", "未知")),
                    color: serverVersionColor
                )
                versionRow(lang.t("PocketIon app", "PocketIon 手机端"), value: appVersion)
                versionRow(
                    lang.t("Minimum Antigravity version", "Antigravity 最低版本"),
                    value: "\(assessment.range.minSupportedDesktopVersion)+"
                )
            }
            if !isUnpaired, let error = assessment.activeProtocolError, !error.isEmpty {
                Text(error)
                    .pocketIonFont(.monoRegular)
                    .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, PocketIonSpec.Distance.inset)
            }
        }
    }

    @ViewBuilder
    private var advice: some View {
        if isUnpaired {
            words(PocketIonWords.versionsNeedPairing(lang))
        } else {
            switch assessment.settingsStatus {
            case .compatible:
                words(PocketIonComputerWords.fill(
                    lang.t(
                        "Antigravity on {name} meets the minimum version (\(assessment.range.minSupportedDesktopVersion) or later). No update needed.",
                        "{name} 上的 Antigravity 满足最低版本要求（\(assessment.range.minSupportedDesktopVersion) 或更高版本），无需更新。"
                    ),
                    hostName,
                    lang
                ))
            case .updateApp:
                words(latestAvailableAppVersion.map {
                    lang.t(
                        "PocketIon \($0) is available. Update from TestFlight, the App Store, or GitHub Releases to fix protocol compatibility.",
                        "PocketIon \($0) 已发布。请通过 TestFlight、App Store 或 GitHub Releases 更新，以修复协议兼容问题。"
                    )
                } ?? lang.t(
                    "Update PocketIon from TestFlight, the App Store, or GitHub Releases to fix protocol compatibility.",
                    "请通过 TestFlight、App Store 或 GitHub Releases 更新 PocketIon，以修复协议兼容问题。"
                ))
            case .checkVersions where assessment.activeProtocolError != nil:
                words(lang.t(
                    "You are on the latest PocketIon build. Try reconnecting, or copy diagnostics if this Antigravity version changed a protocol field.",
                    "当前已是最新 PocketIon 版本。请尝试重连，若新版 Antigravity 调整了协议字段，可复制诊断信息反馈。"
                ))
            case .updatePC, .checkVersions:
                PocketIonSheetSection {
                    ForEach(Array(updateSteps.enumerated()), id: \.offset) { index, step in
                        HStack(alignment: .firstTextBaseline, spacing: PocketIonSpec.Distance.inline) {
                            Text("\(index + 1).")
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .monospacedDigit()
                            Text(step)
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .fixedSize(horizontal: false, vertical: true)
                                .frame(maxWidth: .infinity, alignment: .leading)
                        }
                        .pocketIonFont(.subhead)
                        .pocketIonSheetRow(lines: 1, hasIcon: false)
                        .accessibilityElement(children: .combine)
                    }
                }
            }
        }
    }

    private func words(_ text: String) -> some View {
        Text(text)
            .pocketIonFont(.footnote)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, PocketIonSpec.Distance.inset)
            .accessibilityIdentifier("compat-sheet-advice")
    }

    private var copyDiagnostics: some View {
        Button {
            UIPasteboard.general.string = diagnostics
            onCopied()
            // The toast that says so waits behind a sheet.
            dismiss()
        } label: {
            PocketIonListRow(title: lang.t("Copy diagnostics", "复制诊断信息"), titleWeight: .regular)
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityIdentifier("btn-compat-sheet-copy-diagnostics")
    }

    /// For a bug report, so it is English in every language.
    private var diagnostics: String {
        let host = "\(PocketIonComputerWords.label(hostName, .english)) (\(assessment.serverVersion ?? "unknown"))"
        return "PocketIon iOS \(appVersion) | Host \(host) | Error: \(assessment.activeProtocolError ?? "none")"
    }

    private var latestAvailableAppVersion: String? {
        if case let .recommendMobileUpgrade(_, latest, _) = assessment.action {
            return latest
        }
        return nil
    }

    private var sheetTitle: String {
        if isUnpaired { return PocketIonWords.versions(lang) }
        switch assessment.settingsStatus {
        case .updatePC: return "\(PocketIonWords.update(lang)) Antigravity"
        case .updateApp: return "\(PocketIonWords.update(lang)) PocketIon"
        case .checkVersions, .compatible: return PocketIonWords.versions(lang)
        }
    }

    private var serverVersionColor: Color {
        if isUnpaired {
            return AntigravityTheme.inkSecondary
        }
        switch assessment.settingsStatus {
        case .updatePC:
            return AntigravityTheme.statusWaitingText
        case .compatible:
            return AntigravityTheme.statusDoneText
        case .updateApp, .checkVersions:
            return AntigravityTheme.inkReading
        }
    }

    private func versionRow(_ label: String, value: String, color: Color = AntigravityTheme.inkReading) -> some View {
        PocketIonListRow(title: label, titleLines: 2, titleWeight: .regular) {
            Text(value)
                .pocketIonFont(.subheadSemibold)
                .monospacedDigit()
                .foregroundStyle(color)
        }
        .accessibilityElement(children: .combine)
    }
}

/// Isolated inline chat section for `DesktopCompatBannerView` + update guide sheet.
/// Scoped strictly to `CascadeChatViewController` (matching Android `CascadeChatScreen`) so
/// version compatibility advisories never float over Settings, subpages, or Home `@` mention popups.
struct ChatDesktopCompatBannerSection: View {
    let store: AntigravitySessionStore
    let lang: AppLanguage
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var showCompatUpdateGuide = false

    var body: some View {
        let shouldShow = !store.isVerificationMode && store.shouldPresentCompatibilityBanner
        let assessment = store.desktopVersionCompatibility

        Group {
            if shouldShow {
                DesktopCompatBannerView(
                    assessment: assessment,
                    hostName: store.activeHost.hostname,
                    lang: lang,
                    onOpenGuide: {
                        showCompatUpdateGuide = true
                    },
                    onRetry: {
                        Task { await store.refreshHostCapabilitiesFromClient() }
                    },
                    onDismiss: {
                        withAnimation(PocketIonRise.animation) {
                            store.dismissCurrentCompatibilityBanner()
                        }
                    }
                )
                .padding(.horizontal, PocketIonSpacing.pageMargin)
                .padding(.bottom, PocketIonSpacing.s8)
                .transition(PocketIonRise.transition(reduceMotion: reduceMotion))
            }
        }
        .animation(PocketIonRise.animation, value: shouldShow)
        .sheet(isPresented: $showCompatUpdateGuide) {
            DesktopCompatUpdateGuideSheet(
                assessment: store.desktopVersionCompatibility,
                hostName: store.activeHost.hostname,
                appVersion: Self.appVersion,
                lang: lang,
                onRetryCheck: {
                    Task { await store.refreshHostCapabilitiesFromClient() }
                },
                onCopied: { store.postActionFeedback(.copied()) }
            )
        }
    }

    private static var appVersion: String {
        Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0"
    }
}
