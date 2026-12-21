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
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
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
            return lang.t("Request failed on Antigravity \(ver)", "在 Antigravity \(ver) 上请求失败")
        case .verifyBothSides(_, _):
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
            return lang.t("\(names) needs \(assessment.range.maxVerifiedDesktopVersion) or later", "\(names) 需要桌面端 \(assessment.range.maxVerifiedDesktopVersion) 或更高版本")
        case .requireDesktopUpgrade(_, let minReq):
            if let err = assessment.activeProtocolError {
                return err
            }
            return lang.t("Chat still works, or update PC to \(minReq)+ for full compatibility.", "仍可继续使用，建议将电脑端升级至 \(minReq)+。")
        case .recommendMobileUpgrade(_, _, let err):
            return err ?? lang.t("Update PocketIon to match your newer desktop version.", "请更新手机端 PocketIon 以匹配新版桌面端。")
        case .verifyBothSides(_, let err):
            return err
        case .compatible:
            return nil
        }
    }
}

/// Compact "How to update" / "Versions" sheet matching UE `v2-ds-compat` (`A · How to update`).
struct DesktopCompatUpdateGuideSheet: View {
    let assessment: DesktopCompatibilityAssessment
    let hostName: String
    let appVersion: String
    let lang: AppLanguage
    let onRetryCheck: () -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var copiedSteps = false

    private var resolvedHost: String {
        hostName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "MacBook Pro" : hostName
    }

    private var updateSteps: [String] {
        [
            lang.t("On \(resolvedHost), open Antigravity.", "在 \(resolvedHost) 上打开 Antigravity。"),
            lang.t("Antigravity menu › Check for Updates…", "点击菜单栏 Antigravity › 检查更新…"),
            lang.t("Restart Antigravity when it asks. PocketIon reconnects by itself.", "按提示重启 Antigravity，PocketIon 会自动重连。")
        ]
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(alignment: .top, spacing: 12) {
                Text(sheetTitle)
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 8)
                Button {
                    dismiss()
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: 30, height: 30)
                        .background(AntigravityTheme.surfaceElevated)
                        .clipShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(lang.t("Close", "关闭"))
            }

            // Tabular version comparison box
            VStack(spacing: 0) {
                versionRow(
                    label: lang.t("\(resolvedHost) now", "\(resolvedHost) 当前版本"),
                    value: assessment.serverVersion ?? lang.t("Unknown", "未知"),
                    highlightAmber: assessment.settingsStatus == .updatePC
                )
                Divider().background(AntigravityTheme.glassHairline)
                versionRow(
                    label: lang.t("PocketIon app", "PocketIon 手机端"),
                    value: appVersion,
                    highlightAmber: false
                )
                Divider().background(AntigravityTheme.glassHairline)
                versionRow(
                    label: lang.t("Verified desktop window", "已验证桌面端范围"),
                    value: "\(assessment.range.minSupportedDesktopVersion) – \(assessment.range.maxVerifiedDesktopVersion)",
                    highlightAmber: false
                )
            }
            .background(AntigravityTheme.surfaceCard)
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
            )
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))

            if let err = assessment.activeProtocolError, !err.isEmpty {
                Text(err)
                    .font(.system(size: 12.5, design: .monospaced))
                    .foregroundStyle(Color(red: 0.94, green: 0.34, blue: 0.34))
                    .padding(10)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(Color(red: 0.94, green: 0.34, blue: 0.34).opacity(0.10))
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
            }

            // 3 numbered desktop steps
            VStack(alignment: .leading, spacing: 10) {
                ForEach(Array(updateSteps.enumerated()), id: \.offset) { idx, step in
                    HStack(alignment: .top, spacing: 10) {
                        Text("\(idx + 1)")
                            .font(.system(size: 12, weight: .bold).monospacedDigit())
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .frame(width: 22, height: 22)
                            .background(AntigravityTheme.surfaceElevated)
                            .clipShape(Circle())
                        Text(step)
                            .font(.system(size: 14))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
            }

            if case let .recommendDesktopUpgrade(_, missing) = assessment.action, !missing.isEmpty {
                VStack(alignment: .leading, spacing: 6) {
                    Text(lang.t("Turns on", "升级后解锁"))
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(missing, id: \.self) { cap in
                                Text(cap.rawValue)
                                    .font(.system(size: 12.5, weight: .medium))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 5)
                                    .background(AntigravityTheme.surfaceElevated)
                                    .clipShape(Capsule())
                            }
                        }
                    }
                }
            }

            HStack(spacing: 10) {
                Button {
                    let payload = updateSteps.enumerated().map { "\($0.offset + 1). \($0.element)" }.joined(separator: "\n")
                    UIPasteboard.general.string = payload
                    copiedSteps = true
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: copiedSteps ? "checkmark" : "doc.on.doc")
                            .font(.system(size: 13, weight: .semibold))
                        Text(copiedSteps ? lang.t("Copied", "已复制") : lang.t("Copy steps", "复制步骤"))
                            .font(.system(size: 14, weight: .semibold))
                    }
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(maxWidth: .infinity)
                    .frame(height: 44)
                    .background(AntigravityTheme.surfaceElevated)
                    .clipShape(Capsule())
                }
                .buttonStyle(.plain)

                Button {
                    onRetryCheck()
                    dismiss()
                } label: {
                    Text(lang.t("Done", "完成"))
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(Color.white)
                        .frame(maxWidth: .infinity)
                        .frame(height: 44)
                        .background(AntigravityTheme.accentPrimary)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
            }
            .padding(.top, 4)
        }
        .padding(20)
        .background(AntigravityTheme.canvasObsidian)
    }

    private var sheetTitle: String {
        switch assessment.settingsStatus {
        case .updatePC:
            return lang.t("Update Antigravity on \(resolvedHost)", "在 \(resolvedHost) 上更新 Antigravity")
        case .updateApp:
            return lang.t("Update PocketIon", "更新 PocketIon")
        case .checkVersions:
            return lang.t("Version compatibility", "版本兼容性")
        case .compatible:
            return lang.t("Versions are compatible", "版本兼容正常")
        }
    }

    private func versionRow(label: String, value: String, highlightAmber: Bool) -> some View {
        HStack {
            Text(label)
                .font(.system(size: 13.5))
                .foregroundStyle(AntigravityTheme.inkSecondary)
            Spacer()
            Text(value)
                .font(.system(size: 13.5, weight: .semibold).monospacedDigit())
                .foregroundStyle(highlightAmber ? Color(red: 0.96, green: 0.62, blue: 0.04) : AntigravityTheme.inkReading)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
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
                .padding(.horizontal, 14)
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
            .presentationDetents([.medium, .large])
            .presentationDragIndicator(.visible)
        }
    }
}
