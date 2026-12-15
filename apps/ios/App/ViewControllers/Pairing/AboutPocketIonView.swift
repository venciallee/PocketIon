import SwiftUI
import StoreKit
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Reusable PocketIon wordmark with custom geometric serif capital `I` so it stays crisp
/// and visually distinct from lowercase `l` at all sizes.
public struct PocketIonWordmarkView: View {
    public var fontSize: CGFloat
    public var weight: Font.Weight
    public var color: Color

    public init(
        fontSize: CGFloat = 22,
        weight: Font.Weight = .bold,
        color: Color = AntigravityTheme.textPrimary
    ) {
        self.fontSize = fontSize
        self.weight = weight
        self.color = color
    }

    public var body: some View {
        let stemWidth = max(6.8, fontSize * 0.46)
        let stemHeight = max(10.5, fontSize * 0.72)
        HStack(alignment: .center, spacing: 0.5) {
            Text("Pocket")
                .font(.system(size: fontSize, weight: weight))
                .foregroundStyle(color)
            Canvas { context, size in
                let barH = max(1.6, size.height * 0.145)
                let stemW = max(1.8, size.width * 0.27)
                let barW = size.width * 0.88
                let barX = (size.width - barW) / 2
                let stemX = (size.width - stemW) / 2
                let topRect = CGRect(x: barX, y: 0, width: barW, height: barH)
                let stemRect = CGRect(x: stemX, y: 0, width: stemW, height: size.height)
                let bottomRect = CGRect(x: barX, y: size.height - barH, width: barW, height: barH)
                let ink = GraphicsContext.Shading.color(color)
                context.fill(Path(roundedRect: topRect, cornerRadius: 0.6), with: ink)
                context.fill(Path(stemRect), with: ink)
                context.fill(Path(roundedRect: bottomRect, cornerRadius: 0.6), with: ink)
            }
            .frame(width: stemWidth, height: stemHeight)
            .padding(.horizontal, 0.6)
            .offset(y: 0.3)
            Text("on")
                .font(.system(size: fontSize, weight: weight))
                .foregroundStyle(color)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("PocketIon")
    }
}

/// WeChat-inspired "About PocketIon" screen (`关于 PocketIon`):
/// centered brand hero + grouped actions (Rate, Features & What's New, Check for Updates)
/// + bottom-aligned Privacy Policy, GitHub, and App Store 5.2.2 disclaimer footer.
public struct AboutPocketIonView: View {
    private enum AboutModalSheet: Identifiable {
        case updateAvailable(AppUpdateCheckResult)
        case rateFallback

        var id: String {
            switch self {
            case .updateAvailable(let res): return "update-\(res.latestVersion ?? res.currentVersion)"
            case .rateFallback: return "rate-fallback"
            }
        }
    }

    @Bindable public var store: AntigravitySessionStore
    public var onOpenFeatures: (() -> Void)?
    public var onBack: (() -> Void)?

    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @Environment(\.requestReview) private var requestReview
    @State private var isShowingFeaturesLocal: Bool = false
    @State private var activeModalSheet: AboutModalSheet? = nil
    @State private var feedbackToast: String? = nil
    @State private var feedbackToastTask: Task<Void, Never>? = nil
    @State private var didPerformManualCheck: Bool = false

    public init(
        store: AntigravitySessionStore,
        onOpenFeatures: (() -> Void)? = nil,
        onBack: (() -> Void)? = nil
    ) {
        self.store = store
        self.onOpenFeatures = onOpenFeatures
        self.onBack = onBack
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var appShortVersion: String {
        (Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String) ?? "0.0.1"
    }

    private var appBuildNumber: String {
        (Bundle.main.infoDictionary?["CFBundleVersion"] as? String) ?? "1"
    }

    private var distributionChannel: AppDistributionChannel {
        PocketIonAppMetadata.detectDistributionChannel()
    }

    public var body: some View {
        ZStack(alignment: .bottom) {
            ScrollView(.vertical, showsIndicators: false) {
                VStack(spacing: 0) {
                    brandHeroSection
                        .padding(.top, 20)
                        .padding(.bottom, 30)

                    actionsGroupCard

                    Spacer(minLength: 36)

                    complianceFooter
                        .padding(.top, 24)
                        .padding(.bottom, 16)
                }
                .padding(.horizontal, 16)
                .containerRelativeFrame(.vertical, alignment: .top) { height, _ in
                    max(height - 24, 0)
                }
            }
            .antigravitySoftTopScrollEdge()

            if let toast = feedbackToast {
                Text(toast)
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .background(
                        Capsule()
                            .fill(AntigravityTheme.surfaceElevated)
                            .overlay(
                                Capsule()
                                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                            )
                    )
                    .padding(.horizontal, 24)
                    .padding(.bottom, 22)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                    .accessibilityIdentifier("about-feedback-toast")
            }
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .safeAreaInset(edge: .top, spacing: 0) {
            AntigravityFloatingBackBar(
                backAccessibilityLabel: lang.t("Back", "返回"),
                backAccessibilityIdentifier: "btn-about-back",
                onBack: {
                    if let onBack {
                        onBack()
                    } else {
                        dismiss()
                    }
                }
            )
        }
        .toolbar(.hidden, for: .navigationBar)
        .navigationBarBackButtonHidden(true)
        .navigationDestination(isPresented: $isShowingFeaturesLocal) {
            AboutFeaturesView(
                store: store,
                onBack: { isShowingFeaturesLocal = false }
            )
        }
        .sheet(item: $activeModalSheet) { sheet in
            switch sheet {
            case .updateAvailable(let result):
                updateAvailableSheet(for: result)
                    .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)
            case .rateFallback:
                rateFallbackSheet
                    .antigravityLiquidGlassSheet(detents: [.medium], dragIndicator: .visible)
            }
        }
        .onDisappear {
            feedbackToastTask?.cancel()
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("screen-about-pocketion")
    }

    private var brandHeroSection: some View {
        VStack(spacing: 12) {
            AntigravityBrandAppIconView(size: 76, cornerRadius: 18)
                .overlay(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )

            VStack(spacing: 5) {
                PocketIonWordmarkView(fontSize: 23, weight: .bold)

                Button {
                    AntigravityHaptics.selection()
                    let fullVersion = "PocketIon v\(appShortVersion) (\(appBuildNumber))"
                    #if canImport(UIKit)
                    UIPasteboard.general.string = fullVersion
                    #endif
                    showToast(lang.t("Copied \(fullVersion)", "已复制：\(fullVersion)"))
                } label: {
                    Text("Version \(appShortVersion) (\(appBuildNumber))")
                        .font(.system(size: 14, weight: .regular, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 3)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-about-copy-version")
            }
        }
        .frame(maxWidth: .infinity)
    }

    private var actionsGroupCard: some View {
        VStack(spacing: 0) {
            aboutActionRow(
                title: lang.t("Rate PocketIon", "去评分"),
                accessibilityId: "row-about-rate"
            ) {
                chevronIcon
            } action: {
                AntigravityHaptics.selection()
                handleRateTap()
            }

            rowDivider

            aboutActionRow(
                title: lang.t("Features & What's New", "功能介绍"),
                accessibilityId: "row-about-features"
            ) {
                chevronIcon
            } action: {
                AntigravityHaptics.selection()
                if let onOpenFeatures {
                    onOpenFeatures()
                } else {
                    isShowingFeaturesLocal = true
                }
            }

            rowDivider

            aboutActionRow(
                title: lang.t("Check for Updates", "版本更新"),
                accessibilityId: "row-about-check-update"
            ) {
                updateTrailingView
            } action: {
                AntigravityHaptics.selection()
                handleUpdateCheckTap()
            }
        }
        .background(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
    }

    private var rowDivider: some View {
        Rectangle()
            .fill(AntigravityTheme.subtleDivider)
            .frame(height: 1)
            .padding(.leading, 16)
    }

    private var chevronIcon: some View {
        Image(systemName: "chevron.right")
            .font(.system(size: 13, weight: .semibold))
            .foregroundStyle(AntigravityTheme.textMuted)
    }

    @ViewBuilder
    private var updateTrailingView: some View {
        if store.isCheckingAppUpdate {
            HStack(spacing: 6) {
                ProgressView()
                    .controlSize(.small)
                    .tint(AntigravityTheme.accentPeriwinkle)
                Text(lang.t("Checking…", "检查中…"))
                    .font(.system(size: 13, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textSecondary)
            }
        } else if let result = store.latestAppUpdateResult {
            switch result.status {
            case .updateAvailable:
                HStack(spacing: 7) {
                    Text(lang.t("v\(result.latestVersion ?? "")", "新版本 v\(result.latestVersion ?? "")"))
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(Capsule().fill(AntigravityTheme.accentPeriwinkle.opacity(0.14)))
                    Circle()
                        .fill(AntigravityTheme.accentPeriwinkle)
                        .frame(width: 7, height: 7)
                    chevronIcon
                }
            case .upToDate where didPerformManualCheck:
                HStack(spacing: 6) {
                    Text(lang.t("Up to date", "已是最新版本"))
                        .font(.system(size: 13, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                    chevronIcon
                }
            case .failed where didPerformManualCheck:
                HStack(spacing: 6) {
                    Text(lang.t("Failed · Retry", "检查失败 · 重试"))
                        .font(.system(size: 13, weight: .medium))
                        .foregroundStyle(AntigravityTheme.statusError)
                    chevronIcon
                }
            default:
                chevronIcon
            }
        } else {
            chevronIcon
        }
    }

    private func aboutActionRow<Trailing: View>(
        title: String,
        accessibilityId: String,
        @ViewBuilder trailing: () -> Trailing,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Text(title)
                    .font(.system(size: 15.5, weight: .medium))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                Spacer(minLength: 8)
                trailing()
            }
            .padding(.horizontal, 16)
            .frame(minHeight: 54)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(accessibilityId)
    }

    private var complianceFooter: some View {
        VStack(spacing: 8) {
            HStack(spacing: 10) {
                if let privacyURL = URL(string: PocketIonAppMetadata.privacyPolicyURLString) {
                    Link(destination: privacyURL) {
                        Text(lang.t("Privacy Policy", "隐私政策"))
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    }
                    .accessibilityIdentifier("btn-privacy-policy")
                }

                Text("|")
                    .font(.system(size: 12))
                    .foregroundStyle(AntigravityTheme.subtleDivider)

                if let repoURL = URL(string: PocketIonAppMetadata.githubRepoURLString) {
                    Link(destination: repoURL) {
                        Text(lang.t("Open Source (MIT)", "GitHub 开源仓库"))
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    }
                    .accessibilityIdentifier("btn-github-repo")
                }
            }

            Text(lang.t(
                "PocketIon is an independent, unofficial third-party companion client and is not affiliated with, endorsed by, or sponsored by Google LLC. \"Google\" and \"Antigravity\" are trademarks of Google LLC.",
                "PocketIon 为独立第三方 Antigravity 伴侣客户端，与 Google LLC 无隶属、背书或赞助关系。“Google” 与 “Antigravity” 为 Google LLC 的商标。"
            ))
            .font(.system(size: 11.5, weight: .regular))
            .foregroundStyle(AntigravityTheme.textMuted)
            .multilineTextAlignment(.center)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, 8)

            Text(PocketIonAppMetadata.copyrightNotice)
                .font(.system(size: 11.5, weight: .regular))
                .foregroundStyle(AntigravityTheme.textMuted.opacity(0.85))
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("card-about-copyright")
    }

    private func handleRateTap() {
        let appStoreId = PocketIonAppMetadata.configuredAppStoreId()
        if let reviewURLString = PocketIonAppMetadata.appStoreReviewURLString(appStoreId: appStoreId),
           let url = URL(string: reviewURLString) {
            openURL(url)
            return
        }
        if distributionChannel == .iosAppStore {
            requestReview()
            return
        }
        activeModalSheet = .rateFallback
    }

    private func handleUpdateCheckTap() {
        if let cached = store.latestAppUpdateResult, cached.isUpdateAvailable, !store.isCheckingAppUpdate {
            activeModalSheet = .updateAvailable(cached)
            return
        }
        guard !store.isCheckingAppUpdate else { return }
        didPerformManualCheck = true
        Task {
            let result = await store.checkForAppUpdate(
                currentVersion: appShortVersion,
                channel: distributionChannel,
                iosAppStoreId: PocketIonAppMetadata.configuredAppStoreId(),
                forceRefresh: true
            )
            switch result.status {
            case .updateAvailable:
                activeModalSheet = .updateAvailable(result)
            case .upToDate:
                showToast(lang.t(
                    "PocketIon v\(result.currentVersion) is up to date",
                    "当前已是最新版本 v\(result.currentVersion)"
                ))
            case .failed:
                showToast(lang.t(
                    "Unable to check for updates. Check your connection.",
                    "检查更新失败，请检查网络连接后重试"
                ))
            }
        }
    }

    private func updateAvailableSheet(for result: AppUpdateCheckResult) -> some View {
        let targetURLString = result.downloadURL ?? result.releasePageURL ?? PocketIonAppMetadata.githubReleasesURLString
        let ctaTitle: String = {
            if result.sourceLabel == "App Store" {
                return lang.t("Update on App Store", "前往 App Store 更新")
            }
            if distributionChannel == .iosTestFlight {
                return lang.t("View Release Notes & TestFlight", "查看新版发布说明")
            }
            return lang.t("Open Release on GitHub", "前往 GitHub 查看新版")
        }()

        return ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: 16) {
                HStack(spacing: 14) {
                    AntigravityBrandAppIconView(size: 52, cornerRadius: 13)
                        .overlay(
                            RoundedRectangle(cornerRadius: 13, style: .continuous)
                                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                        )
                    VStack(alignment: .leading, spacing: 3) {
                        Text(lang.t(
                            "Update Available · v\(result.latestVersion ?? "")",
                            "发现新版本 v\(result.latestVersion ?? "")"
                        ))
                        .font(.system(size: 18, weight: .bold))
                        .foregroundStyle(AntigravityTheme.textPrimary)

                        let dateSuffix = result.releaseDate.map { " · \($0)" } ?? ""
                        Text(lang.t(
                            "Current v\(result.currentVersion)\(dateSuffix)",
                            "当前版本 v\(result.currentVersion)\(dateSuffix)"
                        ))
                        .font(.system(size: 13, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                    }
                }

                if !result.releaseHighlights.isEmpty {
                    VStack(alignment: .leading, spacing: 8) {
                        Text(lang.t("RELEASE HIGHLIGHTS", "本次更新内容"))
                            .font(.system(size: 11.5, weight: .semibold))
                            .tracking(0.6)
                            .foregroundStyle(AntigravityTheme.textMuted)

                        VStack(alignment: .leading, spacing: 6) {
                            ForEach(result.releaseHighlights, id: \.self) { item in
                                HStack(alignment: .top, spacing: 8) {
                                    Text("•")
                                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                    Text(item)
                                        .font(.system(size: 14, weight: .regular))
                                        .foregroundStyle(AntigravityTheme.textPrimary)
                                        .fixedSize(horizontal: false, vertical: true)
                                }
                            }
                        }
                        .padding(14)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(
                            RoundedRectangle(cornerRadius: 14, style: .continuous)
                                .fill(AntigravityTheme.surfaceSubtleBox)
                        )
                    }
                }

                VStack(spacing: 10) {
                    Button {
                        AntigravityHaptics.selection()
                        activeModalSheet = nil
                        if let url = URL(string: targetURLString) {
                            openURL(url)
                        }
                    } label: {
                        Text(ctaTitle)
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(.white)
                            .frame(maxWidth: .infinity, minHeight: 48)
                            .background(Capsule().fill(AntigravityTheme.accentCobaltCTA))
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-about-open-update")

                    Button {
                        activeModalSheet = nil
                    } label: {
                        Text(lang.t("Later", "暂不更新"))
                            .font(.system(size: 14.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                            .frame(maxWidth: .infinity, minHeight: 40)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-about-dismiss-update")
                }
            }
            .padding(.horizontal, 20)
            .padding(.top, 20)
            .padding(.bottom, 24)
        }
    }

    private var rateFallbackSheet: some View {
        VStack(spacing: 16) {
            AntigravityBrandAppIconView(size: 54, cornerRadius: 13)
                .overlay(
                    RoundedRectangle(cornerRadius: 13, style: .continuous)
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )

            VStack(spacing: 6) {
                Text(lang.t("Enjoying PocketIon?", "喜欢 PocketIon 吗？"))
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(AntigravityTheme.textPrimary)

                Text(lang.t(
                    "PocketIon is currently in pre-release / TestFlight. You can support the open-source project with a Star on GitHub or try the system rating prompt.",
                    "PocketIon 目前处于预览 / TestFlight 阶段。欢迎在 GitHub 点亮 Star 支持开源项目，或唤起系统内评分窗口。"
                ))
                .font(.system(size: 13.5, weight: .regular))
                .foregroundStyle(AntigravityTheme.textSecondary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
            }

            VStack(spacing: 10) {
                Button {
                    AntigravityHaptics.selection()
                    activeModalSheet = nil
                    if let url = URL(string: PocketIonAppMetadata.githubRepoURLString) {
                        openURL(url)
                    }
                } label: {
                    Label(
                        lang.t("Star PocketIon on GitHub", "前往 GitHub 点亮 Star"),
                        systemImage: "star.fill"
                    )
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(.white)
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .background(Capsule().fill(AntigravityTheme.accentCobaltCTA))
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-about-rate-github")

                Button {
                    AntigravityHaptics.selection()
                    activeModalSheet = nil
                    requestReview()
                } label: {
                    Text(lang.t("In-App Rating Prompt", "唤起系统评分"))
                        .font(.system(size: 14.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .background(
                            Capsule()
                                .fill(AntigravityTheme.accentPeriwinkle.opacity(0.12))
                        )
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-about-rate-storekit")
            }

            Spacer(minLength: 0)
        }
        .padding(.horizontal, 20)
        .padding(.top, 24)
        .padding(.bottom, 20)
    }

    private func showToast(_ message: String) {
        feedbackToastTask?.cancel()
        withAnimation(.easeOut(duration: 0.18)) {
            feedbackToast = message
        }
        feedbackToastTask = Task {
            try? await Task.sleep(nanoseconds: 2_400_000_000)
            guard !Task.isCancelled else { return }
            await MainActor.run {
                withAnimation(.easeIn(duration: 0.18)) {
                    feedbackToast = nil
                }
            }
        }
    }
}

/// Hybrid "Features & What's New" (`功能介绍`) subpage:
/// offline bundled release highlights + core capabilities overview + link to full GitHub Releases.
public struct AboutFeaturesView: View {
    @Bindable public var store: AntigravitySessionStore
    public var onBack: (() -> Void)?

    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    public init(store: AntigravitySessionStore, onBack: (() -> Void)? = nil) {
        self.store = store
        self.onBack = onBack
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    public var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: 18) {
                Text(lang.t("Features & What's New", "功能介绍"))
                    .font(.system(size: 30, weight: .bold))
                    .tracking(-0.4)
                    .foregroundStyle(AntigravityTheme.textPrimary)

                // 1. Current Version Release Highlights
                ForEach(PocketIonFeatureCatalog.latestReleases) { release in
                    VStack(alignment: .leading, spacing: 10) {
                        HStack(alignment: .firstTextBaseline) {
                            Text(release.localizedTitle(for: lang))
                                .font(.system(size: 16, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.textPrimary)
                            Spacer()
                            Text(release.date)
                                .font(.system(size: 12.5, weight: .medium, design: .monospaced))
                                .foregroundStyle(AntigravityTheme.textMuted)
                        }

                        VStack(alignment: .leading, spacing: 7) {
                            ForEach(release.localizedHighlights(for: lang), id: \.self) { bullet in
                                HStack(alignment: .top, spacing: 8) {
                                    Text("•")
                                        .font(.system(size: 14, weight: .bold))
                                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                    Text(bullet)
                                        .font(.system(size: 14, weight: .regular))
                                        .foregroundStyle(AntigravityTheme.textSecondary)
                                        .fixedSize(horizontal: false, vertical: true)
                                }
                            }
                        }
                    }
                    .padding(16)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(
                        RoundedRectangle(cornerRadius: 18, style: .continuous)
                            .fill(AntigravityTheme.surfaceCard)
                    )
                    .overlay(
                        RoundedRectangle(cornerRadius: 18, style: .continuous)
                            .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                    )
                }

                // 2. Core Capabilities Overview
                VStack(alignment: .leading, spacing: 10) {
                    Text(lang.t("KEY CAPABILITIES", "核心能力"))
                        .font(.system(size: 11.5, weight: .semibold))
                        .tracking(0.8)
                        .foregroundStyle(AntigravityTheme.textMuted)

                    VStack(spacing: 0) {
                        ForEach(Array(PocketIonFeatureCatalog.coreCapabilities.enumerated()), id: \.element.id) { index, item in
                            HStack(alignment: .top, spacing: 12) {
                                ZStack {
                                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                                        .fill(AntigravityTheme.accentPeriwinkle.opacity(0.14))
                                        .frame(width: 36, height: 36)
                                    Image(systemName: item.sfSymbol)
                                        .font(.system(size: 16, weight: .semibold))
                                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                }

                                VStack(alignment: .leading, spacing: 3) {
                                    Text(item.localizedTitle(for: lang))
                                        .font(.system(size: 15, weight: .semibold))
                                        .foregroundStyle(AntigravityTheme.textPrimary)
                                    Text(item.localizedDescription(for: lang))
                                        .font(.system(size: 13.5, weight: .regular))
                                        .foregroundStyle(AntigravityTheme.textSecondary)
                                        .fixedSize(horizontal: false, vertical: true)
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                            }
                            .padding(14)

                            if index < PocketIonFeatureCatalog.coreCapabilities.count - 1 {
                                Rectangle()
                                    .fill(AntigravityTheme.subtleDivider)
                                    .frame(height: 1)
                                    .padding(.leading, 62)
                            }
                        }
                    }
                    .background(
                        RoundedRectangle(cornerRadius: 18, style: .continuous)
                            .fill(AntigravityTheme.surfaceCard)
                    )
                    .overlay(
                        RoundedRectangle(cornerRadius: 18, style: .continuous)
                            .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                    )
                }

                // 3. Full Changelog Link
                Button {
                    AntigravityHaptics.selection()
                    if let url = URL(string: PocketIonAppMetadata.githubReleasesURLString) {
                        openURL(url)
                    }
                } label: {
                    HStack(spacing: 8) {
                        Text(lang.t("View Full Release Notes on GitHub", "在 GitHub 查看完整更新日志"))
                            .font(.system(size: 14.5, weight: .semibold))
                        Image(systemName: "arrow.up.right.square")
                            .font(.system(size: 14, weight: .semibold))
                    }
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .background(
                        RoundedRectangle(cornerRadius: 14, style: .continuous)
                            .fill(AntigravityTheme.accentPeriwinkle.opacity(0.12))
                    )
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-features-github-releases")
            }
            .padding(.horizontal, 16)
            .padding(.top, 4)
            .padding(.bottom, 28)
        }
        .antigravitySoftTopScrollEdge()
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .safeAreaInset(edge: .top, spacing: 0) {
            AntigravityFloatingBackBar(
                backAccessibilityLabel: lang.t("Back", "返回"),
                backAccessibilityIdentifier: "btn-features-back",
                onBack: {
                    if let onBack {
                        onBack()
                    } else {
                        dismiss()
                    }
                }
            )
        }
        .toolbar(.hidden, for: .navigationBar)
        .navigationBarBackButtonHidden(true)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("screen-about-features")
    }
}
