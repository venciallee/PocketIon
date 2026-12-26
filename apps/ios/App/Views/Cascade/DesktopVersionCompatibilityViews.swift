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
    let onCopyDiagnostics: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .top, spacing: 10) {
                Circle()
                    .fill(statusColor)
                    .frame(width: 8, height: 8)
                    .padding(.top, 5)

                VStack(alignment: .leading, spacing: 4) {
                    Text(headlineText)
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .monospacedDigit()

                    if let subtitle = subtitleText, !subtitle.isEmpty {
                        Text(subtitle)
                            .font(.system(size: 12.5))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(2)
                            .monospacedDigit()
                    }

                    HStack(spacing: 12) {
                        switch assessment.action {
                        case .recommendDesktopUpgrade, .requireDesktopUpgrade:
                            Button(action: onOpenGuide) {
                                HStack(spacing: 3) {
                                    Text(lang.t("How to update", "查看升级步骤"))
                                    Image(systemName: "chevron.right")
                                        .font(.system(size: 10, weight: .semibold))
                                }
                                .font(.system(size: 12.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                            }
                            .buttonStyle(.plain)
                        case .recommendMobileUpgrade:
                            Button(action: onOpenGuide) {
                                Text(lang.t("Update PocketIon ›", "更新 PocketIon ›"))
                                    .font(.system(size: 12.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.accentPrimary)
                            }
                            .buttonStyle(.plain)
                        case .verifyBothSides:
                            Button(action: onRetry) {
                                Text(lang.t("Retry", "重试"))
                                    .font(.system(size: 12.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                            }
                            .buttonStyle(.plain)
                            Button(action: onCopyDiagnostics) {
                                Text(lang.t("Copy diagnostics", "复制诊断信息"))
                                    .font(.system(size: 12.5, weight: .medium))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                            }
                            .buttonStyle(.plain)
                        case .compatible:
                            EmptyView()
                        }
                    }
                    .padding(.top, 2)
                }

                Spacer(minLength: 4)

                Button(action: onDismiss) {
                    Image(systemName: "xmark")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: 28, height: 28)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(lang.t("Dismiss version notice", "关闭版本提示"))
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 11)
        .background(AntigravityTheme.surfaceCard)
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
        .shadow(color: Color.black.opacity(0.14), radius: 10, y: 4)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("banner-desktop-version-compat")
    }

    private var statusColor: Color {
        switch assessment.action {
        case .recommendDesktopUpgrade:
            return Color(red: 0.96, green: 0.62, blue: 0.04) // Amber
        case .requireDesktopUpgrade:
            return assessment.activeProtocolError != nil
                ? Color(red: 0.94, green: 0.34, blue: 0.34) // Coral when send failed
                : Color(red: 0.96, green: 0.62, blue: 0.04) // Amber advisory
        case .recommendMobileUpgrade:
            return AntigravityTheme.accentPrimary
        case .verifyBothSides, .compatible:
            return AntigravityTheme.inkSecondary
        }
    }

    private var headlineText: String {
        let host = hostName.isEmpty ? "PC" : hostName
        switch assessment.action {
        case .recommendDesktopUpgrade(let ver, _):
            if let ver {
                return lang.t("\(host) has Antigravity \(ver)", "\(host) 当前为 Antigravity \(ver)")
            }
            return lang.t("\(host) is missing newer features", "\(host) 缺少部分新版能力")
        case .requireDesktopUpgrade(let ver, let minReq):
            if assessment.activeProtocolError != nil {
                return lang.t("Request failed · \(host) is on \(ver)", "请求失败 · \(host) 当前版本 \(ver)")
            }
            return lang.t("\(host) has Antigravity \(ver) (recommended \(minReq)+)", "\(host) 为 \(ver)（建议升级至 \(minReq)+）")
        case .recommendMobileUpgrade(let ver, _, _):
            if let ver {
                return lang.t("Request failed on Antigravity \(ver)", "在 Antigravity \(ver) 上请求失败")
            }
            return lang.t("PocketIon update available", "PocketIon 有新版本可用")
        case .verifyBothSides(let ver, _):
            if let ver {
                return lang.t("Protocol error on Antigravity \(ver)", "与 Antigravity \(ver) 通信异常")
            }
            return lang.t("Couldn't confirm Antigravity version", "无法确认桌面端版本号")
        case .compatible:
            return ""
        }
    }

    private var subtitleText: String? {
        switch assessment.action {
        case .recommendDesktopUpgrade(_, let missing):
            let names = missing.prefix(2).map(\.rawValue).joined(separator: " · ")
            if names.isEmpty {
                return lang.t("Update desktop for the newest capabilities. Chat keeps working.", "升级电脑端以解锁新功能，当前聊天与审批不受影响。")
            }
            return lang.t("\(names) requires a newer Antigravity desktop version", "\(names) 需要更新版 Antigravity 桌面端")
        case .requireDesktopUpgrade(_, let minReq):
            if let err = assessment.activeProtocolError {
                return err
            }
            return lang.t("Chat still works, or update PC to \(minReq)+ for full compatibility.", "仍可继续使用，建议将电脑端升级至 \(minReq)+。")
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
/// computer once more and closes; closing alone asks nothing.
struct DesktopCompatUpdateGuideSheet: View {
    let assessment: DesktopCompatibilityAssessment
    let hostName: String
    let appVersion: String
    let lang: AppLanguage
    let onRetryCheck: () -> Void
    @Environment(\.dismiss) private var dismiss

    private var resolvedHost: String {
        hostName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? PocketIonWords.theComputer(lang) : hostName
    }

    private var updateSteps: [String] {
        [
            lang.t("On \(resolvedHost), open Antigravity.", "在 \(resolvedHost) 上打开 Antigravity。"),
            lang.t("Antigravity menu › Check for Updates…", "点击菜单栏 Antigravity › 检查更新…"),
            lang.t("Restart Antigravity when it asks. PocketIon reconnects by itself.", "按提示重启 Antigravity，PocketIon 会自动重连。")
        ]
    }

    var body: some View {
        PocketIonModalSheet(
            .short,
            header: .title(sheetTitle, subtitle: sheetSubtitle),
            action: .init(lang.t("Check again", "重新检查")) {
                onRetryCheck()
                dismiss()
            },
            identifiers: .init(close: "btn-compat-sheet-done")
        ) {
            versions
            advice
            if case let .recommendDesktopUpgrade(_, missing) = assessment.action, !missing.isEmpty {
                PocketIonSheetSection(lang.t("Turns on", "升级后解锁")) {
                    ForEach(missing, id: \.self) { PocketIonListRow(title: $0.displayTitle, titleLines: 2, titleWeight: .regular) }
                }
            }
        }
        .accessibilityIdentifier("sheet-desktop-version-compat")
    }

    private var versions: some View {
        VStack(alignment: .leading, spacing: PocketIonPopupSpec.underTitle) {
            PocketIonSheetSection {
                versionRow(
                    lang.t("\(resolvedHost) now", "\(resolvedHost) 当前版本"),
                    value: assessment.serverVersion ?? lang.t("Unknown", "未知"),
                    color: serverVersionColor
                )
                versionRow(lang.t("PocketIon app", "PocketIon 手机端"), value: appVersion)
                versionRow(
                    lang.t("Oldest version that works", "电脑端最低版本"),
                    value: "\(assessment.range.minSupportedDesktopVersion)+"
                )
            }
            if let error = assessment.activeProtocolError, !error.isEmpty {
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
        switch assessment.settingsStatus {
        case .compatible:
            words(lang.t(
                "Antigravity on \(resolvedHost) meets the minimum requirement (\(assessment.range.minSupportedDesktopVersion)+). No update needed.",
                "\(resolvedHost) 上的 Antigravity 满足最低版本要求（\(assessment.range.minSupportedDesktopVersion)+），无需更新。"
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
                "You are on the latest PocketIon build. Try reconnecting, or copy diagnostics if the version on your computer changed a protocol field.",
                "当前已是最新 PocketIon 版本。请尝试重连，若电脑上的新版本调整了协议字段，可复制诊断信息反馈。"
            ))
        case .updatePC, .checkVersions:
            PocketIonSheetSection {
                ForEach(Array(updateSteps.enumerated()), id: \.offset) { index, step in
                    HStack(alignment: .firstTextBaseline, spacing: PocketIonSpacing.s10) {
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

    private func words(_ text: String) -> some View {
        Text(text)
            .pocketIonFont(.footnote)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, PocketIonSpec.Distance.inset)
    }

    private var latestAvailableAppVersion: String? {
        if case let .recommendMobileUpgrade(_, latest, _) = assessment.action {
            return latest
        }
        return nil
    }

    /// Short, because it shares the row with Check again. What to update stands under it.
    private var sheetTitle: String {
        switch assessment.settingsStatus {
        case .updatePC, .updateApp:
            return lang.t("Update", "更新")
        case .checkVersions, .compatible:
            return lang.t("Versions", "版本")
        }
    }

    private var sheetSubtitle: String? {
        switch assessment.settingsStatus {
        case .updatePC:
            return "Antigravity"
        case .updateApp:
            return "PocketIon"
        case .checkVersions, .compatible:
            return nil
        }
    }

    private var serverVersionColor: Color {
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

/// Reusable amber pill for in-place feature rows that require a newer Desktop version (`A · In place`).
struct FeatureNeedsPCUpdatePill: View {
    let lang: AppLanguage

    var body: some View {
        Text(lang.t("Needs PC update", "需升级电脑端"))
            .font(.system(size: 11.5, weight: .semibold))
            .foregroundStyle(Color(red: 0.96, green: 0.62, blue: 0.04))
            .padding(.horizontal, 8)
            .padding(.vertical, 4)
            .background(Color(red: 0.96, green: 0.62, blue: 0.04).opacity(0.14))
            .clipShape(Capsule())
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
                    onCopyDiagnostics: {
                        let appVer = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0"
                        let diag = "PocketIon iOS \(appVer) | Host \(store.activeHost.hostname) (\(assessment.serverVersion ?? "unknown")) | Error: \(assessment.activeProtocolError ?? "none")"
                        UIPasteboard.general.string = diag
                    },
                    onDismiss: {
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            store.dismissCurrentCompatibilityBanner()
                        }
                    }
                )
                .padding(.horizontal, PocketIonSpacing.pageMargin)
                .padding(.bottom, 6)
                .transition(
                    reduceMotion
                        ? .opacity
                        : .move(edge: .bottom).combined(with: .opacity)
                )
            }
        }
        .animation(
            AntigravityMotion.disclosure(reduceMotion: reduceMotion),
            value: shouldShow
        )
        .sheet(isPresented: $showCompatUpdateGuide) {
            let appVer = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0"
            DesktopCompatUpdateGuideSheet(
                assessment: store.desktopVersionCompatibility,
                hostName: store.activeHost.hostname,
                appVersion: appVer,
                lang: lang,
                onRetryCheck: {
                    Task { await store.refreshHostCapabilitiesFromClient() }
                }
            )
        }
    }
}
