import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Developer Options screen unlocked via 5 rapid taps on Version in About.
///
/// Mirrors Android `DeveloperOptionsScreen` with 1:1 parity:
/// one-tap sanitized diagnostic bundle copy, cumulative session traffic, CADisplayLink jank monitor,
/// network diagnostics & Relay hop probe toggle, cache/memory footprint with safe local cache clear,
/// and a filterable protocol log viewer.
public struct DeveloperOptionsView: View {
    @Bindable public var store: AntigravitySessionStore
    public var onBack: (() -> Void)?

    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @State private var refreshTick: Int = 0
    @State private var isNetworkReportExpanded: Bool = false
    @State private var selectedFilter: DeveloperProtocolLogFilter = .all
    @State private var logSearchQuery: String = ""
    @State private var showClearCacheAlert: Bool = false
    @State private var isClearingCache: Bool = false
    @State private var projectionStats: DeveloperProjectionCacheStats = DeveloperProjectionCacheStats()

    public init(
        store: AntigravitySessionStore,
        onBack: (() -> Void)? = nil
    ) {
        self.store = store
        self.onBack = onBack
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var appVersionText: String {
        let short = (Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String) ?? "0.1.0"
        let build = (Bundle.main.infoDictionary?["CFBundleVersion"] as? String) ?? "1"
        return "\(short) (\(build))"
    }

    private var osVersionText: String {
        #if canImport(UIKit)
        return "iOS \(UIDevice.current.systemVersion)"
        #else
        return "iOS"
        #endif
    }

    private var jankMonitor: IosJankMonitor {
        IosJankMonitor.shared
    }

    public var body: some View {
        let _ = refreshTick
        let traffic = store.sessionTrafficSnapshot()
        let largeLines = store.recentLargeTransferLines()
        let cacheCounters = store.operationCacheCountersSnapshot()
        let memorySummary = jankMonitor.readMemorySummary()
        let allLogs = store.recentProtocolTraceEntries()
        let filteredLogs = DeveloperProtocolLogFilter.filter(allLogs, filter: selectedFilter, query: logSearchQuery)

        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s16) {
                PocketIonCapsuleButton(
                    lang.t("Copy sanitized diagnostic bundle", "一键复制脱敏诊断包"),
                    systemImage: "doc.on.doc",
                    role: .prominent,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-dev-copy-bundle"
                ) {
                    copyDiagnosticBundle(cacheCounters: cacheCounters, memorySummary: memorySummary)
                }
                .padding(.top, TopBarPolicy.contentTop())

                trafficSection(traffic: traffic)
                jankSection
                networkSection(largeLines: largeLines)
                cacheMemorySection(memorySummary: memorySummary, cacheCounters: cacheCounters)
                protocolLogsSection(allCount: allLogs.count, filtered: filteredLogs)
                hideDeveloperOptionsSection
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.bottom, PocketIonSpacing.s32)
        }
        .antigravitySoftTopScrollEdge()
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .safeAreaInset(edge: .top, spacing: 0) {
            developerBar
        }
        .toolbar(.hidden, for: .navigationBar)
        .navigationBarBackButtonHidden(true)
        .task {
            store.syncDeveloperOptionsStateFromEngine()
            IosJankMonitor.shared.setEnabled(store.jankMonitorEnabled)
            while !Task.isCancelled {
                projectionStats = await store.localProjectionCacheStats()
                try? await Task.sleep(for: .seconds(2))
                refreshTick += 1
            }
        }
        .alert(
            lang.t("Clear local cache?", "清空本地缓存？"),
            isPresented: $showClearCacheAlert
        ) {
            Button(PocketIonWords.cancel(lang), role: .cancel) {}
            Button(lang.t("Clear cache", "清空缓存"), role: .destructive) {
                performClearCache()
            }
        } message: {
            Text(lang.t(
                "Removes cached conversation histories and skill lists on this device. Your sign-in, paired computers, and unsent messages stay intact.",
                "将清除本机缓存的对话历史与技能列表；不会退出登录，也不会删除已配对电脑或未发送消息。"
            ))
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("screen-developer-options")
    }

    private var developerBar: some View {
        PocketIonPageBar(title: lang.t("Developer options", "开发者选项"), keepsButtonsBesideSystemBar: true) {
            AntigravityBackButton(
                diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                accessibilityLabel: PocketIonWords.back(lang),
                accessibilityIdentifier: "btn-developer-options-back"
            ) {
                if let onBack {
                    onBack()
                } else {
                    dismiss()
                }
            }
        }
    }

    private func sectionHeader(_ text: String) -> some View {
        Text(text)
            .pocketIonFont(.footnoteSemibold, maxPointSize: PocketIonRowText.subtitle)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .padding(.horizontal, PocketIonSpacing.s4)
    }

    @ViewBuilder
    private func trafficSection(traffic: DeveloperSessionTrafficSnapshot) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            sectionHeader(lang.t("Network traffic", "本次运行流量"))
            PocketIonGroupedCard {
                PocketIonListRow(
                    leading: .badge(systemName: "arrow.up.arrow.down", slot: .ionBlue),
                    title: lang.t(
                        "Total \(DeveloperByteFormatter.format(traffic.totalBytes))",
                        "总流量 \(DeveloperByteFormatter.format(traffic.totalBytes))"
                    ),
                    subtitle: lang.t(
                        "Up \(DeveloperByteFormatter.format(traffic.uploadBytes)) · Down \(DeveloperByteFormatter.format(traffic.downloadBytes)) · \(traffic.requestCount) reqs · >=1MB: \(traffic.largeTransferCount)",
                        "上行 \(DeveloperByteFormatter.format(traffic.uploadBytes)) · 下行 \(DeveloperByteFormatter.format(traffic.downloadBytes)) · \(traffic.requestCount) 次请求 · >=1MB: \(traffic.largeTransferCount)"
                    )
                ) {
                    PocketIonCapsuleButton(
                        lang.t("Reset", "清零"),
                        role: .secondary,
                        size: .compact,
                        accessibilityIdentifier: "btn-dev-reset-traffic"
                    ) {
                        store.resetSessionTrafficStats()
                        refreshTick += 1
                        store.postActionFeedback(ActionFeedback(
                            kind: .general,
                            textEn: "Traffic counters cleared",
                            textZh: "已清零本次流量统计"
                        ))
                    }
                }

                PocketIonInsetDivider()

                Text(trafficDetailLines(traffic: traffic))
                    .pocketIonFont(.monoSmall, maxPointSize: 14)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .textSelection(.enabled)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(PocketIonSpacing.s12)
            }
        }
    }

    private func trafficDetailLines(traffic: DeveloperSessionTrafficSnapshot) -> String {
        var lines: [String] = [
            lang.t(
                "Peak: up \(DeveloperByteFormatter.format(traffic.maxRequestBytes)), down \(DeveloperByteFormatter.format(traffic.maxResponseBytes))",
                "单次峰值：上行 \(DeveloperByteFormatter.format(traffic.maxRequestBytes))，下行 \(DeveloperByteFormatter.format(traffic.maxResponseBytes))"
            )
        ]
        if !traffic.byChannel.isEmpty {
            let ch = traffic.byChannel.map { "\($0.key) \(DeveloperByteFormatter.format($0.totalBytes)) (\($0.requests))" }.joined(separator: " | ")
            lines.append("Channel: \(ch)")
        }
        if !traffic.byCategory.isEmpty {
            let cat = traffic.byCategory.map { "\($0.key) \(DeveloperByteFormatter.format($0.totalBytes)) (\($0.requests))" }.joined(separator: " | ")
            lines.append("Category: \(cat)")
        }
        return lines.joined(separator: "\n")
    }

    @ViewBuilder
    private var jankSection: some View {
        let jankBinding = Binding<Bool>(
            get: { store.jankMonitorEnabled },
            set: { enabled in
                store.setJankMonitorEnabled(enabled)
                IosJankMonitor.shared.setEnabled(enabled)
            }
        )
        let pctStr = String(format: "%.1f", jankMonitor.jankPercent)
        let maxStr = String(format: "%.1f", jankMonitor.maxFrameMs)

        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            sectionHeader(lang.t("Jank & frame performance", "卡顿与帧率监控"))
            PocketIonGroupedCard {
                PocketIonListRow(
                    leading: .badge(systemName: "speedometer", slot: .neutral),
                    title: lang.t("Frame jank monitor", "帧率与卡顿监控"),
                    subtitle: store.jankMonitorEnabled
                        ? lang.t(
                            "\(jankMonitor.recentFps) FPS (\(jankMonitor.refreshRateHz)Hz) · Jank \(pctStr)% · Max \(maxStr)ms",
                            "\(jankMonitor.recentFps) FPS (\(jankMonitor.refreshRateHz)Hz) · 卡顿率 \(pctStr)% · 最大帧 \(maxStr)ms"
                        )
                        : lang.t("Paused (zero overhead when off)", "已暂停（关闭时零性能开销）")
                ) {
                    Toggle("", isOn: jankBinding)
                        .labelsHidden()
                        .accessibilityIdentifier("switch-dev-jank-monitor")
                }

                PocketIonInsetDivider()

                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    Text(jankMonitor.formatReportLines())
                        .pocketIonFont(.monoSmall, maxPointSize: 14)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .textSelection(.enabled)
                        .frame(maxWidth: .infinity, alignment: .leading)

                    HStack {
                        Spacer()
                        PocketIonCapsuleButton(
                            lang.t("Reset", "重置"),
                            role: .secondary,
                            size: .compact,
                            accessibilityIdentifier: "btn-dev-reset-jank"
                        ) {
                            jankMonitor.reset()
                            refreshTick += 1
                        }
                    }
                }
                .padding(PocketIonSpacing.s12)
            }
        }
    }

    @ViewBuilder
    private func networkSection(largeLines: [String]) -> some View {
        let probeBinding = Binding<Bool>(
            get: { store.relaySegmentProbeEnabled },
            set: { store.setDeveloperRelaySegmentProbeEnabled($0) }
        )
        let largeCount = max(0, largeLines.count - 1)

        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            sectionHeader(lang.t("Network diagnostics", "网络诊断"))
            PocketIonGroupedCard {
                PocketIonListRow(
                    leading: .badge(systemName: "network", slot: .neutral),
                    title: lang.t("Relay hop probe on slow requests", "慢请求分跳探测"),
                    subtitle: lang.t(
                        "Sends up to 3 small probes after slow/failed Relay calls",
                        "Cloud Relay 慢请求/失败后自动探测手机到中继与电脑的延迟"
                    )
                ) {
                    Toggle("", isOn: probeBinding)
                        .labelsHidden()
                        .accessibilityIdentifier("switch-dev-relay-probe")
                }

                PocketIonInsetDivider()

                Button {
                    withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                        isNetworkReportExpanded.toggle()
                    }
                } label: {
                    PocketIonListRow(
                        leading: .badge(systemName: "ladybug.fill", slot: .neutral),
                        title: lang.t("Full connection report", "完整连接与传输报告"),
                        subtitle: largeCount > 0
                            ? lang.t("\(largeCount) recent >=1MB transfer(s) · Tap to expand", "近期有 \(largeCount) 条 >=1MB 大传输 · 点击展开")
                            : lang.t("Relay timings, operation trace, delivery & timelines", "Relay 耗时、操作追踪、投递状态与启动时间线"),
                        showsChevron: !isNetworkReportExpanded
                    )
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("row-dev-full-network-report")

                if isNetworkReportExpanded {
                    PocketIonInsetDivider()
                    let report = store.connectionDiagnosticsReport()
                    Text(report.isEmpty ? lang.t("No diagnostics recorded yet", "暂无诊断记录") : report)
                        .pocketIonFont(.monoSmall, maxPointSize: 14)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .textSelection(.enabled)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(PocketIonSpacing.s12)
                }
            }
        }
    }

    @ViewBuilder
    private func cacheMemorySection(
        memorySummary: String,
        cacheCounters: DeveloperCacheHitCountersSnapshot
    ) -> some View {
        let diskSizeText = DeveloperByteFormatter.format(projectionStats.persistedStepBytes)
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            sectionHeader(lang.t("Cache & memory", "缓存与内存"))
            PocketIonGroupedCard {
                PocketIonListRow(
                    leading: .badge(systemName: "memorychip", slot: .neutral),
                    title: lang.t("Memory & cache hit rate", "内存与缓存命中率"),
                    subtitle: "\(memorySummary)\nL1=\(cacheCounters.l1Hits) · L2=\(cacheCounters.l2Hits) · Miss=\(cacheCounters.misses) (\(cacheCounters.hitRatePercent)%)"
                )

                PocketIonInsetDivider()

                Button {
                    showClearCacheAlert = true
                } label: {
                    PocketIonListRow(
                        leading: .badge(systemName: "trash", slot: .coral),
                        title: lang.t("Clear local cache", "清空本地缓存"),
                        subtitle: lang.t(
                            "Disk \(diskSizeText) (\(projectionStats.persistedStepSessions) conversations, RAM \(projectionStats.inMemoryStepSessions)) · Keeps sign-in",
                            "磁盘 \(diskSizeText)（\(projectionStats.persistedStepSessions) 个对话，内存 \(projectionStats.inMemoryStepSessions) 个）· 不退出登录"
                        ),
                        showsChevron: false
                    )
                }
                .buttonStyle(.plain)
                .disabled(isClearingCache)
                .accessibilityIdentifier("row-dev-clear-cache")
            }
        }
    }

    @ViewBuilder
    private func protocolLogsSection(allCount: Int, filtered: [String]) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            HStack {
                sectionHeader(lang.t("Protocol logs (\(filtered.count)/\(allCount))", "协议日志过滤 (\(filtered.count)/\(allCount))"))
                Spacer()
                PocketIonCapsuleButton(
                    lang.t("Refresh", "刷新"),
                    systemImage: "arrow.clockwise",
                    role: .secondary,
                    size: .compact,
                    accessibilityIdentifier: "btn-dev-refresh-logs"
                ) {
                    refreshTick += 1
                }
            }

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: PocketIonSpacing.s6) {
                    ForEach(DeveloperProtocolLogFilter.allCases) { filter in
                        PocketIonFilterPill(
                            filter.label,
                            isSelected: selectedFilter == filter,
                            accessibilityIdentifier: "chip-dev-log-\(filter.label.lowercased())"
                        ) {
                            selectedFilter = filter
                        }
                    }
                }
            }

            TextField(
                lang.t("Filter logs (e.g. GetCascade, 504, MB)", "按关键词筛选日志（如 GetCascade、504、MB）"),
                text: $logSearchQuery
            )
            .pocketIonFont(.subhead, maxPointSize: 18)
            .padding(.horizontal, PocketIonSpacing.s12)
            .padding(.vertical, PocketIonSpacing.s8)
            .background(
                RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                    .fill(AntigravityTheme.surfaceCode)
            )
            .accessibilityIdentifier("field-dev-log-search")

            PocketIonGroupedCard {
                if filtered.isEmpty {
                    Text(lang.t("No matching protocol logs", "暂无匹配的协议日志"))
                        .pocketIonFont(.monoSmall, maxPointSize: 14)
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(PocketIonSpacing.s12)
                } else {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
                        ForEach(Array(filtered.enumerated()), id: \.offset) { _, line in
                            Text(line)
                                .pocketIonFont(.monoSmall, maxPointSize: 14)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .textSelection(.enabled)
                                .frame(maxWidth: .infinity, alignment: .leading)
                        }
                    }
                    .padding(PocketIonSpacing.s12)
                }
            }
        }
    }

    private var hideDeveloperOptionsSection: some View {
        PocketIonGroupedCard {
            Button {
                store.setDeveloperOptionsEnabled(false)
                IosJankMonitor.shared.setEnabled(false)
                store.postActionFeedback(ActionFeedback(
                    kind: .general,
                    textEn: "Developer options hidden",
                    textZh: "已隐藏开发者选项"
                ))
                if let onBack {
                    onBack()
                } else {
                    dismiss()
                }
            } label: {
                PocketIonListRow(
                    leading: .badge(systemName: "eye.slash", slot: .neutral),
                    title: lang.t("Hide developer options", "隐藏开发者选项"),
                    subtitle: lang.t(
                        "Turn off monitoring and hide this entry in About",
                        "关闭性能监控并在关于页隐藏此入口"
                    )
                )
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("row-dev-hide-options")
        }
    }

    private func copyDiagnosticBundle(
        cacheCounters: DeveloperCacheHitCountersSnapshot,
        memorySummary: String
    ) {
        let cacheSummary = "L1=\(cacheCounters.l1Hits) L2=\(cacheCounters.l2Hits) miss=\(cacheCounters.misses) (\(cacheCounters.hitRatePercent)%) | disk=\(DeveloperByteFormatter.format(projectionStats.persistedStepBytes)) (\(projectionStats.persistedStepSessions) chats, ram=\(projectionStats.inMemoryStepSessions))"
        let bundle = store.formatSanitizedDiagnosticBundle(
            appVersion: appVersionText,
            osVersion: osVersionText,
            memorySummary: memorySummary,
            jankReport: jankMonitor.formatReportLines(),
            cacheSummary: cacheSummary
        )
        #if canImport(UIKit)
        UIPasteboard.general.string = bundle
        #endif
        store.postActionFeedback(ActionFeedback(
            kind: .copyID,
            textEn: "Copied sanitized diagnostic bundle",
            textZh: "已复制脱敏诊断包"
        ))
    }

    private func performClearCache() {
        guard !isClearingCache else { return }
        isClearingCache = true
        Task {
            let reclaimed = await store.clearLocalCachesPreservingSession()
            MarkdownInlineBuilder.clearCache()
            SwiftUIInlinePillTextBuilder.clearCache()
            UIKitInlineAttributedBuilder.clearCache()
            projectionStats = await store.localProjectionCacheStats()
            isClearingCache = false
            refreshTick += 1
            let sizeText = DeveloperByteFormatter.format(reclaimed)
            store.postActionFeedback(ActionFeedback(
                kind: .general,
                textEn: "Local cache cleared (\(sizeText) freed)",
                textZh: "已清空本地缓存（释放 \(sizeText)）"
            ))
        }
    }
}
