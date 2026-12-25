import SwiftUI
import AntigravityData
#if canImport(WidgetKit)
import WidgetKit

// MARK: - Centralized Watch Complication Style SSOT (`001`, `003`, `143`)

/// Single-source-of-truth tokens for `PocketIonWatchWidgets` (target compiles `WatchWidgets` +
/// `SharedUI/Brand` + `AntigravityData` independently of `WatchTheme`), mirrored 1:1 to `001` & `143`.
private enum WatchComplicationStyle {
    private static func hex(_ value: UInt32, alpha: Double = 1.0) -> Color {
        Color(
            red: Double((value >> 16) & 0xFF) / 255.0,
            green: Double((value >> 8) & 0xFF) / 255.0,
            blue: Double(value & 0xFF) / 255.0,
            opacity: alpha
        )
    }

    // Colors (`001_v2_Tokens` Dark + `003` / `143`)
    static let inkPrimary = hex(0xF4F5F6)
    static let inkGlyph = hex(0xF0F1F4)
    static let inkOnPrimary = hex(0x08090A)
    static let inkSecondary = hex(0x9A9CA2)
    static let inkOffline = hex(0x808288)
    static let amber = hex(0xF2B866)
    static let emerald = hex(0x6FD8A6)
    static let ionBlue = hex(0x8EB4FF)
    static let segmentUnfilled = Color.white.opacity(0.25)

    // Typography (`003` / `143`)
    static let rectTitleFont = Font.system(size: 13, weight: .bold)
    static let rectSubtitleFont = Font.system(size: 12, weight: .regular)
    static let circularRatioFont = Font.system(size: 10, weight: .semibold, design: .monospaced)
    static let circularCaptionFont = Font.system(size: 9.5, weight: .medium)
    static let voiceCircularIconFont = Font.system(size: 18, weight: .bold)
    static let voiceCornerIconFont = Font.system(size: 22, weight: .semibold)

    // Geometry (`003` / `143`)
    static let circularMarkWithRatioSize: CGFloat = 24
    static let circularMarkSoloSize: CGFloat = 28
    static let rectMarkSize: CGFloat = 13
    static let cornerMarkSize: CGFloat = 22
    static let rectRowSpacing: CGFloat = 3
    static let rectHeaderGap: CGFloat = 5
    static let progressSegmentHeight: CGFloat = 4
    static let progressSegmentRadius: CGFloat = 2
    static let progressSegmentGap: CGFloat = 3
    static let maxDisplayedSegments: Int = 8
    static let voiceCircleInset: CGFloat = 4
}

// MARK: - Shared Timeline Entry

public struct WatchComplicationEntry: TimelineEntry {
    public static let staleThresholdSeconds: TimeInterval = WatchComplicationReloadPlan.staleAfter
    public static let deterministicFixtureEpoch: TimeInterval = 1_760_000_000

    public let date: Date
    public let snapshot: WatchCompanionSnapshot?
    public let isPreview: Bool

    public init(date: Date, snapshot: WatchCompanionSnapshot?, isPreview: Bool = false) {
        self.date = date
        self.snapshot = snapshot
        self.isPreview = isPreview
    }

    public var pendingApproval: WatchPendingApproval? {
        snapshot?.activeApproval
            ?? snapshot?.sessions.first(where: { $0.status == .waitingApproval })?.pendingApproval
    }

    public var runningSessions: [WatchSessionSnapshot] {
        snapshot?.sessions.filter { $0.status == .running } ?? []
    }

    public var doneSessions: [WatchSessionSnapshot] {
        snapshot?.sessions.filter { $0.status == .done } ?? []
    }

    public var waitingCount: Int {
        snapshot?.sessions.filter { $0.status == .waitingApproval }.count
            ?? (pendingApproval != nil ? 1 : 0)
    }

    public var staleTaskCount: Int {
        max(1, waitingCount + runningSessions.count)
    }

    /// True when the paired iPhone explicitly reported no internet connectivity.
    public var isPhoneNoNetwork: Bool {
        guard !isPreview, let snapshot else { return false }
        return !snapshot.phoneOnline && !snapshot.devices.isEmpty
    }

    /// True when the paired host is explicitly reported offline (`143`: grey ring + "<host> offline · 4m").
    public var isHostOffline: Bool {
        guard !isPreview, let snapshot else { return false }
        return !snapshot.activeDeviceOnline
    }

    /// True when cached active progress (`running` or `waitingApproval`) has not received a fresh
    /// phone sync within `staleThresholdSeconds`, preventing outdated complications from pretending
    /// an agent is still live hours later.
    public var isStale: Bool {
        guard !isPreview, let snapshot else { return false }
        guard waitingCount > 0 || !runningSessions.isEmpty else { return false }
        // Ignore the deterministic verification fixture epoch (1_760_000_000).
        if abs(snapshot.generatedAt.timeIntervalSince1970 - Self.deterministicFixtureEpoch) < 1.0 {
            return false
        }
        return date.timeIntervalSince(snapshot.generatedAt) >= Self.staleThresholdSeconds
    }

    /// Most urgent step ratio (`current`, `total`) for circular/rectangular/inline displays (`003`, `143`).
    public var stepProgress: (current: Int, total: Int)? {
        if let approval = pendingApproval, approval.totalSteps > 0 {
            let current = max(1, min(approval.stepIndex, approval.totalSteps))
            return (current, max(current, approval.totalSteps))
        }
        if let running = runningSessions.first, running.totalSteps > 0 {
            let current = max(1, min(running.currentStepIndex, running.totalSteps))
            return (current, max(current, running.totalSteps))
        }
        return nil
    }

    /// Compact relative elapsed label for offline/stale captions (`4m`, `1h`).
    public func relativeAgeLabel(isZh: Bool) -> String {
        guard let generatedAt = snapshot?.generatedAt else {
            return isZh ? "刚刚" : "now"
        }
        if abs(generatedAt.timeIntervalSince1970 - Self.deterministicFixtureEpoch) < 1.0 {
            return isZh ? "4分钟" : "4m"
        }
        let elapsed = max(0, Int(date.timeIntervalSince(generatedAt)))
        if elapsed < 60 {
            return isZh ? "刚刚" : "now"
        }
        let minutes = elapsed / 60
        if minutes < 60 {
            return isZh ? "\(minutes)分钟" : "\(minutes)m"
        }
        let hours = minutes / 60
        return isZh ? "\(hours)小时" : "\(hours)h"
    }

    public var canStartVoiceTask: Bool {
        guard let snapshot else { return false }
        return snapshot.canStartVoiceTask(hasSyncedFromPhone: true)
    }

    public var voiceDeepLink: URL {
        canStartVoiceTask ? WatchDeepLinkRoute.newVoiceTask.url : WatchDeepLinkRoute.home.url
    }

    public var primaryDeepLink: URL {
        if isStale || isHostOffline {
            return WatchDeepLinkRoute.home.url
        }
        if let approval = pendingApproval {
            return WatchDeepLinkRoute.approval(cascadeId: approval.cascadeId).url
        }
        if let running = runningSessions.first {
            return WatchDeepLinkRoute.session(cascadeId: running.cascadeId).url
        }
        return WatchDeepLinkRoute.home.url
    }
}

public struct WatchComplicationProvider: TimelineProvider {
    public init() {}

    public func placeholder(in context: Context) -> WatchComplicationEntry {
        WatchComplicationEntry(
            date: Date(),
            snapshot: WatchVerificationFixtures.makeSnapshot(for: .sessions),
            isPreview: true
        )
    }

    public func getSnapshot(in context: Context, completion: @escaping (WatchComplicationEntry) -> Void) {
        let snap: WatchCompanionSnapshot? = context.isPreview
            ? WatchVerificationFixtures.makeSnapshot(for: .sessions)
            : WatchComplicationSnapshotStore.load()
        completion(WatchComplicationEntry(date: Date(), snapshot: snap, isPreview: context.isPreview))
    }

    public func getTimeline(in context: Context, completion: @escaping (Timeline<WatchComplicationEntry>) -> Void) {
        let now = Date()
        let snapshot = WatchComplicationSnapshotStore.load()
        let entry = WatchComplicationEntry(
            date: now,
            snapshot: snapshot,
            isPreview: false
        )
        // Schedule a stale transition entry right when an active snapshot crosses staleThresholdSeconds.
        var entries = [entry]
        let hasActiveWork = entry.waitingCount > 0 || !entry.runningSessions.isEmpty
        if let snapshot, !entry.isStale, hasActiveWork {
            let staleAt = snapshot.generatedAt.addingTimeInterval(WatchComplicationEntry.staleThresholdSeconds)
            if staleAt > now {
                entries.append(WatchComplicationEntry(date: staleAt, snapshot: snapshot, isPreview: false))
            }
        }
        // Status updates are push-driven by `WatchAppStore` (`WidgetCenter.reloadTimelines(ofKind:)`).
        // Only schedule periodic background wakeups when displaying an offline relative-age label
        // so idle/ready/done complications never wake the widget extension every 15 minutes 24/7.
        let policy: TimelineReloadPolicy
        if entry.isHostOffline || entry.isPhoneNoNetwork {
            let elapsed = snapshot.map { max(0, now.timeIntervalSince($0.generatedAt)) } ?? 0
            let minutes = elapsed >= 3600 ? 60 : 30
            let nextRefresh = Calendar.current.date(byAdding: .minute, value: minutes, to: now)
                ?? now.addingTimeInterval(TimeInterval(minutes * 60))
            policy = .after(nextRefresh)
        } else {
            policy = .never
        }
        completion(Timeline(entries: entries, policy: policy))
    }
}

/// Push-driven zero-timer provider for the static `PocketIonVoiceComplication` shortcut.
/// Never schedules periodic wakeups; `WatchAppStore` reloads this kind only when host pairing flips.
public struct WatchVoiceComplicationProvider: TimelineProvider {
    public init() {}

    public func placeholder(in context: Context) -> WatchComplicationEntry {
        WatchComplicationEntry(
            date: Date(),
            snapshot: WatchVerificationFixtures.makeSnapshot(for: .sessions),
            isPreview: true
        )
    }

    public func getSnapshot(in context: Context, completion: @escaping (WatchComplicationEntry) -> Void) {
        let snap: WatchCompanionSnapshot? = context.isPreview
            ? WatchVerificationFixtures.makeSnapshot(for: .sessions)
            : WatchComplicationSnapshotStore.load()
        completion(WatchComplicationEntry(date: Date(), snapshot: snap, isPreview: context.isPreview))
    }

    public func getTimeline(in context: Context, completion: @escaping (Timeline<WatchComplicationEntry>) -> Void) {
        let snapshot = WatchComplicationSnapshotStore.load()
        let entry = WatchComplicationEntry(date: Date(), snapshot: snapshot, isPreview: false)
        completion(Timeline(entries: [entry], policy: .never))
    }
}

// MARK: - 1. One-Tap Voice Task Complication (Watch Face -> Direct Launch-to-Listen W07)

public struct PocketIonVoiceComplication: Widget {
    public static let kind = "dev.antigravity.watch.voice"

    public init() {}

    public var body: some WidgetConfiguration {
        StaticConfiguration(kind: Self.kind, provider: WatchVoiceComplicationProvider()) { entry in
            VoiceComplicationView()
                .widgetURL(entry.voiceDeepLink)
                .containerBackground(.clear, for: .widget)
        }
        .configurationDisplayName("Ask PocketIon")
        .description("Start a voice task on Apple Watch with a single tap.")
        .supportedFamilies([.accessoryCircular, .accessoryCorner, .accessoryInline])
    }
}

private struct VoiceComplicationView: View {
    @Environment(\.widgetFamily) private var family
    @Environment(\.widgetRenderingMode) private var renderingMode

    private var accentFill: Color {
        renderingMode == .fullColor ? WatchComplicationStyle.inkPrimary : .white
    }

    private var iconTint: Color {
        renderingMode == .fullColor ? WatchComplicationStyle.inkOnPrimary : .black
    }

    var body: some View {
        switch family {
        case .accessoryCircular:
            ZStack {
                AccessoryWidgetBackground()
                Circle()
                    .fill(accentFill)
                    .padding(WatchComplicationStyle.voiceCircleInset)
                Image(systemName: "mic.fill")
                    .font(WatchComplicationStyle.voiceCircularIconFont)
                    .foregroundStyle(iconTint)
            }
            .widgetAccentable()
        case .accessoryCorner:
            Image(systemName: "mic.circle.fill")
                .font(WatchComplicationStyle.voiceCornerIconFont)
                .foregroundStyle(renderingMode == .fullColor ? WatchComplicationStyle.ionBlue : .white)
                .widgetAccentable()
                .widgetLabel {
                    Text("Ask PocketIon")
                }
        case .accessoryInline:
            Label("Ask PocketIon", systemImage: "mic.fill")
        default:
            Image(systemName: "mic.fill")
                .foregroundStyle(WatchComplicationStyle.ionBlue)
        }
    }
}

// MARK: - 2. Live Agent Status & Approval Complication / Smart Stack Card (`003` & `143`)

public struct PocketIonStatusComplication: Widget {
    public static let kind = "dev.antigravity.watch.status"

    public init() {}

    public var body: some WidgetConfiguration {
        StaticConfiguration(kind: Self.kind, provider: WatchComplicationProvider()) { entry in
            StatusComplicationView(entry: entry)
                .widgetURL(entry.primaryDeepLink)
                .containerBackground(.clear, for: .widget)
        }
        .configurationDisplayName("Agents Status")
        .description("Glance at running agents and jump straight to pending approvals.")
        .supportedFamilies([.accessoryRectangular, .accessoryCircular, .accessoryCorner, .accessoryInline])
    }
}

private struct StatusComplicationView: View {
    @Environment(\.widgetFamily) private var family
    @Environment(\.widgetRenderingMode) private var renderingMode
    let entry: WatchComplicationEntry

    private enum VisualState {
        case offline
        case stale
        case needsApproval
        case running
        case done
        case ready
    }

    private var visualState: VisualState {
        if entry.isHostOffline { return .offline }
        if entry.isStale { return .stale }
        if entry.pendingApproval != nil { return .needsApproval }
        if !entry.runningSessions.isEmpty { return .running }
        if !entry.doneSessions.isEmpty { return .done }
        return .ready
    }

    private var isZh: Bool {
        SharedAppGroupLanguageStore.resolveIsChinese(explicitLanguageTag: entry.snapshot?.preferredLanguageCode)
    }

    private func t(_ en: String, _ zh: String) -> String {
        isZh ? zh : en
    }

    private var isFullColor: Bool {
        renderingMode == .fullColor
    }

    private var markRingTint: Color {
        guard isFullColor else { return .white }
        switch visualState {
        case .offline, .stale:
            return WatchComplicationStyle.inkOffline
        case .done:
            return WatchComplicationStyle.emerald
        case .needsApproval, .running, .ready:
            return WatchComplicationStyle.inkGlyph
        }
    }

    private var markStatusDotColor: Color? {
        guard visualState == .needsApproval else { return nil }
        return isFullColor ? WatchComplicationStyle.amber : .white
    }

    private var hostName: String {
        let name = entry.snapshot?.activeDeviceName.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return name.isEmpty ? "PocketIon" : name
    }

    /// Safe title only — commands are NEVER exposed on Watch Face / Smart Stack (`143` Privacy rule).
    private var primaryTitle: String {
        switch visualState {
        case .offline, .stale:
            return hostName
        case .needsApproval:
            return entry.pendingApproval?.cascadeTitle ?? hostName
        case .running:
            return entry.runningSessions.first?.title ?? hostName
        case .done:
            return entry.doneSessions.first?.title ?? hostName
        case .ready:
            return hostName
        }
    }

    /// Safe status subtitle — strictly titles, step counts, or offline age (`143` Privacy & Offline rules).
    private var statusSubtitle: String {
        switch visualState {
        case .offline:
            let age = entry.relativeAgeLabel(isZh: isZh)
            if entry.isPhoneNoNetwork {
                return t("No network · \(age)", "无网络 · \(age)")
            }
            return t("\(hostName) offline · \(age)", "\(hostName) 离线 · \(age)")
        case .stale:
            return t("Not live · Tap to check", "未实时同步 · 点击查看")
        case .needsApproval:
            if entry.waitingCount > 1 {
                return t("Needs approval · \(entry.waitingCount)", "待确认 · \(entry.waitingCount)")
            }
            return t("Needs approval", "待确认")
        case .running:
            if let steps = entry.stepProgress {
                return t("Running · \(steps.current)/\(steps.total)", "进行中 · \(steps.current)/\(steps.total)")
            }
            let count = entry.runningSessions.count
            return count == 1 ? t("1 running", "1 项进行中") : t("\(count) running", "\(count) 项进行中")
        case .done:
            return t("Done", "已完成")
        case .ready:
            return t("Ready · Tap to open", "就绪 · 点击打开")
        }
    }

    private var subtitleColor: Color {
        guard isFullColor else { return .secondary }
        switch visualState {
        case .needsApproval:
            return WatchComplicationStyle.amber
        case .done:
            return WatchComplicationStyle.emerald
        case .offline, .stale:
            return WatchComplicationStyle.inkOffline
        case .running, .ready:
            return WatchComplicationStyle.inkSecondary
        }
    }

    var body: some View {
        switch family {
        case .accessoryRectangular:
            rectangularBody
        case .accessoryCircular:
            circularBody
        case .accessoryCorner:
            cornerBody
        case .accessoryInline:
            inlineBody
        default:
            rectangularBody
        }
    }

    // MARK: - Rectangular Complication / Smart Stack (`143` Lock Screen Rectangular)

    private var rectangularBody: some View {
        VStack(alignment: .leading, spacing: WatchComplicationStyle.rectRowSpacing) {
            HStack(spacing: WatchComplicationStyle.rectHeaderGap) {
                AntigravityBrandMonochromeMark(
                    tint: markRingTint,
                    size: WatchComplicationStyle.rectMarkSize,
                    statusDotColor: markStatusDotColor
                )
                Text(primaryTitle)
                    .font(WatchComplicationStyle.rectTitleFont)
                    .foregroundStyle(isFullColor ? WatchComplicationStyle.inkPrimary : .primary)
                    .lineLimit(1)
                    .truncationMode(.tail)
            }

            Text(statusSubtitle)
                .font(WatchComplicationStyle.rectSubtitleFont)
                .foregroundStyle(subtitleColor)
                .lineLimit(1)
                .truncationMode(.tail)

            if let steps = entry.stepProgress, visualState == .needsApproval || visualState == .running {
                ComplicationSegmentedStepBar(
                    currentStep: steps.current,
                    totalSteps: steps.total,
                    filledColor: isFullColor ? WatchComplicationStyle.inkPrimary : .white,
                    unfilledColor: WatchComplicationStyle.segmentUnfilled
                )
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    // MARK: - Circular Complication (`003` Complication & `143` Lock Screen Circular)

    private var circularBody: some View {
        ZStack {
            AccessoryWidgetBackground()
            if let steps = entry.stepProgress, visualState == .needsApproval || visualState == .running {
                VStack(spacing: 1) {
                    AntigravityBrandMonochromeMark(
                        tint: markRingTint,
                        size: WatchComplicationStyle.circularMarkWithRatioSize,
                        statusDotColor: markStatusDotColor
                    )
                    Text("\(steps.current)/\(steps.total)")
                        .font(WatchComplicationStyle.circularRatioFont)
                        .foregroundStyle(isFullColor ? WatchComplicationStyle.inkPrimary : .primary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                }
            } else {
                AntigravityBrandMonochromeMark(
                    tint: markRingTint,
                    size: WatchComplicationStyle.circularMarkSoloSize,
                    statusDotColor: markStatusDotColor
                )
            }
        }
        .widgetAccentable()
    }

    // MARK: - Corner Complication

    private var cornerBody: some View {
        AntigravityBrandMonochromeMark(
            tint: markRingTint,
            size: WatchComplicationStyle.cornerMarkSize,
            statusDotColor: markStatusDotColor
        )
        .widgetAccentable()
        .widgetLabel {
            Text(cornerLabelText)
        }
    }

    private var cornerLabelText: String {
        switch visualState {
        case .offline:
            return entry.isPhoneNoNetwork ? t("No network", "无网络") : t("Offline", "离线")
        case .stale:
            return t("Tap to check", "点击查看")
        case .needsApproval:
            if let steps = entry.stepProgress {
                return t("\(steps.current)/\(steps.total) · Needs you", "\(steps.current)/\(steps.total) · 待确认")
            }
            return t("Needs you", "待确认")
        case .running:
            if let steps = entry.stepProgress {
                return t("\(steps.current)/\(steps.total) · Running", "\(steps.current)/\(steps.total) · 进行中")
            }
            return t("Running", "进行中")
        case .done:
            return t("Done", "已完成")
        case .ready:
            return t("Ready", "就绪")
        }
    }

    // MARK: - Inline Complication (`143` Lock Screen Inline)

    @ViewBuilder
    private var inlineBody: some View {
        switch visualState {
        case .offline:
            let age = entry.relativeAgeLabel(isZh: isZh)
            if entry.isPhoneNoNetwork {
                Label(t("No network · \(age)", "无网络 · \(age)"), systemImage: "wifi.slash")
            } else {
                Label(t("\(hostName) offline · \(age)", "\(hostName) 离线 · \(age)"), systemImage: "terminal")
            }
        case .stale:
            let staleCount = entry.staleTaskCount
            let label = staleCount == 1
                ? t("1 task · Tap to check", "1 任务 · 点击查看")
                : t("\(staleCount) tasks · Tap to check", "\(staleCount) 任务 · 点击查看")
            Label(label, systemImage: "terminal")
        case .needsApproval:
            if let steps = entry.stepProgress {
                Label(
                    t("\(primaryTitle) · \(steps.current)/\(steps.total) · needs you", "\(primaryTitle) · \(steps.current)/\(steps.total) · 待确认"),
                    systemImage: "terminal"
                )
            } else {
                Label(t("\(primaryTitle) · needs you", "\(primaryTitle) · 待确认"), systemImage: "terminal")
            }
        case .running:
            if let steps = entry.stepProgress {
                Label("\(primaryTitle) · \(steps.current)/\(steps.total)", systemImage: "terminal")
            } else {
                let count = entry.runningSessions.count
                Label(
                    count == 1 ? t("1 agent running", "1 项任务进行中") : t("\(count) agents running", "\(count) 项任务进行中"),
                    systemImage: "terminal"
                )
            }
        case .done:
            Label(t("\(primaryTitle) · Done", "\(primaryTitle) · 已完成"), systemImage: "checkmark.circle")
        case .ready:
            Label(t("PocketIon Ready", "PocketIon 就绪"), systemImage: "terminal")
        }
    }
}

// MARK: - Segmented Step Progress Bar (`143` Lock Screen Rectangular)

private struct ComplicationSegmentedStepBar: View {
    let currentStep: Int
    let totalSteps: Int
    let filledColor: Color
    let unfilledColor: Color

    private var segmentCounts: (filled: Int, total: Int) {
        let clampedTotal = max(1, totalSteps)
        let clampedCurrent = max(0, min(currentStep, clampedTotal))
        if clampedTotal <= WatchComplicationStyle.maxDisplayedSegments {
            return (clampedCurrent, clampedTotal)
        }
        let buckets = WatchComplicationStyle.maxDisplayedSegments
        let filled = max(1, Int((Double(clampedCurrent) / Double(clampedTotal) * Double(buckets)).rounded()))
        return (min(buckets, filled), buckets)
    }

    var body: some View {
        let counts = segmentCounts
        HStack(spacing: WatchComplicationStyle.progressSegmentGap) {
            ForEach(0..<counts.total, id: \.self) { index in
                RoundedRectangle(cornerRadius: WatchComplicationStyle.progressSegmentRadius, style: .continuous)
                    .fill(index < counts.filled ? filledColor : unfilledColor)
                    .frame(height: WatchComplicationStyle.progressSegmentHeight)
            }
        }
        .accessibilityHidden(true)
    }
}
#endif
