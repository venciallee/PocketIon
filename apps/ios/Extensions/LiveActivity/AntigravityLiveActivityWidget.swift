import SwiftUI
import AppIntents
import AntigravityData
#if canImport(ActivityKit)
import ActivityKit
#endif
#if canImport(WidgetKit)
import WidgetKit
#endif

// MARK: - Live Activity AppIntents (In-Place Approve, Deny & Stop)

/// `LiveActivityIntent` approving a waiting command directly from Dynamic Island / Lock Screen (Board `141`).
/// Uses `openAppWhenRun = false` so the intent executes cleanly in the main app process without
/// breaking ActivityKit's expanded Dynamic Island presentation or discarding the transient `Allowed`
/// checkmark feedback; iOS natively requires device unlock before running any `LiveActivityIntent`
/// control from a locked screen (zero `LocalAuthentication` / `NSFaceIDUsageDescription` dependency).
public struct ApproveWaitingStepIntent: LiveActivityIntent {
    public static let title: LocalizedStringResource = "Approve Waiting Step"
    public static let description = IntentDescription(
        "Approves the waiting command directly from the Live Activity."
    )
    public static let openAppWhenRun: Bool = false
    public static let isDiscoverable: Bool = false

    @Parameter(title: "Cascade ID")
    public var cascadeId: String

    @Parameter(title: "Step Index")
    public var stepIndex: Int

    public init() {
        self.cascadeId = ""
        self.stepIndex = -1
    }

    public init(cascadeId: String, stepIndex: Int) {
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
    }

    public func perform() async throws -> some IntentResult {
        await LiveActivityIntentDispatcher.dispatchApproval(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            approved: true
        )
        return .result()
    }
}

/// `LiveActivityIntent` rejecting a waiting step directly in the background (`openAppWhenRun = false`).
public struct DenyWaitingStepIntent: LiveActivityIntent {
    public static let title: LocalizedStringResource = "Deny Waiting Step"
    public static let openAppWhenRun: Bool = false
    public static let isDiscoverable: Bool = false

    @Parameter(title: "Cascade ID")
    public var cascadeId: String

    @Parameter(title: "Step Index")
    public var stepIndex: Int

    public init() {
        self.cascadeId = ""
        self.stepIndex = -1
    }

    public init(cascadeId: String, stepIndex: Int) {
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
    }

    public func perform() async throws -> some IntentResult {
        await LiveActivityIntentDispatcher.dispatchApproval(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            approved: false
        )
        return .result()
    }
}

/// `LiveActivityIntent` stopping an active turn (kept for backward compatibility; Stop UI lives in-app per Board `141`).
public struct StopCascadeTurnIntent: LiveActivityIntent {
    public static let title: LocalizedStringResource = "Stop Agent Turn"
    public static let openAppWhenRun: Bool = false
    public static let isDiscoverable: Bool = false

    @Parameter(title: "Cascade ID")
    public var cascadeId: String

    public init() {
        self.cascadeId = ""
    }

    public init(cascadeId: String) {
        self.cascadeId = cascadeId
    }

    public func perform() async throws -> some IntentResult {
        await LiveActivityIntentDispatcher.dispatchStop(cascadeId: cascadeId)
        return .result()
    }
}

private enum LiveActivityIntentDispatcher {
    static func dispatchApproval(
        cascadeId: String,
        stepIndex: Int,
        approved: Bool
    ) async {
        #if !ANTIGRAVITY_LIVE_ACTIVITY_EXTENSION
        await LiveActivityCoordinator.shared.performIntentAction(
            cascadeId: cascadeId,
            stepIndex: stepIndex >= 0 ? stepIndex : nil,
            action: approved ? .approve : .deny
        )
        #else
        _ = (cascadeId, stepIndex, approved)
        #endif
    }

    static func dispatchStop(cascadeId: String) async {
        #if !ANTIGRAVITY_LIVE_ACTIVITY_EXTENSION
        await LiveActivityCoordinator.shared.performIntentAction(
            cascadeId: cascadeId,
            stepIndex: nil,
            action: .stop
        )
        #else
        _ = cascadeId
        #endif
    }
}

// MARK: - Design System Palette Bridge (Stage 1 SSOT — Zero Hardcoded Hexes)

private enum LiveActivityStyle {
    static let islandBlack = Color.black
    static let lockCardTint = PocketIonPalette.bubbleDark.swiftUIColor.opacity(0.92)
    static let commandBoxFill = PocketIonPalette.drawerSheetDark.swiftUIColor
    static let denyButtonFill = PocketIonPalette.selectedModelCardDark.swiftUIColor
    static let allowButtonFill = PocketIonPalette.inkDark.swiftUIColor
    static let allowButtonInk = PocketIonPalette.canvasDark.swiftUIColor

    static let inkPrimary = PocketIonPalette.inkDark.swiftUIColor
    static let inkBody = PocketIonPalette.bodyDark.swiftUIColor
    static let inkSecondary = PocketIonPalette.secondaryDark.swiftUIColor
    static let brandStroke = PocketIonPalette.brandRingStrokeDark.swiftUIColor

    static let ionBlue = PocketIonPalette.ionBlueDark.swiftUIColor
    static let amber = PocketIonPalette.amberDark.swiftUIColor
    static let emerald = PocketIonPalette.emeraldDark.swiftUIColor
    static let coral = PocketIonPalette.coralDarkSwatch.swiftUIColor

    static let hairline = PocketIonPalette.hairlineDark.swiftUIColor
    static let segmentTrack = Color.white.opacity(0.16)
    static let showcaseCanvas = PocketIonPalette.canvasDark.swiftUIColor
    static let showcaseTileBg = PocketIonPalette.drawerSheetDark.swiftUIColor
}

private enum LiveActivityLocale {
    static func isChinese(preferredLanguageCode: String? = nil) -> Bool {
        SharedAppGroupLanguageStore.resolveIsChinese(explicitLanguageTag: preferredLanguageCode)
    }

    static func t(_ en: String, _ zh: String, isChinese: Bool) -> String {
        isChinese ? zh : en
    }
}

// MARK: - Shared Live Activity Primitives (3-State Segmented Bar & Tabular Timer)

/// Board `141` 7-segment progress bar (`4pt` height, `3pt` gap, `r=2pt`):
/// - Completed steps (`0..<filled`): Ion Blue `#8EB4FF`
/// - Active current step: `#F2B866` Amber (waiting) or `#F0F1F4` light ink (running)
/// - Remaining steps: `white @ 16%`
private struct LiveActivitySegmentedBar: View {
    let segmentCount: Int
    let filledCount: Int
    let activeIndex: Int?
    let activeColor: Color
    let completedColor: Color

    var body: some View {
        HStack(spacing: PocketIonMetrics.Progress.stepSegmentGap) {
            ForEach(0..<max(1, segmentCount), id: \.self) { index in
                RoundedRectangle(cornerRadius: PocketIonSpacing.s2, style: .continuous)
                    .fill(color(for: index))
                    .frame(height: PocketIonMetrics.Progress.stepSegmentHeight)
            }
        }
        .accessibilityHidden(true)
    }

    private func color(for index: Int) -> Color {
        if index < filledCount {
            return completedColor
        }
        if let activeIndex, index == activeIndex {
            return activeColor
        }
        return LiveActivityStyle.segmentTrack
    }
}

private enum DynamicIslandExpandedLayout {
    static let stackSpacing: CGFloat = 8
    static let commandStackSpacing: CGFloat = 4
    static let headerSpacing: CGFloat = 1
    static let titleFontSize: CGFloat = 14
    static let subtitleFontSize: CGFloat = 11.5
    static let statusFontSize: CGFloat = 12
    static let commandFontSize: CGFloat = 11.5
    static let commandHorizontalPadding: CGFloat = 8
    static let commandVerticalPadding: CGFloat = 2
    static let commandCornerRadius: CGFloat = 7
    static let buttonFontSize: CGFloat = 13
    static let buttonHorizontalPadding: CGFloat = 14
    static let buttonHeight: CGFloat = 30
}

private struct LiveActivityElapsedLabel: View {
    let state: AntigravityActivityAttributes.ContentState
    let isStale: Bool

    var body: some View {
        Group {
            if state.shouldShowLiveTimer(isStale: isStale), let startedAt = state.startedAt {
                // Bound the interval to ActivityKit's 12-hour lifespan instead of `Date.distantFuture`.
                let boundedEnd = startedAt.addingTimeInterval(12 * 3600)
                Text(timerInterval: startedAt...boundedEnd, countsDown: false)
                    .multilineTextAlignment(.trailing)
            } else {
                Text(state.formattedElapsed)
            }
        }
        .font(.system(size: 13, weight: .regular, design: .monospaced))
        .monospacedDigit()
        .foregroundStyle(LiveActivityStyle.inkSecondary)
        .lineLimit(1)
        .frame(maxWidth: 64, alignment: .trailing)
    }
}

/// Native WidgetKit-safe compact running indicator (Board `141` Expanded Running):
/// `ProgressView()` animates smoothly inside ActivityKit; Reduce Motion degrades to static open arc.
private struct LiveActivityRunningIndicator: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        if reduceMotion {
            Circle()
                .trim(from: 0.08, to: 0.78)
                .stroke(
                    LiveActivityStyle.brandStroke,
                    style: StrokeStyle(lineWidth: 1.8, lineCap: .round)
                )
                .frame(width: 12, height: 12)
        } else {
            ProgressView()
                .progressViewStyle(.circular)
                .controlSize(.mini)
                .tint(LiveActivityStyle.brandStroke)
                .frame(width: 14, height: 14)
        }
    }
}

/// Adaptive Minimal Dynamic Island mark (`22pt` in `36.67pt`/`45pt` slot, `18pt` in `28pt` limited slot — Board `141`).
private struct LiveActivityMinimalMark: View {
    let phase: AntigravityActivityAttributes.Phase
    let isStale: Bool
    let isJustAllowed: Bool

    var body: some View {
        let effectivePhase: AntigravityActivityAttributes.Phase = isJustAllowed ? .completed : phase
        ViewThatFits(in: .horizontal) {
            PocketIonLiveStatusMark(
                phase: effectivePhase,
                size: 22,
                isOfflineOrStale: isStale,
                usesCompactDotHalo: true
            )
            PocketIonLiveStatusMark(
                phase: effectivePhase,
                size: 18,
                isOfflineOrStale: isStale,
                usesCompactDotHalo: true
            )
        }
    }
}

/// Compact trailing view respecting 393-class `52.33pt` HIG width (`<= 3 glyphs` — Board `141` & `156`).
private struct LiveActivityCompactTrailingView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let state: AntigravityActivityAttributes.ContentState
    let isStale: Bool
    let isZh: Bool

    var body: some View {
        if isStale && state.phase != .completed && state.phase != .failed {
            Text(state.effectiveCompactTrailingText(isChinese: isZh, isStale: true) ?? "1")
                .font(.system(size: 14, weight: .semibold, design: .monospaced))
                .monospacedDigit()
                .foregroundStyle(LiveActivityStyle.inkSecondary)
                .lineLimit(1)
        } else if state.isJustAllowed == true || state.phase == .completed {
            Image(systemName: "checkmark")
                .font(.system(size: 15, weight: .bold))
                .foregroundStyle(LiveActivityStyle.emerald)
                .accessibilityLabel(LiveActivityLocale.t("Done", "已完成", isChinese: isZh))
        } else if state.phase == .waitingApproval {
            ZStack {
                Circle()
                    .fill(LiveActivityStyle.amber.opacity(0.18))
                    .frame(width: 24, height: 24)
                Image(systemName: "terminal.fill")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(LiveActivityStyle.amber)
            }
            .accessibilityLabel(LiveActivityLocale.t("Needs approval", "需要批准", isChinese: isZh))
        } else if state.phase == .failed {
            Circle()
                .fill(LiveActivityStyle.coral)
                .frame(width: 8, height: 8)
                .accessibilityLabel(LiveActivityLocale.t("Failed", "失败", isChinese: isZh))
        } else if let text = state.compactTrailingText(isChinese: isZh) {
            Text(text)
                .font(.system(size: 14, weight: .semibold, design: .monospaced))
                .monospacedDigit()
                .foregroundStyle(LiveActivityStyle.inkPrimary)
                .lineLimit(1)
                .contentTransition(reduceMotion ? .identity : .numericText())
        } else {
            Circle()
                .fill(LiveActivityStyle.brandStroke.opacity(0.85))
                .frame(width: 6, height: 6)
                .accessibilityLabel(LiveActivityLocale.t("Running", "运行中", isChinese: isZh))
        }
    }
}

// MARK: - WidgetKit ActivityConfiguration (`AntigravityLiveActivityWidget` — Board 141 & 156)

#if canImport(WidgetKit) && canImport(ActivityKit)
public struct AntigravityLiveActivityWidget: Widget {
    public init() {}

    public var body: some WidgetConfiguration {
        ActivityConfiguration(for: AntigravityActivityAttributes.self) { context in
            let focusCascadeId = context.state.focusCascadeId ?? context.attributes.cascadeId
            AntigravityLiveActivityView(
                attributes: context.attributes,
                state: context.state,
                isStale: context.isStale
            )
            .activityBackgroundTint(LiveActivityStyle.lockCardTint)
            .activitySystemActionForegroundColor(LiveActivityStyle.inkPrimary)
            .widgetURL(URL(string: "pocketion://cascade/\(focusCascadeId)"))
        } dynamicIsland: { context in
            let isZh = LiveActivityLocale.isChinese(preferredLanguageCode: context.state.preferredLanguageCode)
            let isStale = context.isStale && context.state.phase != .completed && context.state.phase != .failed
            let isJustAllowed = context.state.isJustAllowed == true
            let focusCascadeId = context.state.focusCascadeId ?? context.attributes.cascadeId
            let focusTitle = context.state.focusTitle ?? context.attributes.cascadeTitle
            let effectivePhase: AntigravityActivityAttributes.Phase = isJustAllowed ? .completed : context.state.phase

            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    PocketIonLiveStatusMark(
                        phase: effectivePhase,
                        size: 28,
                        isOfflineOrStale: isStale,
                        usesCompactDotHalo: false
                    )
                    .padding(.leading, PocketIonSpacing.s4)
                }

                DynamicIslandExpandedRegion(.trailing) {
                    LiveActivityElapsedLabel(state: context.state, isStale: isStale)
                        .padding(.trailing, PocketIonSpacing.s4)
                }

                DynamicIslandExpandedRegion(.bottom) {
                    expandedBottomBody(
                        attributes: context.attributes,
                        state: context.state,
                        focusCascadeId: focusCascadeId,
                        focusTitle: focusTitle,
                        isStale: isStale,
                        isJustAllowed: isJustAllowed,
                        isZh: isZh
                    )
                }
            } compactLeading: {
                PocketIonLiveStatusMark(
                    phase: effectivePhase,
                    size: 22,
                    isOfflineOrStale: isStale,
                    usesCompactDotHalo: true
                )
                .frame(maxWidth: .infinity, alignment: .trailing)
                .padding(.leading, PocketIonSpacing.s4)
            } compactTrailing: {
                LiveActivityCompactTrailingView(
                    state: context.state,
                    isStale: isStale,
                    isZh: isZh
                )
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.trailing, PocketIonSpacing.s4)
            } minimal: {
                LiveActivityMinimalMark(
                    phase: context.state.phase,
                    isStale: isStale,
                    isJustAllowed: isJustAllowed
                )
            }
            .widgetURL(URL(string: "pocketion://cascade/\(focusCascadeId)"))
            .keylineTint(keylineColor(for: effectivePhase, isStale: isStale))
        }
        .supplementalActivityFamilies([.small])
    }

    private func keylineColor(
        for phase: AntigravityActivityAttributes.Phase,
        isStale: Bool
    ) -> Color {
        if isStale { return LiveActivityStyle.inkSecondary }
        switch phase {
        case .waitingApproval: return LiveActivityStyle.amber
        case .completed: return LiveActivityStyle.emerald
        case .failed: return LiveActivityStyle.coral
        case .running: return LiveActivityStyle.hairline
        }
    }

    @ViewBuilder
    private func expandedBottomBody(
        attributes: AntigravityActivityAttributes,
        state: AntigravityActivityAttributes.ContentState,
        focusCascadeId: String,
        focusTitle: String,
        isStale: Bool,
        isJustAllowed: Bool,
        isZh: Bool
    ) -> some View {
        let subtitleLine = "\(attributes.workspaceName) · \(attributes.hostName)"

        if isStale {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    Text(focusTitle)
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(LiveActivityStyle.inkPrimary)
                        .lineLimit(1)
                    Text(LiveActivityLocale.t(
                        "Not live in background · Tap to check",
                        "后台未实时同步 · 轻点查看最新状态",
                        isChinese: isZh
                    ))
                    .font(.system(size: 12))
                    .foregroundStyle(LiveActivityStyle.inkSecondary)
                    .lineLimit(1)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, PocketIonSpacing.s4)
            .padding(.bottom, PocketIonSpacing.s4)
        } else if state.phase == .waitingApproval && !isJustAllowed {
            // Board 141: Expanded · needs you — keep strictly within Running's proven <= 81pt .bottom budget
            // and match Lock Screen's finite-width Button(intent:) structure (no infinite-width button labels
            // or 4-row vertical overflow that causes SpringBoard to drop .trailing/.bottom into pure black).
            let visibleCommand = state.dynamicIslandVisibleCommand
            VStack(
                alignment: .leading,
                spacing: visibleCommand == nil
                    ? DynamicIslandExpandedLayout.stackSpacing
                    : DynamicIslandExpandedLayout.commandStackSpacing
            ) {
                if let visibleCommand {
                    Text(focusTitle)
                        .font(.system(size: DynamicIslandExpandedLayout.titleFontSize, weight: .semibold))
                        .foregroundStyle(LiveActivityStyle.inkPrimary)
                        .lineLimit(1)
                        .frame(maxWidth: .infinity, alignment: .leading)

                    Text(visibleCommand)
                        .font(.system(size: DynamicIslandExpandedLayout.commandFontSize, weight: .regular, design: .monospaced))
                        .foregroundStyle(LiveActivityStyle.inkBody)
                        .lineLimit(1)
                        .padding(.horizontal, DynamicIslandExpandedLayout.commandHorizontalPadding)
                        .padding(.vertical, DynamicIslandExpandedLayout.commandVerticalPadding)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(LiveActivityStyle.commandBoxFill)
                        .clipShape(RoundedRectangle(cornerRadius: DynamicIslandExpandedLayout.commandCornerRadius, style: .continuous))
                } else {
                    VStack(alignment: .leading, spacing: DynamicIslandExpandedLayout.headerSpacing) {
                        Text(focusTitle)
                            .font(.system(size: DynamicIslandExpandedLayout.titleFontSize, weight: .semibold))
                            .foregroundStyle(LiveActivityStyle.inkPrimary)
                            .lineLimit(1)
                        Text(subtitleLine)
                            .font(.system(size: DynamicIslandExpandedLayout.subtitleFontSize))
                            .foregroundStyle(LiveActivityStyle.inkSecondary)
                            .lineLimit(1)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }

                // Compact CTA row matching Lock Screen's proven finite-width Button(intent:) layout.
                HStack(alignment: .center, spacing: PocketIonSpacing.s8) {
                    if visibleCommand != nil {
                        Text(subtitleLine)
                            .font(.system(size: DynamicIslandExpandedLayout.subtitleFontSize))
                            .foregroundStyle(LiveActivityStyle.inkSecondary)
                            .lineLimit(1)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    } else {
                        Text(LiveActivityLocale.t("Needs approval", "需要确认", isChinese: isZh))
                            .font(.system(size: DynamicIslandExpandedLayout.statusFontSize, weight: .medium))
                            .foregroundStyle(LiveActivityStyle.amber)
                            .lineLimit(1)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }

                    Button(intent: DenyWaitingStepIntent(
                        cascadeId: focusCascadeId,
                        stepIndex: state.pendingApprovalStepIndex ?? -1
                    )) {
                        Text(LiveActivityLocale.t("Deny", "拒绝", isChinese: isZh))
                            .font(.system(size: DynamicIslandExpandedLayout.buttonFontSize, weight: .semibold))
                            .foregroundStyle(LiveActivityStyle.inkPrimary)
                            .padding(.horizontal, DynamicIslandExpandedLayout.buttonHorizontalPadding)
                            .frame(height: DynamicIslandExpandedLayout.buttonHeight)
                            .background(LiveActivityStyle.denyButtonFill)
                            .clipShape(Capsule())
                            .contentShape(Capsule())
                    }
                    .buttonStyle(.plain)

                    Button(intent: ApproveWaitingStepIntent(
                        cascadeId: focusCascadeId,
                        stepIndex: state.pendingApprovalStepIndex ?? -1
                    )) {
                        HStack(spacing: PocketIonSpacing.s6) {
                            Image(systemName: "checkmark")
                                .font(.system(size: 12, weight: .bold))
                            Text(LiveActivityLocale.t("Allow", "允许", isChinese: isZh))
                                .font(.system(size: DynamicIslandExpandedLayout.buttonFontSize, weight: .semibold))
                        }
                        .foregroundStyle(LiveActivityStyle.allowButtonInk)
                        .padding(.horizontal, DynamicIslandExpandedLayout.buttonHorizontalPadding)
                        .frame(height: DynamicIslandExpandedLayout.buttonHeight)
                        .background(LiveActivityStyle.allowButtonFill)
                        .clipShape(Capsule())
                        .contentShape(Capsule())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(LiveActivityLocale.t("Allow command", "允许执行命令", isChinese: isZh))
                }
            }
            .padding(.horizontal, PocketIonSpacing.s4)
            .padding(.bottom, PocketIonSpacing.s4)
        } else if state.phase == .running || isJustAllowed {
            // Board 141: Expanded · running ("Stop lives in the app, not on the island")
            VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                VStack(alignment: .leading, spacing: 1) {
                    Text(focusTitle)
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(LiveActivityStyle.inkPrimary)
                        .lineLimit(1)
                    Text(subtitleLine)
                        .font(.system(size: 12))
                        .foregroundStyle(LiveActivityStyle.inkSecondary)
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                HStack(spacing: PocketIonSpacing.s8) {
                    if isJustAllowed {
                        Image(systemName: "checkmark")
                            .font(.system(size: 12, weight: .bold))
                            .foregroundStyle(LiveActivityStyle.emerald)
                    } else {
                        LiveActivityRunningIndicator()
                    }

                    Text(
                        isJustAllowed
                            ? LiveActivityLocale.t("Allowed", "已允许", isChinese: isZh)
                            : state.localizedToolAction(isChinese: isZh)
                    )
                    .font(.system(size: 12.5, weight: .regular, design: .monospaced))
                    .foregroundStyle(LiveActivityStyle.inkBody)
                    .lineLimit(1)

                    Spacer(minLength: PocketIonSpacing.s6)

                    if let stepCounter = state.expandedStepCounterLabel(isChinese: isZh) {
                        Text(stepCounter)
                            .font(.system(size: 12.5, weight: .regular))
                            .monospacedDigit()
                            .foregroundStyle(LiveActivityStyle.inkSecondary)
                            .lineLimit(1)
                    }
                }

                LiveActivitySegmentedBar(
                    segmentCount: state.displaySegmentCount,
                    filledCount: state.displayFilledSegments,
                    activeIndex: state.displayActiveSegmentIndex,
                    activeColor: LiveActivityStyle.brandStroke,
                    completedColor: LiveActivityStyle.ionBlue
                )
            }
            .padding(.horizontal, PocketIonSpacing.s4)
            .padding(.bottom, PocketIonSpacing.s4)
        } else {
            // Completed or Failed compact expanded state
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                VStack(alignment: .leading, spacing: 1) {
                    Text(focusTitle)
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(LiveActivityStyle.inkPrimary)
                        .lineLimit(1)
                    Text(subtitleLine)
                        .font(.system(size: 12))
                        .foregroundStyle(LiveActivityStyle.inkSecondary)
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                HStack(spacing: PocketIonSpacing.s6) {
                    if state.phase == .completed {
                        Image(systemName: "checkmark")
                            .font(.system(size: 12, weight: .bold))
                            .foregroundStyle(LiveActivityStyle.emerald)
                        Text(LiveActivityLocale.t("Done", "已完成", isChinese: isZh))
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(LiveActivityStyle.emerald)
                    } else {
                        Circle()
                            .fill(LiveActivityStyle.coral)
                            .frame(width: 7, height: 7)
                        Text(LiveActivityLocale.t("Failed · Open PocketIon to inspect", "运行失败 · 打开 PocketIon 查看", isChinese: isZh))
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(LiveActivityStyle.inkSecondary)
                            .lineLimit(1)
                    }
                    Spacer(minLength: 0)
                }
            }
            .padding(.horizontal, PocketIonSpacing.s4)
            .padding(.bottom, PocketIonSpacing.s4)
        }
    }
}
#endif

// MARK: - Lock Screen (Single & Grouped Multi-Agent) & Apple Watch Smart Stack (`AntigravityLiveActivityView`)

public struct AntigravityLiveActivityView: View {
    public let attributes: AntigravityActivityAttributes
    public let state: AntigravityActivityAttributes.ContentState
    public let isStale: Bool

    #if canImport(WidgetKit) && canImport(ActivityKit)
    @Environment(\.activityFamily) private var activityFamily
    #endif

    public init(
        attributes: AntigravityActivityAttributes,
        state: AntigravityActivityAttributes.ContentState,
        isStale: Bool = false
    ) {
        self.attributes = attributes
        self.state = state
        self.isStale = isStale
    }

    private var effectiveStale: Bool {
        isStale && state.phase != .completed && state.phase != .failed
    }

    public var body: some View {
        #if canImport(WidgetKit) && canImport(ActivityKit)
        if activityFamily == .small {
            watchSmartStackBody
        } else if state.isGroupedMultiAgentLockScreen {
            lockScreenMultiAgentBody
        } else {
            lockScreenSingleAgentBody
        }
        #else
        if state.isGroupedMultiAgentLockScreen {
            lockScreenMultiAgentBody
        } else {
            lockScreenSingleAgentBody
        }
        #endif
    }

    // MARK: Lock Screen · One Agent (Board 141 — <= 160pt, 14pt margins, ZERO raw commands)

    private var lockScreenSingleAgentBody: some View {
        let isZh = LiveActivityLocale.isChinese(preferredLanguageCode: state.preferredLanguageCode)
        let focusTitle = state.focusTitle ?? attributes.cascadeTitle
        let focusCascadeId = state.focusCascadeId ?? attributes.cascadeId
        let isJustAllowed = state.isJustAllowed == true
        let effectivePhase: AntigravityActivityAttributes.Phase = isJustAllowed ? .completed : state.phase
        let subtitleLine = "\(attributes.workspaceName) · \(attributes.hostName)"

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
            HStack(spacing: PocketIonSpacing.s10) {
                PocketIonLiveStatusMark(
                    phase: effectivePhase,
                    size: 32,
                    isOfflineOrStale: effectiveStale,
                    usesCompactDotHalo: false
                )

                VStack(alignment: .leading, spacing: 1) {
                    Text(focusTitle)
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(LiveActivityStyle.inkPrimary)
                        .lineLimit(1)
                    Text(subtitleLine)
                        .font(.system(size: 12))
                        .foregroundStyle(LiveActivityStyle.inkSecondary)
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                LiveActivityElapsedLabel(state: state, isStale: effectiveStale)
            }

            if state.phase == .running || state.phase == .waitingApproval || state.phase == .completed {
                LiveActivitySegmentedBar(
                    segmentCount: state.displaySegmentCount,
                    filledCount: state.displayFilledSegments,
                    activeIndex: state.displayActiveSegmentIndex,
                    activeColor: state.phase == .waitingApproval
                        ? LiveActivityStyle.amber
                        : LiveActivityStyle.brandStroke,
                    completedColor: state.phase == .completed
                        ? LiveActivityStyle.emerald
                        : LiveActivityStyle.ionBlue
                )
            }

            if state.phase == .waitingApproval && !effectiveStale && !isJustAllowed {
                HStack(alignment: .center, spacing: PocketIonSpacing.s8) {
                    Text(state.lockScreenDetailSubtitle(
                        hostName: attributes.hostName,
                        isChinese: isZh,
                        isStale: false
                    ))
                    .font(.system(size: 12, weight: .regular))
                    .foregroundStyle(LiveActivityStyle.inkSecondary)
                    .lineSpacing(1.5)
                    .lineLimit(2)
                    .frame(maxWidth: .infinity, alignment: .leading)

                    Button(intent: DenyWaitingStepIntent(
                        cascadeId: focusCascadeId,
                        stepIndex: state.pendingApprovalStepIndex ?? -1
                    )) {
                        Text(LiveActivityLocale.t("Deny", "拒绝", isChinese: isZh))
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(LiveActivityStyle.inkPrimary)
                            .padding(.horizontal, PocketIonSpacing.s14)
                            .frame(height: 34)
                            .background(LiveActivityStyle.denyButtonFill)
                            .clipShape(Capsule())
                            .contentShape(Capsule())
                    }
                    .buttonStyle(.plain)

                    Button(intent: ApproveWaitingStepIntent(
                        cascadeId: focusCascadeId,
                        stepIndex: state.pendingApprovalStepIndex ?? -1
                    )) {
                        HStack(spacing: PocketIonSpacing.s6) {
                            Image(systemName: "checkmark")
                                .font(.system(size: 12.5, weight: .bold))
                            Text(LiveActivityLocale.t("Allow", "允许", isChinese: isZh))
                                .font(.system(size: 13, weight: .semibold))
                        }
                        .foregroundStyle(LiveActivityStyle.allowButtonInk)
                        .padding(.horizontal, PocketIonSpacing.s14)
                        .frame(height: 34)
                        .background(LiveActivityStyle.allowButtonFill)
                        .clipShape(Capsule())
                        .contentShape(Capsule())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(LiveActivityLocale.t("Allow command", "允许执行命令", isChinese: isZh))
                }
            } else {
                Text(state.lockScreenDetailSubtitle(
                    hostName: attributes.hostName,
                    isChinese: isZh,
                    isStale: effectiveStale
                ))
                .font(.system(size: 12, weight: .regular))
                .foregroundStyle(
                    state.phase == .completed
                        ? LiveActivityStyle.emerald
                        : (state.phase == .failed ? LiveActivityStyle.coral : LiveActivityStyle.inkSecondary)
                )
                .lineLimit(1)
            }
        }
        .padding(PocketIonSpacing.s14)
        .background(LiveActivityStyle.lockCardTint)
    }

    // MARK: Lock Screen · Several Agents Grouped (Board 141 — <= 160pt, 36pt inset divider)

    private var lockScreenMultiAgentBody: some View {
        let isZh = LiveActivityLocale.isChinese(preferredLanguageCode: state.preferredLanguageCode)
        let agents = Array((state.topAgents ?? []).prefix(2))
        let headerSummary = state.portfolioSummaryLabel(isChinese: isZh)
            ?? LiveActivityLocale.t("Active agents", "运行中任务", isChinese: isZh)

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
            HStack(spacing: PocketIonSpacing.s8) {
                AntigravityBrandMonochromeMark(
                    tint: LiveActivityStyle.brandStroke,
                    size: 15
                )
                Text("PocketIon · \(headerSummary)")
                    .font(.system(size: 12, weight: .regular))
                    .foregroundStyle(LiveActivityStyle.inkSecondary)
                    .lineLimit(1)
                Spacer(minLength: 0)
            }
            .padding(.bottom, PocketIonSpacing.s2)

            ForEach(Array(agents.enumerated()), id: \.element.id) { index, agent in
                if index > 0 {
                    Rectangle()
                        .fill(LiveActivityStyle.hairline)
                        .frame(height: 1)
                        .padding(.leading, 36)
                }
                multiAgentRow(agent, isZh: isZh)
            }
        }
        .padding(.horizontal, PocketIonSpacing.s14)
        .padding(.vertical, PocketIonSpacing.s12)
        .background(LiveActivityStyle.lockCardTint)
    }

    private func multiAgentRow(_ agent: AntigravityActivityAttributes.AgentSummaryItem, isZh: Bool) -> some View {
        let destination = URL(string: "pocketion://cascade/\(agent.id)") ?? URL(string: "pocketion://home")!
        return HStack(spacing: PocketIonSpacing.s10) {
            PocketIonLiveStatusMark(
                phase: agent.phase,
                size: 26,
                isOfflineOrStale: effectiveStale,
                usesCompactDotHalo: true
            )

            VStack(alignment: .leading, spacing: 1) {
                Text(agent.title)
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(LiveActivityStyle.inkPrimary)
                    .lineLimit(1)
                Text(agent.subtitle)
                    .font(.system(size: 12))
                    .foregroundStyle(LiveActivityStyle.inkSecondary)
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            if agent.phase == .waitingApproval && !effectiveStale {
                Link(destination: destination) {
                    Text(LiveActivityLocale.t("Review", "查看", isChinese: isZh))
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(LiveActivityStyle.allowButtonInk)
                        .padding(.horizontal, PocketIonSpacing.s12)
                        .frame(height: 32)
                        .background(LiveActivityStyle.allowButtonFill)
                        .clipShape(Capsule())
                }
            } else {
                Text(agent.trailingLabel)
                    .font(.system(size: 12, weight: .regular, design: .monospaced))
                    .monospacedDigit()
                    .foregroundStyle(LiveActivityStyle.inkSecondary)
                    .lineLimit(1)
            }
        }
        .frame(minHeight: 40)
    }

    // MARK: Apple Watch Smart Stack (`.supplementalActivityFamilies([.small])` — privacy-safe)

    private var watchSmartStackBody: some View {
        let isZh = LiveActivityLocale.isChinese(preferredLanguageCode: state.preferredLanguageCode)
        let focusTitle = state.focusTitle ?? attributes.cascadeTitle
        let badgeText: String = {
            if effectiveStale {
                return LiveActivityLocale.t("Offline", "离线", isChinese: isZh)
            }
            switch state.phase {
            case .waitingApproval:
                return LiveActivityLocale.t("Needs you", "等你处理", isChinese: isZh)
            case .completed:
                return LiveActivityLocale.t("Done", "已完成", isChinese: isZh)
            case .failed:
                return LiveActivityLocale.t("Failed", "失败", isChinese: isZh)
            case .running:
                return state.compactTrailingText(isChinese: isZh) ?? LiveActivityLocale.t("Running", "运行中", isChinese: isZh)
            }
        }()

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
            HStack(spacing: PocketIonSpacing.s6) {
                PocketIonLiveStatusMark(
                    phase: state.phase,
                    size: 18,
                    isOfflineOrStale: effectiveStale,
                    usesCompactDotHalo: true
                )
                Text(badgeText)
                    .font(.system(size: 11, weight: .bold))
                    .foregroundStyle(
                        state.phase == .waitingApproval
                            ? LiveActivityStyle.amber
                            : (state.phase == .completed ? LiveActivityStyle.emerald : LiveActivityStyle.inkSecondary)
                    )
                    .lineLimit(1)
                Spacer(minLength: PocketIonSpacing.s2)
            }

            Text(focusTitle)
                .font(.system(size: 13.5, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
                .lineLimit(1)

            Text(state.lockScreenDetailSubtitle(
                hostName: attributes.hostName,
                isChinese: isZh,
                isStale: effectiveStale
            ).replacingOccurrences(of: "\n", with: " · "))
            .font(.system(size: 11))
            .foregroundStyle(LiveActivityStyle.inkSecondary)
            .lineLimit(1)
        }
        .padding(.horizontal, PocketIonSpacing.s10)
        .padding(.vertical, PocketIonSpacing.s8)
        .background(LiveActivityStyle.lockCardTint)
    }
}

// MARK: - UE13 v2 Showcase Spec Board (Board 141 1:1 — Preserves All 7 ESDD Accessibility IDs)

/// Renders all 7 `UE13_LIVE_ACTIVITY_SPEC` states aligned 1:1 to Board `141` (`/tmp/pocketion_ue_v2/docs_ue/system/v2-live-activity.png`):
/// 1. `di-compact-running` (`22pt` mark + white `14pt` mono `4/7`)
/// 2. `di-compact-waiting` (`22pt` mark w/ amber dot + `24×24` amber terminal badge)
/// 3. `di-minimal-ring` (`36.67pt` / `28pt` limited PocketIon mark w/ amber dot)
/// 4. `di-compact-done` (`22pt` emerald ring mark + `18pt` emerald checkmark)
/// 5. `di-expanded-running` (NO Stop/Open buttons; `12pt` spinner + `go test ./internal/...` + `5 of 7` + 3-state 7-seg bar)
/// 6. `di-expanded-waiting` (`84pt` `#232427` `Deny` + flex Porcelain `#F4F5F6`/`#08090A` `Allow`)
/// 7. `lockscreen-multi-agent-card` (`PocketIon · 2 running · 1 needs you`, privacy-safe rows, `36pt`-inset divider, Porcelain `Review` pill)
public struct AntigravityLiveActivitySpecShowcaseView: View {
    @State private var isWaitingApproved: Bool = false

    public init() {}

    public init(store: AntigravitySessionStore) {}

    public var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
                specHeader

                LazyVGrid(
                    columns: [
                        GridItem(.flexible(), spacing: PocketIonSpacing.s10, alignment: .top),
                        GridItem(.flexible(), spacing: PocketIonSpacing.s10, alignment: .top)
                    ],
                    spacing: PocketIonSpacing.s10
                ) {
                    compactRunningTile
                    compactWaitingTile
                    minimalRingTile
                    compactDoneTile
                }

                expandedRunningTile
                expandedWaitingTile
                lockScreenSingleAgentTile
                lockScreenMultiAgentTile
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s12)
        }
        .background(LiveActivityStyle.showcaseCanvas.ignoresSafeArea())
    }

    private var specHeader: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            HStack(alignment: .center) {
                Text("Live Activity · Dynamic Island")
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(LiveActivityStyle.inkPrimary)
                Spacer(minLength: PocketIonSpacing.s8)
                HStack(spacing: PocketIonSpacing.s10) {
                    legendItem(color: LiveActivityStyle.brandStroke, label: "Running")
                    legendItem(color: LiveActivityStyle.amber, label: "Needs you")
                    legendItem(color: LiveActivityStyle.emerald, label: "Done")
                }
            }
            Text("Designed to 393×852 HIG budgets first (compact 52.33pt, expanded & Lock Screen 371×84–160pt). Commands stay hidden on Lock Screen.")
                .font(.system(size: 12))
                .foregroundStyle(LiveActivityStyle.inkSecondary)
                .lineLimit(2)
        }
    }

    private func legendItem(color: Color, label: String) -> some View {
        HStack(spacing: PocketIonSpacing.s4) {
            Circle()
                .fill(color)
                .frame(width: 7, height: 7)
            Text(label)
                .font(.system(size: 11, weight: .medium))
                .foregroundStyle(LiveActivityStyle.inkSecondary)
        }
    }

    // MARK: 1. Compact Running (`di-compact-running`)

    private var compactRunningTile: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            ZStack {
                RoundedRectangle(cornerRadius: PocketIonRadii.iconBadge, style: .continuous)
                    .fill(LiveActivityStyle.showcaseTileBg)
                    .frame(height: 54)

                HStack {
                    PocketIonLiveStatusMark(phase: .running, size: 22)
                    Spacer()
                    Text("4/7")
                        .font(.system(size: 14, weight: .semibold, design: .monospaced))
                        .foregroundStyle(LiveActivityStyle.inkPrimary)
                }
                .padding(.horizontal, PocketIonSpacing.s12)
                .frame(width: 158, height: 36.67)
                .background(LiveActivityStyle.islandBlack)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(LiveActivityStyle.hairline, lineWidth: 1))
            }
            .accessibilityIdentifier("di-compact-running")

            Text("Compact · Running")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
            Text("22pt mark snug to camera · white 14pt mono 4/7")
                .font(.system(size: 11))
                .foregroundStyle(LiveActivityStyle.inkSecondary)
                .lineLimit(2)
        }
    }

    // MARK: 2. Compact Waiting (`di-compact-waiting`)

    private var compactWaitingTile: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            ZStack {
                RoundedRectangle(cornerRadius: PocketIonRadii.iconBadge, style: .continuous)
                    .fill(LiveActivityStyle.showcaseTileBg)
                    .frame(height: 54)

                HStack {
                    PocketIonLiveStatusMark(phase: .waitingApproval, size: 22, usesCompactDotHalo: true)
                    Spacer()
                    ZStack {
                        Circle()
                            .fill(LiveActivityStyle.amber.opacity(0.18))
                            .frame(width: 24, height: 24)
                        Image(systemName: "terminal.fill")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(LiveActivityStyle.amber)
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s12)
                .frame(width: 158, height: 36.67)
                .background(LiveActivityStyle.islandBlack)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(LiveActivityStyle.hairline, lineWidth: 1))
            }
            .accessibilityIdentifier("di-compact-waiting")

            Text("Compact · Needs you")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
            Text("Amber gap dot · 24pt terminal badge (never words)")
                .font(.system(size: 11))
                .foregroundStyle(LiveActivityStyle.inkSecondary)
                .lineLimit(2)
        }
    }

    // MARK: 3. Minimal Coexistence Ring (`di-minimal-ring`)

    private var minimalRingTile: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            ZStack {
                RoundedRectangle(cornerRadius: PocketIonRadii.iconBadge, style: .continuous)
                    .fill(LiveActivityStyle.showcaseTileBg)
                    .frame(height: 54)

                HStack(spacing: PocketIonSpacing.s12) {
                    ZStack {
                        Circle()
                            .fill(LiveActivityStyle.islandBlack)
                            .frame(width: 36.67, height: 36.67)
                            .overlay(Circle().stroke(LiveActivityStyle.hairline, lineWidth: 1))
                        PocketIonLiveStatusMark(phase: .waitingApproval, size: 22, usesCompactDotHalo: true)
                    }

                    ZStack {
                        Circle()
                            .fill(LiveActivityStyle.islandBlack)
                            .frame(width: 28, height: 28)
                            .overlay(Circle().stroke(LiveActivityStyle.hairline, lineWidth: 1))
                        PocketIonLiveStatusMark(phase: .waitingApproval, size: 18, usesCompactDotHalo: true)
                    }
                }
            }
            .accessibilityIdentifier("di-minimal-ring")

            Text("Minimal & 28pt limited")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
            Text("22pt standard · 18pt when width is limited")
                .font(.system(size: 11))
                .foregroundStyle(LiveActivityStyle.inkSecondary)
                .lineLimit(2)
        }
    }

    // MARK: 4. Compact Done (`di-compact-done`)

    private var compactDoneTile: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            ZStack {
                RoundedRectangle(cornerRadius: PocketIonRadii.iconBadge, style: .continuous)
                    .fill(LiveActivityStyle.showcaseTileBg)
                    .frame(height: 54)

                HStack {
                    PocketIonLiveStatusMark(phase: .completed, size: 22)
                    Spacer()
                    Image(systemName: "checkmark")
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(LiveActivityStyle.emerald)
                }
                .padding(.horizontal, PocketIonSpacing.s12)
                .frame(width: 158, height: 36.67)
                .background(LiveActivityStyle.islandBlack)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(LiveActivityStyle.hairline, lineWidth: 1))
            }
            .accessibilityIdentifier("di-compact-done")

            Text("Compact · Done")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
            Text("Emerald ring + check · ends after 8s")
                .font(.system(size: 11))
                .foregroundStyle(LiveActivityStyle.inkSecondary)
                .lineLimit(2)
        }
    }

    // MARK: 5. Expanded Running (`di-expanded-running`)

    private var expandedRunningTile: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                HStack(spacing: PocketIonSpacing.s10) {
                    PocketIonLiveStatusMark(phase: .running, size: 28)
                    VStack(alignment: .leading, spacing: 1) {
                        Text("Add rate limiter")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(LiveActivityStyle.inkPrimary)
                            .lineLimit(1)
                        Text("ledger-svc · MacBook Pro")
                            .font(.system(size: 12))
                            .foregroundStyle(LiveActivityStyle.inkSecondary)
                            .lineLimit(1)
                    }
                    Spacer()
                    Text("2:41")
                        .font(.system(size: 13, design: .monospaced))
                        .foregroundStyle(LiveActivityStyle.inkSecondary)
                }

                HStack(spacing: PocketIonSpacing.s8) {
                    LiveActivityRunningIndicator()
                    Text("go test ./internal/...")
                        .font(.system(size: 12.5, design: .monospaced))
                        .foregroundStyle(LiveActivityStyle.inkBody)
                        .lineLimit(1)
                    Spacer()
                    Text("5 of 7")
                        .font(.system(size: 12.5))
                        .foregroundStyle(LiveActivityStyle.inkSecondary)
                }

                LiveActivitySegmentedBar(
                    segmentCount: 7,
                    filledCount: 4,
                    activeIndex: 4,
                    activeColor: LiveActivityStyle.brandStroke,
                    completedColor: LiveActivityStyle.ionBlue
                )
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s14)
            .background(LiveActivityStyle.islandBlack)
            .clipShape(RoundedRectangle(cornerRadius: 44, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 44, style: .continuous)
                    .stroke(LiveActivityStyle.hairline, lineWidth: 1)
            )
            .accessibilityIdentifier("di-expanded-running")

            Text("Expanded · Running (Stop lives in the app)")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
        }
    }

    // MARK: 6. Expanded Waiting (`di-expanded-waiting`)

    private var expandedWaitingTile: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            VStack(alignment: .leading, spacing: 9) {
                HStack(spacing: PocketIonSpacing.s10) {
                    PocketIonLiveStatusMark(phase: isWaitingApproved ? .completed : .waitingApproval, size: 28)
                    VStack(alignment: .leading, spacing: 1) {
                        Text("Add rate limiter")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(LiveActivityStyle.inkPrimary)
                            .lineLimit(1)
                        Text("ledger-svc · MacBook Pro")
                            .font(.system(size: 12))
                            .foregroundStyle(LiveActivityStyle.inkSecondary)
                            .lineLimit(1)
                    }
                    Spacer()
                    Text("2:41")
                        .font(.system(size: 13, design: .monospaced))
                        .foregroundStyle(LiveActivityStyle.inkSecondary)
                }

                Text("vegeta attack -rate=2000/s -duration=30s")
                    .font(.system(size: 12, design: .monospaced))
                    .foregroundStyle(LiveActivityStyle.inkBody)
                    .lineLimit(1)
                    .padding(.horizontal, PocketIonSpacing.s10)
                    .padding(.vertical, PocketIonSpacing.s6)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(LiveActivityStyle.commandBoxFill)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

                HStack(spacing: PocketIonSpacing.s8) {
                    Button {
                        isWaitingApproved = false
                    } label: {
                        Text("Deny")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(LiveActivityStyle.inkPrimary)
                            .frame(width: 84, height: PocketIonMetrics.Button.compactHeight)
                            .background(LiveActivityStyle.denyButtonFill)
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)

                    Button {
                        isWaitingApproved = true
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: "checkmark")
                                .font(.system(size: 13, weight: .bold))
                            Text(isWaitingApproved ? "Allowed" : "Allow")
                                .font(.system(size: 14, weight: .semibold))
                        }
                        .foregroundStyle(LiveActivityStyle.allowButtonInk)
                        .frame(maxWidth: .infinity, minHeight: PocketIonMetrics.Button.compactHeight, maxHeight: PocketIonMetrics.Button.compactHeight)
                        .background(LiveActivityStyle.allowButtonFill)
                        .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s14)
            .background(LiveActivityStyle.islandBlack)
            .clipShape(RoundedRectangle(cornerRadius: 44, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 44, style: .continuous)
                    .stroke(LiveActivityStyle.hairline, lineWidth: 1)
            )
            .accessibilityIdentifier("di-expanded-waiting")

            Text("Expanded · Needs you (command opt-in, monochrome Allow)")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
        }
    }

    // MARK: 6b. Lock Screen Single Agent

    private var lockScreenSingleAgentTile: some View {
        let attributes = AntigravityActivityAttributes(
            cascadeId: "cas-rate-limiter",
            cascadeTitle: "Add rate limiter",
            hostName: "MacBook Pro",
            workspaceName: "ledger-svc",
            branchName: "main"
        )
        let state = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.waiting.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Needs your confirmation",
            pendingApprovalCommand: nil,
            elapsedSeconds: 161,
            hasPendingCommandApproval: true
        )
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            AntigravityLiveActivityView(attributes: attributes, state: state)
                .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.menu, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: PocketIonRadii.menu, style: .continuous)
                        .stroke(LiveActivityStyle.hairline, lineWidth: 1)
                )

            Text("Lock Screen · One agent (command hidden until unlock)")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
        }
    }

    // MARK: 7. Lock Screen Multi-Agent Aggregation Card (`lockscreen-multi-agent-card`)

    private var lockScreenMultiAgentTile: some View {
        let attributes = AntigravityActivityAttributes(
            cascadeId: "cas-rate-limiter",
            cascadeTitle: "Add rate limiter",
            hostName: "MacBook Pro",
            workspaceName: "ledger-svc",
            branchName: "main"
        )
        let state = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.waiting.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Needs your confirmation",
            runningTaskCount: 1,
            waitingTaskCount: 1,
            completedTaskCount: 0,
            topAgents: [
                AntigravityActivityAttributes.AgentSummaryItem(
                    id: "cas-rate-limiter",
                    title: "Add rate limiter",
                    subtitle: "4 of 7 done · needs approval",
                    phase: .waitingApproval,
                    trailingLabel: "Review"
                ),
                AntigravityActivityAttributes.AgentSummaryItem(
                    id: "cas-dark-settings",
                    title: "Dark mode for settings",
                    subtitle: "Cloud · 2 of 5 done",
                    phase: .running,
                    trailingLabel: "12:04"
                )
            ]
        )
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            AntigravityLiveActivityView(attributes: attributes, state: state)
                .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.menu, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: PocketIonRadii.menu, style: .continuous)
                        .stroke(LiveActivityStyle.hairline, lineWidth: 1)
                )
                .accessibilityIdentifier("lockscreen-multi-agent-card")

            Text("Lock Screen · Several agents (only waiting row gets Review)")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
        }
    }
}
