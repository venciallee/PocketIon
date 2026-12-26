import SwiftUI
import AntigravityData
#if canImport(WidgetKit)
import WidgetKit
#endif
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Canonical v2 Conversation Status Mark (Boards 003, 141, 143, 156)

/// Unified PocketIon open-ring + `>_` conversation status mark built directly atop the SSOT
/// `AntigravityBrandMonochromeMark` geometry — never redrawn as a circular progress gauge.
///
/// Visual encoding (identical across Dynamic Island, Lock Screen, Home Widgets & Showcase):
/// - `.running`: Monochrome `#F0F1F4` open ring + prompt
/// - `.waitingApproval`: `#F0F1F4` open ring + `#F2B866` Amber dot in the 1:30 gap (optional dark halo on compact sizes)
/// - `.completed`: `#6FD8A6` Emerald open ring + `#F0F1F4` inner `>_` prompt
/// - `.unread`: 45% quiet `#F0F1F4` open ring + 100% inner `>_` prompt + `#8EB4FF` Ion Blue dot in the 1:30 gap
/// - `.failed`: 45% quiet `#F0F1F4` open ring + 100% inner `>_` prompt + `#F07167` Coral dot in the 1:30 gap
/// - `isOfflineOrStale`: `#8B8D93` muted grey open ring + prompt
/// - `isVibrantMonochrome`: `#FFFFFF` ring, prompt & waiting dot (iOS Lock Screen accessory widgets)
public struct PocketIonLiveStatusMark: View {
    public let phase: AntigravityActivityAttributes.Phase
    public let size: CGFloat
    public let isOfflineOrStale: Bool
    public let isVibrantMonochrome: Bool
    public let usesCompactDotHalo: Bool

    public init(
        phase: AntigravityActivityAttributes.Phase,
        size: CGFloat,
        isOfflineOrStale: Bool = false,
        isVibrantMonochrome: Bool = false,
        usesCompactDotHalo: Bool = false
    ) {
        self.phase = phase
        self.size = size
        self.isOfflineOrStale = isOfflineOrStale
        self.isVibrantMonochrome = isVibrantMonochrome
        self.usesCompactDotHalo = usesCompactDotHalo
    }

    private var ringTint: Color {
        if isVibrantMonochrome {
            return .white
        }
        if isOfflineOrStale {
            return PocketIonPalette.secondaryDark.swiftUIColor
        }
        switch phase {
        case .completed:
            return PocketIonPalette.emeraldDark.swiftUIColor
        case .unread, .failed:
            return PocketIonPalette.brandRingStrokeDark.swiftUIColor.opacity(0.45)
        case .running, .waitingApproval:
            return PocketIonPalette.brandRingStrokeDark.swiftUIColor
        }
    }

    private var dotColor: Color? {
        guard !isOfflineOrStale else { return nil }
        switch phase {
        case .waitingApproval:
            return isVibrantMonochrome ? .white : PocketIonPalette.amberDark.swiftUIColor
        case .unread:
            return isVibrantMonochrome ? .white : PocketIonPalette.ionBlueDark.swiftUIColor
        case .failed:
            return isVibrantMonochrome ? .white : PocketIonPalette.coralDarkSwatch.swiftUIColor
        case .running, .completed:
            return nil
        }
    }

    public var body: some View {
        ZStack {
            AntigravityBrandMonochromeMark(
                tint: ringTint,
                size: size,
                statusDotColor: usesCompactDotHalo ? nil : dotColor
            )

            // For Done, Unread, and Failed states (non-monochrome, non-offline), keep inner `>_` prompt
            // at 100% light ink while the outer ring is Emerald (Done) or 45% quiet ring (Unread / Failed).
            if (phase == .completed || phase == .unread || phase == .failed) && !isOfflineOrStale && !isVibrantMonochrome {
                innerPromptOverlay(tint: PocketIonPalette.brandRingStrokeDark.swiftUIColor)
            }

            // Compact/small badges add a crisp 1.2pt black knockout halo around the 1:30 gap dot (Boards 141 & 143).
            if usesCompactDotHalo, let dotColor {
                let dotDiameter = size * 0.22581
                Circle()
                    .fill(dotColor)
                    .frame(width: dotDiameter, height: dotDiameter)
                    .overlay(
                        Circle()
                            .stroke(Color.black, lineWidth: max(1.0, size * 0.055))
                    )
                    .position(x: size * 0.77162, y: size * 0.15294)
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }

    private func innerPromptOverlay(tint: Color) -> some View {
        let stroke = StrokeStyle(
            lineWidth: max(1.25, size * 0.11828),
            lineCap: .round,
            lineJoin: .round
        )
        return ZStack {
            Path { path in
                path.move(to: CGPoint(x: size * 0.32269, y: size * 0.36584))
                path.addLine(to: CGPoint(x: size * 0.45710, y: size * 0.50025))
                path.addLine(to: CGPoint(x: size * 0.32269, y: size * 0.63466))
            }
            .stroke(tint, style: stroke)

            Path { path in
                path.move(to: CGPoint(x: size * 0.53237, y: size * 0.64541))
                path.addLine(to: CGPoint(x: size * 0.69366, y: size * 0.64541))
            }
            .stroke(tint, style: stroke)
        }
    }
}

// MARK: - Cached Template Image for Lock Screen `.accessoryInline` (Board 143)

#if canImport(UIKit) && !os(watchOS)
/// WidgetKit `.accessoryInline` strips arbitrary SwiftUI `Path` views and only accepts `Text` / `Image`.
/// Renders the canonical 24×24 PocketIon open-ring mark once into a `< 2 KB` template `UIImage`.
private enum PocketIonInlineMarkImageCache {
    static let templateMark14: UIImage = renderTemplateMark(pointSize: 14)

    private static func renderTemplateMark(pointSize: CGFloat) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 3.0
        format.opaque = false
        let renderer = UIGraphicsImageRenderer(size: CGSize(width: pointSize, height: pointSize), format: format)
        let image = renderer.image { ctx in
            let cg = ctx.cgContext
            cg.setStrokeColor(UIColor.white.cgColor)
            cg.setLineWidth(max(1.5, pointSize * 0.125))
            cg.setLineCap(.round)
            cg.setLineJoin(.round)

            let s = pointSize
            // Canonical SSOT open ring (matching AntigravityBrandMark.swift normalized geometry)
            let ring = UIBezierPath()
            ring.move(to: CGPoint(x: s * 0.89957, y: s * 0.31369))
            ring.addCurve(
                to: CGPoint(x: s * 0.77601, y: s * 0.84382),
                controlPoint1: CGPoint(x: s * 0.98542, y: s * 0.49777),
                controlPoint2: CGPoint(x: s * 0.93440, y: s * 0.71667)
            )
            ring.addCurve(
                to: CGPoint(x: s * 0.23171, y: s * 0.84983),
                controlPoint1: CGPoint(x: s * 0.61762, y: s * 0.97096),
                controlPoint2: CGPoint(x: s * 0.39287, y: s * 0.97345)
            )
            ring.addCurve(
                to: CGPoint(x: s * 0.09646, y: s * 0.32257),
                controlPoint1: CGPoint(x: s * 0.07055, y: s * 0.72621),
                controlPoint2: CGPoint(x: s * 0.01471, y: s * 0.50849)
            )
            ring.addCurve(
                to: CGPoint(x: s * 0.57646, y: s * 0.06584),
                controlPoint1: CGPoint(x: s * 0.17822, y: s * 0.13664),
                controlPoint2: CGPoint(x: s * 0.37642, y: s * 0.03063)
            )
            cg.addPath(ring.cgPath)
            cg.strokePath()

            // Chevron `>`
            let chevron = UIBezierPath()
            chevron.move(to: CGPoint(x: s * 0.32269, y: s * 0.36584))
            chevron.addLine(to: CGPoint(x: s * 0.45710, y: s * 0.50025))
            chevron.addLine(to: CGPoint(x: s * 0.32269, y: s * 0.63466))
            cg.addPath(chevron.cgPath)
            cg.strokePath()

            // Prompt bar `_`
            let bar = UIBezierPath()
            bar.move(to: CGPoint(x: s * 0.53237, y: s * 0.64541))
            bar.addLine(to: CGPoint(x: s * 0.69366, y: s * 0.64541))
            cg.addPath(bar.cgPath)
            cg.strokePath()
        }
        return image.withRenderingMode(.alwaysTemplate)
    }
}
#endif

// MARK: - iOS Home Screen & Lock Screen Widget (`PocketIonAgentsWidget` — Board 143)

#if canImport(WidgetKit)
public struct PocketIonAgentsWidgetEntry: TimelineEntry {
    public let date: Date
    public let snapshot: PocketIonWidgetSnapshot
    public let isPreview: Bool

    public init(date: Date, snapshot: PocketIonWidgetSnapshot, isPreview: Bool = false) {
        self.date = date
        self.snapshot = snapshot
        self.isPreview = isPreview
    }

    public var primaryItem: PocketIonWidgetConversationItem? {
        snapshot.items.first
    }

    public var primaryDeepLink: URL {
        if let item = primaryItem, !item.id.isEmpty {
            return URL(string: "pocketion://cascade/\(item.id)") ?? URL(string: "pocketion://home")!
        }
        return URL(string: "pocketion://home")!
    }

    public var isChinese: Bool {
        SharedAppGroupLanguageStore.resolveIsChinese(explicitLanguageTag: snapshot.preferredLanguageCode)
    }

    /// `workshop offline · 4m ago`, seen at the date of this entry.
    public func offlineText(namesHost: Bool = true, _ style: PocketIonTime.Style = .line) -> String {
        let language: AppLanguage = isChinese ? .zhHans : .english
        let offline = language.t("offline", "离线")
        return WidgetTime.line(
            namesHost ? "\(snapshot.activeHostName) \(offline)" : offline,
            since: snapshot.hostOfflineSince,
            at: date,
            style: style,
            language
        )
    }
}

public struct PocketIonAgentsWidgetProvider: TimelineProvider {
    public init() {}

    public func placeholder(in context: Context) -> PocketIonAgentsWidgetEntry {
        PocketIonAgentsWidgetEntry(
            date: Date(),
            snapshot: .samplePreview,
            isPreview: true
        )
    }

    public func getSnapshot(in context: Context, completion: @escaping (PocketIonAgentsWidgetEntry) -> Void) {
        let now = Date()
        let snapshot = context.isPreview
            ? .samplePreview
            : (PocketIonWidgetSnapshotStore.load() ?? PocketIonWidgetSnapshot(
                generatedAt: now,
                activeHostName: "PocketIon",
                isHostOnline: true,
                runningCount: 0,
                waitingCount: 0,
                items: []
            ))
        completion(PocketIonAgentsWidgetEntry(date: now, snapshot: snapshot, isPreview: context.isPreview))
    }

    public func getTimeline(in context: Context, completion: @escaping (Timeline<PocketIonAgentsWidgetEntry>) -> Void) {
        let now = Date()
        let snapshot = PocketIonWidgetSnapshotStore.load() ?? PocketIonWidgetSnapshot(
            generatedAt: now,
            activeHostName: "PocketIon",
            isHostOnline: true,
            runningCount: 0,
            waitingCount: 0,
            items: []
        )
        let nextRefresh = Calendar.current.date(byAdding: .minute, value: 15, to: now) ?? now.addingTimeInterval(900)
        // Only the offline line has a time in it.
        let dates = snapshot.isHostOnline ? [now] : WidgetTime.entryDates(from: now, to: nextRefresh)
        let entries = dates.map { PocketIonAgentsWidgetEntry(date: $0, snapshot: snapshot, isPreview: false) }
        completion(Timeline(entries: entries, policy: .after(nextRefresh)))
    }
}

/// Home Screen (`.systemSmall`, `.systemMedium`) and Lock Screen (`.accessoryCircular`,
/// `.accessoryRectangular`, `.accessoryInline`) WidgetKit suite aligned 1:1 with Board `143`
/// (`/tmp/pocketion_ue_v2/docs_ue/system/v2-widgets.png`).
///
/// Privacy invariant: Commands NEVER appear on any widget family — only titles and step counts.
/// Tapping any row deep-links to `pocketion://cascade/<id>` to review and approve in-app.
public struct PocketIonAgentsWidget: Widget {
    public static let kind = "com.thousandtimes.pocketion.widgets.agents"

    public init() {}

    public var body: some WidgetConfiguration {
        StaticConfiguration(kind: Self.kind, provider: PocketIonAgentsWidgetProvider()) { entry in
            PocketIonAgentsWidgetView(entry: entry)
                .widgetURL(entry.primaryDeepLink)
        }
        .configurationDisplayName("PocketIon Agents")
        .description("Track running agents and jump straight to pending approvals.")
        .supportedFamilies([
            .systemSmall,
            .systemMedium,
            .accessoryCircular,
            .accessoryRectangular,
            .accessoryInline
        ])
        .contentMarginsDisabled()
    }
}

private struct PocketIonAgentsWidgetView: View {
    @Environment(\.widgetFamily) private var family
    @Environment(\.widgetRenderingMode) private var renderingMode

    let entry: PocketIonAgentsWidgetEntry

    private var isZh: Bool { entry.isChinese }
    private var isOffline: Bool { !entry.snapshot.isHostOnline }

    private func t(_ en: String, _ zh: String) -> String {
        isZh ? zh : en
    }

    private var widgetBackgroundGradient: LinearGradient {
        LinearGradient(
            colors: [
                PocketIonPalette.floatingSheetDark.swiftUIColor.opacity(1.0),
                PocketIonPalette.cardDark.swiftUIColor
            ],
            startPoint: .top,
            endPoint: .bottom
        )
    }

    var body: some View {
        Group {
            switch family {
            case .systemSmall:
                smallHomeWidget
            case .systemMedium:
                mediumHomeWidget
            case .accessoryCircular:
                lockScreenCircularWidget
            case .accessoryRectangular:
                lockScreenRectangularWidget
            case .accessoryInline:
                lockScreenInlineWidget
            default:
                smallHomeWidget
            }
        }
        .containerBackground(for: .widget) {
            switch family {
            case .systemSmall, .systemMedium:
                if renderingMode == .fullColor {
                    widgetBackgroundGradient
                        .overlay(
                            LinearGradient(
                                colors: [Color.white.opacity(0.08), Color.clear],
                                startPoint: .top,
                                endPoint: .center
                            )
                        )
                } else {
                    Color.clear
                }
            default:
                Color.clear
            }
        }
    }

    // MARK: 1. iOS Small (`158×158` — Most urgent conversation)

    private var smallHomeWidget: some View {
        let item = entry.primaryItem
        let effectiveOffline = isOffline && (item?.isCloud != true)
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            HStack(alignment: .top) {
                PocketIonLiveStatusMark(
                    phase: item?.phase ?? .running,
                    size: 40,
                    isOfflineOrStale: effectiveOffline || item == nil,
                    isVibrantMonochrome: renderingMode != .fullColor,
                    usesCompactDotHalo: false
                )
                .widgetAccentable()

                Spacer(minLength: PocketIonSpacing.s4)

                if let fraction = item?.stepFractionText, !effectiveOffline {
                    Text(fraction)
                        .font(.system(size: 12, weight: .medium, design: .monospaced))
                        .monospacedDigit()
                        .foregroundStyle(PocketIonPalette.secondaryDark.swiftUIColor)
                        .lineLimit(1)
                }
            }

            Spacer(minLength: PocketIonSpacing.s4)

            if let item {
                Text(item.title)
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(PocketIonPalette.inkDark.swiftUIColor)
                    .lineSpacing(1)
                    .lineLimit(2)

                Text(smallStatusText(for: item, isOffline: effectiveOffline))
                    .accessibilityLabel(smallStatusText(for: item, isOffline: effectiveOffline, .voice))
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(smallStatusColor(for: item, isOffline: effectiveOffline))
                    .lineLimit(1)
            } else {
                Text(t("PocketIon", "PocketIon"))
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(PocketIonPalette.inkDark.swiftUIColor)
                    .lineLimit(1)

                Text(
                    isOffline
                        ? entry.offlineText()
                        : t("No active agents", "暂无运行中任务")
                )
                .accessibilityLabel(
                    isOffline ? entry.offlineText(.voice) : t("No active agents", "暂无运行中任务")
                )
                .font(.system(size: 12, weight: .medium))
                .foregroundStyle(PocketIonPalette.secondaryDark.swiftUIColor)
                .lineLimit(1)
            }
        }
        .padding(PocketIonSpacing.s14)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    private func smallStatusText(
        for item: PocketIonWidgetConversationItem, isOffline: Bool, _ style: PocketIonTime.Style = .line
    ) -> String {
        if isOffline {
            return entry.offlineText(style)
        }
        switch item.phase {
        case .waitingApproval:
            return t("Needs approval", "需要确认")
        case .running:
            return item.isCloud ? t("Running · Cloud", "运行中 · 云端") : t("Running", "运行中")
        case .unread:
            return t("New reply", "新回复")
        case .completed:
            return t("Done", "已完成")
        case .failed:
            return t("Failed", "失败")
        }
    }

    private func smallStatusColor(for item: PocketIonWidgetConversationItem, isOffline: Bool) -> Color {
        if isOffline {
            return PocketIonPalette.secondaryDark.swiftUIColor
        }
        switch item.phase {
        case .waitingApproval:
            return PocketIonPalette.amberDark.swiftUIColor
        case .unread:
            return PocketIonPalette.ionBlueDark.swiftUIColor
        case .completed:
            return PocketIonPalette.emeraldDark.swiftUIColor
        case .failed:
            return PocketIonPalette.coralDarkSwatch.swiftUIColor
        case .running:
            return PocketIonPalette.secondaryDark.swiftUIColor
        }
    }

    // MARK: 2. iOS Medium (`338×158` — Top 3 by urgency, then recency)

    private var mediumHomeWidget: some View {
        let topItems = Array(entry.snapshot.items.prefix(3))
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            HStack(spacing: PocketIonSpacing.s6) {
                AntigravityBrandMonochromeMark(
                    tint: PocketIonPalette.brandRingStrokeDark.swiftUIColor,
                    size: 14
                )
                Text("PocketIon ·")
                    .font(.system(size: 12, weight: .regular))
                    .foregroundStyle(PocketIonPalette.secondaryDark.swiftUIColor)
                    .lineLimit(1)

                Circle()
                    .fill(isOffline ? PocketIonPalette.secondaryDark.swiftUIColor : PocketIonPalette.emeraldDark.swiftUIColor)
                    .frame(width: 6, height: 6)

                Text(entry.snapshot.activeHostName)
                    .font(.system(size: 12, weight: .regular))
                    .foregroundStyle(PocketIonPalette.secondaryDark.swiftUIColor)
                    .lineLimit(1)

                Spacer(minLength: PocketIonSpacing.s6)

                Text(mediumHeaderTrailing(.line))
                    .accessibilityLabel(mediumHeaderTrailing(.voice))
                    .font(.system(size: 12, weight: .regular))
                    .monospacedDigit()
                    .foregroundStyle(PocketIonPalette.secondaryDark.swiftUIColor)
                    .lineLimit(1)
            }

            if topItems.isEmpty {
                Spacer(minLength: 0)
                HStack(spacing: PocketIonSpacing.s10) {
                    PocketIonLiveStatusMark(
                        phase: .running,
                        size: 22,
                        isOfflineOrStale: true,
                        isVibrantMonochrome: renderingMode != .fullColor
                    )
                    Text(
                        isOffline
                            ? entry.offlineText()
                            : t("No active agents · Tap to start", "暂无运行中任务 · 轻点开始")
                    )
                    .accessibilityLabel(
                        isOffline
                            ? entry.offlineText(.voice)
                            : t("No active agents · Tap to start", "暂无运行中任务 · 轻点开始")
                    )
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(PocketIonPalette.secondaryDark.swiftUIColor)
                    .lineLimit(1)
                }
                Spacer(minLength: 0)
            } else {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                    ForEach(topItems) { item in
                        let destination = URL(string: "pocketion://cascade/\(item.id)") ?? URL(string: "pocketion://home")!
                        let rowOffline = isOffline && !item.isCloud
                        Link(destination: destination) {
                            HStack(spacing: PocketIonSpacing.s10) {
                                PocketIonLiveStatusMark(
                                    phase: item.phase,
                                    size: 20,
                                    isOfflineOrStale: rowOffline,
                                    isVibrantMonochrome: renderingMode != .fullColor,
                                    usesCompactDotHalo: true
                                )
                                .widgetAccentable()

                                Text(item.title)
                                    .font(.system(size: 13.5, weight: .semibold))
                                    .foregroundStyle(PocketIonPalette.inkDark.swiftUIColor)
                                    .lineLimit(1)

                                Spacer(minLength: PocketIonSpacing.s6)

                                Text(mediumRowTrailingText(for: item, isOffline: rowOffline))
                                    .font(.system(size: 12, weight: item.phase == .waitingApproval ? .semibold : .regular))
                                    .monospacedDigit()
                                    .foregroundStyle(mediumRowTrailingColor(for: item, isOffline: rowOffline))
                                    .lineLimit(1)
                            }
                            .frame(minHeight: 30)
                        }
                    }
                }
            }
        }
        .padding(PocketIonSpacing.s14)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    private func mediumHeaderTrailing(_ style: PocketIonTime.Style) -> String {
        if isOffline {
            return entry.offlineText(namesHost: false, style)
        }
        let active = entry.snapshot.runningCount + entry.snapshot.waitingCount
        if active > 0 {
            return isZh ? "\(active) 运行中" : "\(active) running"
        }
        return t("Idle", "空闲")
    }

    private func mediumRowTrailingText(for item: PocketIonWidgetConversationItem, isOffline: Bool) -> String {
        if isOffline {
            return t("Offline", "离线")
        }
        switch item.phase {
        case .waitingApproval:
            return t("Approve", "去批准")
        case .running:
            if let fraction = item.stepFractionText {
                return item.isCloud ? "\(fraction) · \(t("Cloud", "云端"))" : fraction
            }
            return item.isCloud ? t("Cloud", "云端") : t("Running", "运行中")
        case .unread:
            return t("New reply", "新回复")
        case .completed:
            return t("Done", "完成")
        case .failed:
            return t("Failed", "失败")
        }
    }

    private func mediumRowTrailingColor(for item: PocketIonWidgetConversationItem, isOffline: Bool) -> Color {
        if isOffline {
            return PocketIonPalette.secondaryDark.swiftUIColor
        }
        switch item.phase {
        case .waitingApproval:
            return PocketIonPalette.amberDark.swiftUIColor
        case .unread:
            return PocketIonPalette.ionBlueDark.swiftUIColor
        case .failed:
            return PocketIonPalette.coralDarkSwatch.swiftUIColor
        case .running, .completed:
            return PocketIonPalette.secondaryDark.swiftUIColor
        }
    }

    // MARK: 3. iOS Lock Screen · Circular (`64×64` vibrant monochrome, zero color)

    private var lockScreenCircularWidget: some View {
        let item = entry.primaryItem
        return ZStack {
            AccessoryWidgetBackground()
            VStack(spacing: 0) {
                PocketIonLiveStatusMark(
                    phase: item?.phase ?? .running,
                    size: 32,
                    isOfflineOrStale: isOffline && (item?.isCloud != true),
                    isVibrantMonochrome: true,
                    usesCompactDotHalo: false
                )
                if let fraction = item?.stepFractionText {
                    Text(fraction)
                        .font(.system(size: 10, weight: .semibold, design: .monospaced))
                        .monospacedDigit()
                        .lineLimit(1)
                }
            }
        }
        .widgetAccentable()
    }

    // MARK: 4. iOS Lock Screen · Rectangular (`160×64` vibrant monochrome, zero color)

    private var lockScreenRectangularWidget: some View {
        let item = entry.primaryItem
        let segmentTotal = min(max(item?.totalSteps ?? 7, 1), 10)
        let segmentFilled = min(segmentTotal, max(0, item?.currentStepIndex ?? 0))
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
            HStack(spacing: 5) {
                AntigravityBrandMonochromeMark(tint: .white, size: 13)
                Text(item?.shortTitle ?? "PocketIon")
                    .font(.system(size: 13, weight: .bold))
                    .lineLimit(1)
            }

            Text(lockScreenStatusText(for: item))
                .accessibilityLabel(lockScreenStatusText(for: item, .voice))
                .font(.system(size: 12, weight: .regular))
                .lineLimit(1)

            if let item, item.totalSteps > 0 {
                HStack(spacing: 3) {
                    ForEach(0..<segmentTotal, id: \.self) { index in
                        RoundedRectangle(cornerRadius: 2, style: .continuous)
                            .fill(index < segmentFilled ? Color.white : Color.white.opacity(0.25))
                            .frame(height: 4)
                    }
                }
                .padding(.top, 2)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .widgetAccentable()
    }

    private func lockScreenStatusText(
        for item: PocketIonWidgetConversationItem?, _ style: PocketIonTime.Style = .line
    ) -> String {
        guard let item else {
            return t("No active agents", "暂无运行中任务")
        }
        if isOffline && !item.isCloud {
            return entry.offlineText(style)
        }
        switch item.phase {
        case .waitingApproval:
            return t("Needs approval", "需要确认")
        case .running:
            return item.stepFractionText.map { isZh ? "进行中 · \($0)" : "Running · \($0)" }
                ?? t("Running", "运行中")
        case .unread:
            return t("New reply", "新回复")
        case .completed:
            return t("Done", "已完成")
        case .failed:
            return t("Failed", "失败")
        }
    }

    // MARK: 5. iOS Lock Screen · Inline (vibrant monochrome, cached template image)

    @ViewBuilder
    private var lockScreenInlineWidget: some View {
        let inlineLabelText = lockScreenInlineText(.line)
        #if canImport(UIKit) && !os(watchOS)
        Label {
            Text(inlineLabelText)
        } icon: {
            Image(uiImage: PocketIonInlineMarkImageCache.templateMark14)
                .renderingMode(.template)
        }
        .accessibilityLabel(lockScreenInlineText(.voice))
        #else
        Label(inlineLabelText, systemImage: "terminal")
            .accessibilityLabel(lockScreenInlineText(.voice))
        #endif
    }

    private func lockScreenInlineText(_ style: PocketIonTime.Style) -> String {
        guard let item = entry.primaryItem else {
            return t("PocketIon · Idle", "PocketIon · 空闲")
        }
        if isOffline && !item.isCloud {
            return entry.offlineText(style)
        }
        var parts: [String] = [item.shortTitle]
        if let fraction = item.stepFractionText {
            parts.append(fraction)
        }
        switch item.phase {
        case .waitingApproval:
            parts.append(t("needs you", "等你处理"))
        case .running:
            parts.append(t("running", "运行中"))
        case .unread:
            parts.append(t("unread", "未读"))
        case .completed:
            parts.append(t("done", "完成"))
        case .failed:
            parts.append(t("failed", "失败"))
        }
        return parts.joined(separator: " · ")
    }
}
#endif
