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
        color: Color = AntigravityTheme.inkReading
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

/// "About PocketIon" screen (UE v2 Board `129` / `v2-ios-about.png`).
/// Preserves App Store Guideline 5.2.2 nominative fair-use trademark disclaimer (`card-about-copyright`),
/// open-source acknowledgements (Material Icon Theme · MIT), and shipped Features / Update / Rate flows.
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
    public var onOpenLicenses: (() -> Void)?
    public var onBack: (() -> Void)?

    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @Environment(\.requestReview) private var requestReview
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    @State private var isShowingFeaturesLocal: Bool = false
    @State private var isShowingLicensesLocal: Bool = false
    @State private var activeModalSheet: AboutModalSheet? = nil
    @State private var feedbackToast: String? = nil
    @State private var feedbackToastTask: Task<Void, Never>? = nil
    @State private var didPerformManualCheck: Bool = false

    public init(
        store: AntigravitySessionStore,
        onOpenFeatures: (() -> Void)? = nil,
        onOpenLicenses: (() -> Void)? = nil,
        onBack: (() -> Void)? = nil
    ) {
        self.store = store
        self.onOpenFeatures = onOpenFeatures
        self.onOpenLicenses = onOpenLicenses
        self.onBack = onBack
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var appShortVersion: String {
        (Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String) ?? "0.1.0"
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
                VStack(spacing: PocketIonSpacing.s14) {
                    brandHeroSection
                        .padding(.top, PocketIonSpacing.s8)
                        .padding(.bottom, PocketIonSpacing.s6)

                    // Primary v2 About Card (Board 129 1:1)
                    primaryAboutGroupCard

                    // App Store 5.2.2 Nominative Fair-Use Compliance Footer (`card-about-copyright`)
                    complianceFooter
                        .padding(.top, PocketIonSpacing.s2)

                    // Shipped Product Actions Card (Features, Check for Updates, Rate PocketIon)
                    releaseAndReviewGroupCard
                        .padding(.top, PocketIonSpacing.s4)
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.bottom, PocketIonSpacing.s28)
            }
            .antigravitySoftTopScrollEdge()

            if let toast = feedbackToast {
                Text(toast)
                    .pocketIonFont(.footnote, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.vertical, PocketIonSpacing.s10)
                    .background(
                        Capsule()
                            .fill(AntigravityTheme.surfaceElevated)
                            .overlay(
                                Capsule()
                                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                            )
                    )
                    .padding(.horizontal, PocketIonSpacing.s24)
                    .padding(.bottom, PocketIonSpacing.s20)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                    .accessibilityIdentifier("about-feedback-toast")
            }
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .safeAreaInset(edge: .top, spacing: 0) {
            aboutCenteredTopBar
        }
        .toolbar(.hidden, for: .navigationBar)
        .navigationBarBackButtonHidden(true)
        .navigationDestination(isPresented: $isShowingFeaturesLocal) {
            AboutFeaturesView(
                store: store,
                onBack: { isShowingFeaturesLocal = false }
            )
        }
        .navigationDestination(isPresented: $isShowingLicensesLocal) {
            OpenSourceLicensesView(
                store: store,
                onBack: { isShowingLicensesLocal = false }
            )
        }
        .sheet(item: $activeModalSheet) { sheet in
            switch sheet {
            case .updateAvailable(let result):
                updateAvailableSheet(for: result)
                    .pocketIonModalSheetPresentation(preset: .mediumLarge)
            case .rateFallback:
                rateFallbackSheet
                    .pocketIonModalSheetPresentation(preset: .compactLarge)
            }
        }
        .onDisappear {
            feedbackToastTask?.cancel()
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("screen-about-pocketion")
    }

    @ViewBuilder
    private var aboutCenteredTopBar: some View {
        if !duoLayout.usesVerticalSystemBar {
            ZStack {
                Text(lang.t("About", "关于"))
                    .pocketIonFont(.headline, maxPointSize: 20)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                    .padding(.horizontal, 56)
                    .accessibilityAddTraits(.isHeader)

                HStack {
                    AntigravityBackButton(
                        diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                        accessibilityLabel: lang.t("Back", "返回"),
                        accessibilityIdentifier: "btn-about-back"
                    ) {
                        if let onBack {
                            onBack()
                        } else {
                            dismiss()
                        }
                    }
                    Spacer()
                }
            }
            .padding(.horizontal, PocketIonSpacing.s12)
            .padding(.top, PocketIonSpacing.s6)
            .padding(.bottom, PocketIonSpacing.s6)
            .antigravityTopChromeBackdrop(fadeHeight: 6)
        }
    }

    private var brandHeroSection: some View {
        VStack(spacing: PocketIonSpacing.s10) {
            AntigravityBrandAppIconView(size: 72, cornerRadius: 16)

            PocketIonWordmarkView(fontSize: 22, weight: .bold)

            Button {
                AntigravityHaptics.selection()
                let fullVersion = "PocketIon v\(appShortVersion) (\(appBuildNumber))"
                #if canImport(UIKit)
                UIPasteboard.general.string = fullVersion
                #endif
                showToast(lang.t("Copied \(fullVersion)", "已复制：\(fullVersion)"))
            } label: {
                Text("Version \(appShortVersion) (\(appBuildNumber))")
                    .pocketIonFont(.chrome, maxPointSize: 17)
                    .fontWeight(.regular)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .padding(.horizontal, PocketIonSpacing.s10)
                    .padding(.vertical, PocketIonSpacing.s2)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-about-copy-version")
        }
        .frame(maxWidth: .infinity)
    }

    private var primaryAboutGroupCard: some View {
        PocketIonGroupedCard {
            Button {
                AntigravityHaptics.selection()
                if let onOpenLicenses {
                    onOpenLicenses()
                } else {
                    isShowingLicensesLocal = true
                }
            } label: {
                PocketIonListRow(
                    leading: .badge(systemName: "doc.text.fill", slot: .neutral),
                    title: lang.t("Acknowledgements", "开源许可与致谢"),
                    subtitle: PocketIonLicenseCatalog.summarySubtitle(for: .ios, lang: lang),
                    showsChevron: true
                )
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("row-about-acknowledgements")

            PocketIonInsetDivider()

            Button {
                AntigravityHaptics.selection()
                if let url = URL(string: PocketIonAppMetadata.privacyPolicyURLString) {
                    openURL(url)
                }
            } label: {
                PocketIonListRow(
                    leading: .badge(systemName: "lock.fill", slot: .neutral),
                    title: lang.t("Privacy policy", "隐私政策"),
                    showsChevron: true,
                    minHeight: PocketIonSpacing.streamCardMinHeight
                )
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-privacy-policy")

            PocketIonInsetDivider()

            Button {
                AntigravityHaptics.selection()
                if let url = URL(string: PocketIonAppMetadata.githubRepoURLString) {
                    openURL(url)
                }
            } label: {
                PocketIonListRow(
                    leading: .badge(systemName: "arrow.triangle.branch", slot: .neutral),
                    title: lang.t("Source on GitHub", "GitHub 源码仓库"),
                    subtitle: "\(PocketIonAppMetadata.githubOwner)/\(PocketIonAppMetadata.githubRepo)",
                    showsChevron: true
                )
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-github-repo")

            PocketIonInsetDivider()

            Button {
                AntigravityHaptics.selection()
                if let url = URL(string: PocketIonAppMetadata.feedbackURLString) {
                    openURL(url)
                }
            } label: {
                PocketIonListRow(
                    leading: .badge(systemName: "bell.fill", slot: .neutral),
                    title: lang.t("Send feedback", "问题反馈"),
                    showsChevron: true,
                    minHeight: PocketIonSpacing.streamCardMinHeight
                )
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("row-about-feedback")
        }
    }

    private var releaseAndReviewGroupCard: some View {
        PocketIonGroupedCard {
            Button {
                AntigravityHaptics.selection()
                if let onOpenFeatures {
                    onOpenFeatures()
                } else {
                    isShowingFeaturesLocal = true
                }
            } label: {
                PocketIonListRow(
                    leading: .badge(systemName: "sparkles", slot: .neutral),
                    title: lang.t("Features & What's New", "功能介绍"),
                    showsChevron: true,
                    minHeight: PocketIonSpacing.streamCardMinHeight
                )
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("row-about-features")

            PocketIonInsetDivider()

            Button {
                AntigravityHaptics.selection()
                handleUpdateCheckTap()
            } label: {
                PocketIonListRow(
                    leading: .badge(systemName: "arrow.down.circle.fill", slot: .neutral),
                    title: lang.t("Check for Updates", "版本更新"),
                    showsChevron: !store.isCheckingAppUpdate,
                    minHeight: PocketIonSpacing.streamCardMinHeight
                ) {
                    updateTrailingView
                }
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("row-about-check-update")

            PocketIonInsetDivider()

            Button {
                AntigravityHaptics.selection()
                handleRateTap()
            } label: {
                PocketIonListRow(
                    leading: .badge(systemName: "star.fill", slot: .neutral),
                    title: lang.t("Rate PocketIon", "去评分"),
                    showsChevron: true,
                    minHeight: PocketIonSpacing.streamCardMinHeight
                )
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("row-about-rate")
        }
    }

    @ViewBuilder
    private var updateTrailingView: some View {
        if store.isCheckingAppUpdate {
            HStack(spacing: PocketIonSpacing.s6) {
                PocketIonRingSpinner(
                    isLoading: true,
                    size: PocketIonMetrics.Progress.inlineRingSize - 2,
                    tint: AntigravityTheme.brandRingStroke
                )
                Text(lang.t("Checking…", "检查中…"))
                    .pocketIonFont(.footnote, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
        } else if let result = store.latestAppUpdateResult {
            switch result.status {
            case .updateAvailable:
                PocketIonStatusChip(
                    lang.t("v\(result.latestVersion ?? "")", "新版本 v\(result.latestVersion ?? "")"),
                    slot: .ionBlue,
                    showsDot: true
                )
            case .upToDate where didPerformManualCheck:
                Text(lang.t("Up to date", "已是最新版本"))
                    .pocketIonFont(.footnote, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            case .failed where didPerformManualCheck:
                Text(lang.t("Failed · Retry", "检查失败 · 重试"))
                    .pocketIonFont(.footnote, maxPointSize: 15)
                    .foregroundStyle(PocketIonAccentSlot.coral.textColor)
            default:
                EmptyView()
            }
        }
    }

    /// Non-negotiable App Store Guideline 5.2.2 nominative fair-use trademark compliance block (`card-about-copyright`).
    private var complianceFooter: some View {
        VStack(spacing: PocketIonSpacing.s6) {
            Text(lang.t(
                "PocketIon is an independent, unofficial third-party companion client and is not affiliated with, endorsed by, or sponsored by Google LLC. \"Google\" and \"Antigravity\" are trademarks of Google LLC.",
                "PocketIon 为独立第三方 Antigravity 伴侣客户端，与 Google LLC 无隶属、背书或赞助关系。“Google” 与 “Antigravity” 为 Google LLC 的商标。"
            ))
            .pocketIonFont(.footnote, maxPointSize: 15)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .multilineTextAlignment(.center)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, PocketIonSpacing.s4)

            Text(PocketIonAppMetadata.copyrightNotice)
                .pocketIonFont(.caption1, maxPointSize: 14)
                .foregroundStyle(AntigravityTheme.inkMuted)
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

        return PocketIonModalSheet(
            title: lang.t("Update Available", "发现新版本"),
            onClose: { activeModalSheet = nil }
        ) {
            HStack(spacing: PocketIonSpacing.s14) {
                AntigravityBrandAppIconView(size: 52, cornerRadius: 13)
                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    Text(lang.t("PocketIon v\(result.latestVersion ?? "")", "PocketIon v\(result.latestVersion ?? "")"))
                        .pocketIonFont(.headline, maxPointSize: 20)
                        .foregroundStyle(AntigravityTheme.inkReading)

                    let dateSuffix = result.releaseDate.map { " · \($0)" } ?? ""
                    Text(lang.t("Current v\(result.currentVersion)\(dateSuffix)", "当前版本 v\(result.currentVersion)\(dateSuffix)"))
                        .pocketIonFont(.footnote, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
            }

            if !result.releaseHighlights.isEmpty {
                PocketIonSectionEyebrow(lang.t("Release highlights", "本次更新内容"))
                PocketIonSheetNestedCard {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
                        ForEach(result.releaseHighlights, id: \.self) { item in
                            HStack(alignment: .top, spacing: PocketIonSpacing.s8) {
                                Text("•")
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                Text(item)
                                    .pocketIonFont(.footnote, maxPointSize: 16)
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .fixedSize(horizontal: false, vertical: true)
                            }
                        }
                    }
                    .padding(PocketIonSpacing.s14)
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
            }

            VStack(spacing: PocketIonSpacing.s10) {
                PocketIonCapsuleButton(
                    ctaTitle,
                    role: .prominent,
                    size: .large,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-about-open-update"
                ) {
                    activeModalSheet = nil
                    if let url = URL(string: targetURLString) {
                        openURL(url)
                    }
                }

                PocketIonCapsuleButton(
                    lang.t("Later", "暂不更新"),
                    role: .secondary,
                    size: .regular,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-about-dismiss-update"
                ) {
                    activeModalSheet = nil
                }
            }
        }
    }

    private var rateFallbackSheet: some View {
        PocketIonModalSheet(
            title: lang.t("Rate PocketIon", "喜欢 PocketIon 吗？"),
            onClose: { activeModalSheet = nil }
        ) {
            VStack(spacing: PocketIonSpacing.s14) {
                AntigravityBrandAppIconView(size: 56, cornerRadius: 14)

                Text(lang.t(
                    "PocketIon is currently in pre-release / TestFlight. You can support the open-source project with a Star on GitHub or try the system rating prompt.",
                    "PocketIon 目前处于预览 / TestFlight 阶段。欢迎在 GitHub 点亮 Star 支持开源项目，或唤起系统内评分窗口。"
                ))
                .pocketIonFont(.footnote, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)

                PocketIonCapsuleButton(
                    lang.t("Star PocketIon on GitHub", "前往 GitHub 点亮 Star"),
                    systemImage: "star.fill",
                    role: .prominent,
                    size: .large,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-about-rate-github"
                ) {
                    activeModalSheet = nil
                    if let url = URL(string: PocketIonAppMetadata.githubRepoURLString) {
                        openURL(url)
                    }
                }

                PocketIonCapsuleButton(
                    lang.t("In-App Rating Prompt", "唤起系统评分"),
                    role: .secondary,
                    size: .regular,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-about-rate-storekit"
                ) {
                    activeModalSheet = nil
                    requestReview()
                }
            }
        }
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

/// Hybrid "Features & What's New" (`功能介绍`) subpage upgraded to PocketIon v2 DS cards & Board 005 rows.
public struct AboutFeaturesView: View {
    @Bindable public var store: AntigravitySessionStore
    public var onBack: (() -> Void)?

    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout

    public init(store: AntigravitySessionStore, onBack: (() -> Void)? = nil) {
        self.store = store
        self.onBack = onBack
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    public var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s16) {
                ForEach(PocketIonFeatureCatalog.latestReleases) { release in
                    PocketIonGroupedCard {
                        VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                            HStack(alignment: .firstTextBaseline) {
                                Text(release.localizedTitle(for: lang))
                                    .pocketIonFont(.calloutSemibold, maxPointSize: 19)
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                Spacer()
                                Text(release.date)
                                    .pocketIonFont(.monoSmall, maxPointSize: 14)
                                    .foregroundStyle(AntigravityTheme.inkMuted)
                            }

                            VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
                                ForEach(release.localizedHighlights(for: lang), id: \.self) { bullet in
                                    HStack(alignment: .top, spacing: PocketIonSpacing.s8) {
                                        Text("•")
                                            .pocketIonFont(.footnoteSemibold, maxPointSize: 16)
                                            .foregroundStyle(AntigravityTheme.inkSecondary)
                                        Text(bullet)
                                            .pocketIonFont(.footnote, maxPointSize: 16)
                                            .foregroundStyle(AntigravityTheme.inkLabel)
                                            .fixedSize(horizontal: false, vertical: true)
                                    }
                                }
                            }
                        }
                        .padding(PocketIonSpacing.s16)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                }

                PocketIonSectionEyebrow(lang.t("Key capabilities", "核心能力"))

                PocketIonGroupedCard {
                    ForEach(Array(PocketIonFeatureCatalog.coreCapabilities.enumerated()), id: \.element.id) { index, item in
                        PocketIonListRow(
                            leading: .badge(systemName: item.sfSymbol, slot: .neutral),
                            title: item.localizedTitle(for: lang),
                            subtitle: item.localizedDescription(for: lang)
                        )
                        if index < PocketIonFeatureCatalog.coreCapabilities.count - 1 {
                            PocketIonInsetDivider()
                        }
                    }
                }

                PocketIonCapsuleButton(
                    lang.t("View Full Release Notes on GitHub", "在 GitHub 查看完整更新日志"),
                    systemImage: "arrow.up.right",
                    role: .secondary,
                    size: .regular,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-features-github-releases"
                ) {
                    if let url = URL(string: PocketIonAppMetadata.githubReleasesURLString) {
                        openURL(url)
                    }
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s4)
            .padding(.bottom, PocketIonSpacing.s28)
        }
        .antigravitySoftTopScrollEdge()
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .safeAreaInset(edge: .top, spacing: 0) {
            if !duoLayout.usesVerticalSystemBar {
                ZStack {
                    Text(lang.t("Features & What's New", "功能介绍"))
                        .pocketIonFont(.headline, maxPointSize: 20)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                        .padding(.horizontal, 56)
                        .accessibilityAddTraits(.isHeader)

                    HStack {
                        AntigravityBackButton(
                            diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                            accessibilityLabel: lang.t("Back", "返回"),
                            accessibilityIdentifier: "btn-features-back"
                        ) {
                            if let onBack {
                                onBack()
                            } else {
                                dismiss()
                            }
                        }
                        Spacer()
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s12)
                .padding(.top, PocketIonSpacing.s6)
                .padding(.bottom, PocketIonSpacing.s6)
                .antigravityTopChromeBackdrop(fadeHeight: 6)
            }
        }
        .toolbar(.hidden, for: .navigationBar)
        .navigationBarBackButtonHidden(true)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("screen-about-features")
    }
}

/// Categorized "Acknowledgements / Open-Source Licenses" (`开源许可与致谢`) subpage
/// backed by `PocketIonLicenseCatalog` with tap-to-inspect full offline license texts.
public struct OpenSourceLicensesView: View {
    @Bindable public var store: AntigravitySessionStore
    public var onBack: (() -> Void)?

    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    @State private var selectedNotice: OpenSourceLicenseNotice? = nil

    public init(store: AntigravitySessionStore, onBack: (() -> Void)? = nil) {
        self.store = store
        self.onBack = onBack
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var sections: [OpenSourceLicenseSection] {
        PocketIonLicenseCatalog.sections(for: .ios)
    }

    public var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s16) {
                Text(lang.t(
                    "PocketIon is built with the open-source projects below. Tap any item to view its copyright notice and full license text.",
                    "PocketIon 基于以下开源项目构建。点击任意条目可查看版权声明与完整许可证文本。"
                ))
                .pocketIonFont(.footnote, maxPointSize: 15)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, PocketIonSpacing.s4)

                ForEach(sections) { section in
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                        PocketIonSectionEyebrow(section.category.localizedTitle(for: lang))

                        PocketIonGroupedCard {
                            ForEach(Array(section.notices.enumerated()), id: \.element.id) { index, notice in
                                Button {
                                    AntigravityHaptics.selection()
                                    selectedNotice = notice
                                } label: {
                                    PocketIonListRow(
                                        leading: .badge(systemName: notice.sfSymbol, slot: .neutral),
                                        title: notice.name,
                                        subtitle: notice.localizedSummary(for: lang),
                                        trailingValue: notice.licenseKind.shortLabel,
                                        showsChevron: true
                                    )
                                }
                                .buttonStyle(.plain)
                                .accessibilityIdentifier("row-license-\(notice.id)")

                                if index < section.notices.count - 1 {
                                    PocketIonInsetDivider()
                                }
                            }
                        }
                    }
                }

                PocketIonCapsuleButton(
                    lang.t("View Full NOTICE on GitHub", "在 GitHub 查看完整 NOTICE"),
                    systemImage: "arrow.up.right",
                    role: .secondary,
                    size: .regular,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-licenses-github-notice"
                ) {
                    if let url = URL(string: PocketIonAppMetadata.githubNoticeURLString) {
                        openURL(url)
                    }
                }
                .padding(.top, PocketIonSpacing.s4)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s4)
            .padding(.bottom, PocketIonSpacing.s28)
        }
        .antigravitySoftTopScrollEdge()
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .safeAreaInset(edge: .top, spacing: 0) {
            if !duoLayout.usesVerticalSystemBar {
                ZStack {
                    Text(lang.t("Acknowledgements", "开源许可与致谢"))
                        .pocketIonFont(.headline, maxPointSize: 20)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                        .padding(.horizontal, 56)
                        .accessibilityAddTraits(.isHeader)

                    HStack {
                        AntigravityBackButton(
                            diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                            accessibilityLabel: lang.t("Back", "返回"),
                            accessibilityIdentifier: "btn-licenses-back"
                        ) {
                            if let onBack {
                                onBack()
                            } else {
                                dismiss()
                            }
                        }
                        Spacer()
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s12)
                .padding(.top, PocketIonSpacing.s6)
                .padding(.bottom, PocketIonSpacing.s6)
                .antigravityTopChromeBackdrop(fadeHeight: 6)
            }
        }
        .sheet(item: $selectedNotice) { notice in
            licenseDetailSheet(for: notice)
                .pocketIonModalSheetPresentation(preset: .mediumLarge)
        }
        .toolbar(.hidden, for: .navigationBar)
        .navigationBarBackButtonHidden(true)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("screen-about-licenses")
    }

    private func licenseDetailSheet(for notice: OpenSourceLicenseNotice) -> some View {
        let metadataLine: String = {
            if let version = notice.version, !version.isEmpty {
                return "\(version) · \(notice.licenseKind.spdxId)"
            }
            return notice.licenseKind.spdxId
        }()

        return PocketIonModalSheet(
            title: notice.name,
            subtitle: metadataLine,
            onClose: { selectedNotice = nil }
        ) {
            PocketIonSheetNestedCard {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    Text(notice.localizedSummary(for: lang))
                        .pocketIonFont(.footnote, maxPointSize: 16)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .fixedSize(horizontal: false, vertical: true)

                    Text(notice.copyrightHolder)
                        .pocketIonFont(.caption1, maxPointSize: 14)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .padding(PocketIonSpacing.s14)
                .frame(maxWidth: .infinity, alignment: .leading)
            }

            if let bundled = notice.localizedBundledNotices(for: lang), !bundled.isEmpty {
                PocketIonSectionEyebrow(lang.t("Bundled sub-packages", "内置子依赖声明"))
                PocketIonSheetNestedCard {
                    Text(bundled)
                        .pocketIonFont(.footnote, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(PocketIonSpacing.s14)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
            }

            PocketIonSectionEyebrow(lang.t("License text", "许可证全文"))
            PocketIonSheetNestedCard {
                Text(notice.fullLicenseText())
                    .pocketIonFont(.monoSmall, maxPointSize: 13)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
                    .textSelection(.enabled)
                    .padding(PocketIonSpacing.s14)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }

            PocketIonCapsuleButton(
                lang.t("Open Project Website", "访问项目主页"),
                systemImage: "arrow.up.right",
                role: .secondary,
                size: .regular,
                isFullWidth: true,
                accessibilityIdentifier: "btn-license-homepage"
            ) {
                if let url = URL(string: notice.homepageURLString) {
                    openURL(url)
                }
            }
        }
    }
}
