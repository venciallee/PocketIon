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
                            .fixedSize(horizontal: false, vertical: true)
                            .monospacedDigit()
                    }

                    HStack(spacing: 12) {
                        switch assessment.action {
                        case .recommendDesktopUpgrade, .requireDesktopUpgrade:
                            Button(action: onOpenGuide) {
                                HStack(spacing: 3) {
                                    Text(lang.t("How to update", "查看更新步骤"))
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
                                Text(PocketIonWords.retry(lang))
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
                .accessibilityLabel(lang.t("Close version notice", "关闭版本提示"))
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

/// Compact "How to update" / "Versions" sheet built on `PocketIonTitledSheet`
/// (standardized 3-column header with `40×40pt` glass-nested `xmark` button, native Liquid Glass
/// sheet surface, `PocketIonSheetNestedCard`, and single primary CTA).
struct DesktopCompatUpdateGuideSheet: View {
    let assessment: DesktopCompatibilityAssessment
    let hostName: String
    let appVersion: String
    let lang: AppLanguage
    let onRetryCheck: () -> Void
    @Environment(\.dismiss) private var dismiss

    private var resolvedHost: String {
        PocketIonComputerWords.label(hostName, lang)
    }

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
        PocketIonTitledSheet(
            title: sheetTitle,
            subtitle: sheetSubtitle,
            contentHorizontalPadding: PocketIonSpacing.s16,
            contentSpacing: PocketIonSpacing.s16,
            closeAccessibilityLabel: PocketIonWords.close(lang),
            closeAccessibilityIdentifier: "btn-compat-sheet-close",
            fitsContent: true,
            onClose: { dismiss() }
        ) {
            PocketIonSheetNestedCard {
                versionRow(
                    label: PocketIonComputerWords.fill(lang.t("{name} now", "{name} 当前版本"), hostName, lang),
                    value: assessment.serverVersion ?? lang.t("Unknown", "未知"),
                    valueColor: serverVersionColor
                )
                PocketIonInsetDivider(leadingInset: PocketIonSpacing.s14)
                versionRow(
                    label: lang.t("PocketIon app", "PocketIon 手机端"),
                    value: appVersion,
                    valueColor: AntigravityTheme.inkReading
                )
                PocketIonInsetDivider(leadingInset: PocketIonSpacing.s14)
                versionRow(
                    label: lang.t("Minimum Antigravity version", "Antigravity 最低版本"),
                    value: "\(assessment.range.minSupportedDesktopVersion)+",
                    valueColor: AntigravityTheme.inkReading
                )
            }

            if let err = assessment.activeProtocolError, !err.isEmpty {
                Text(err)
                    .font(.system(size: 12.5, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.statusErrorText)
                    .padding(PocketIonSpacing.s12)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(AntigravityTheme.statusError.opacity(0.10))
                    .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.iconBadge, style: .continuous))
            }

            switch assessment.settingsStatus {
            case .compatible:
                Text(PocketIonComputerWords.fill(
                    lang.t(
                        "Antigravity on {name} meets the minimum version (\(assessment.range.minSupportedDesktopVersion) or later). No update needed.",
                        "{name} 上的 Antigravity 满足最低版本要求（\(assessment.range.minSupportedDesktopVersion) 或更高版本），无需更新。"
                    ),
                    hostName,
                    lang
                ))
                .pocketIonFont(.footnote, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, PocketIonSpacing.s4)

            case .updateApp:
                Text(latestAvailableAppVersion.map {
                    lang.t(
                        "PocketIon \($0) is available. Update from TestFlight, the App Store, or GitHub Releases to fix protocol compatibility.",
                        "PocketIon \($0) 已发布。请通过 TestFlight、App Store 或 GitHub Releases 更新，以修复协议兼容问题。"
                    )
                } ?? lang.t(
                    "Update PocketIon from TestFlight, the App Store, or GitHub Releases to fix protocol compatibility.",
                    "请通过 TestFlight、App Store 或 GitHub Releases 更新 PocketIon，以修复协议兼容问题。"
                ))
                .pocketIonFont(.footnote, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, PocketIonSpacing.s4)

            case .checkVersions where assessment.activeProtocolError != nil:
                Text(lang.t(
                    "You are on the latest PocketIon build. Try reconnecting, or copy diagnostics if this Antigravity version changed a protocol field.",
                    "当前已是最新 PocketIon 版本。请尝试重连，若新版 Antigravity 调整了协议字段，可复制诊断信息反馈。"
                ))
                .pocketIonFont(.footnote, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, PocketIonSpacing.s4)

            case .updatePC, .checkVersions:
                VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                    ForEach(Array(updateSteps.enumerated()), id: \.offset) { idx, step in
                        HStack(alignment: .top, spacing: PocketIonSpacing.s10) {
                            Text("\(idx + 1)")
                                .font(.system(size: 12, weight: .bold).monospacedDigit())
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .frame(width: 22, height: 22)
                                .pocketIonGlassNestedSurface(.sheetNestedControl, in: Circle())
                            Text(step)
                                .pocketIonFont(.subhead, maxPointSize: 17)
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s4)
            }

            if case let .recommendDesktopUpgrade(_, missing) = assessment.action, !missing.isEmpty {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
                    Text(lang.t("Turns on", "更新后可用"))
                        .pocketIonFont(.caption1, maxPointSize: 14)
                        .fontWeight(.semibold)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: PocketIonSpacing.s8) {
                            ForEach(missing, id: \.self) { cap in
                                Text(cap.title(lang))
                                    .font(.system(size: 12.5, weight: .medium))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .padding(.horizontal, PocketIonSpacing.s10)
                                    .padding(.vertical, 5)
                                    .pocketIonGlassNestedSurface(.sheetNestedControl, in: Capsule())
                            }
                        }
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s4)
            }

            PocketIonCapsuleButton(
                PocketIonWords.done(lang),
                role: .prominent,
                size: .large,
                isFullWidth: true,
                accessibilityIdentifier: "btn-compat-sheet-done"
            ) {
                onRetryCheck()
                dismiss()
            }
            .padding(.top, PocketIonSpacing.s4)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("sheet-desktop-version-compat")
    }

    private var latestAvailableAppVersion: String? {
        if case let .recommendMobileUpgrade(_, latest, _) = assessment.action {
            return latest
        }
        return nil
    }

    private var sheetTitle: String {
        switch assessment.settingsStatus {
        case .updatePC:
            return lang.t("Update Antigravity", "更新 Antigravity")
        case .updateApp:
            return lang.t("Update PocketIon", "更新 PocketIon")
        case .checkVersions:
            return lang.t("Version compatibility", "版本兼容")
        case .compatible:
            return lang.t("Versions are compatible", "版本兼容正常")
        }
    }

    private var sheetSubtitle: String? {
        switch assessment.settingsStatus {
        case .updatePC:
            return resolvedHost
        case .updateApp, .checkVersions, .compatible:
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

    private func versionRow(label: String, value: String, valueColor: Color) -> some View {
        HStack(spacing: PocketIonSpacing.s12) {
            Text(label)
                .font(.system(size: 13.5))
                .foregroundStyle(AntigravityTheme.inkSecondary)
            Spacer()
            Text(value)
                .font(.system(size: 13.5, weight: .semibold).monospacedDigit())
                .foregroundStyle(valueColor)
        }
        .padding(.horizontal, PocketIonSpacing.s14)
        .padding(.vertical, PocketIonSpacing.s12)
    }
}

/// Reusable amber pill for in-place feature rows that require a newer Desktop version (`A · In place`).
struct FeatureNeedsPCUpdatePill: View {
    let lang: AppLanguage

    var body: some View {
        Text(PocketIonWords.needsUpdate(lang))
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
