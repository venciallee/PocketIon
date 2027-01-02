import SwiftUI
import AppIntents
import AntigravityData
#if canImport(ActivityKit)
import ActivityKit
#endif
#if canImport(WidgetKit)
import WidgetKit
#endif

// MARK: - Live Activity AppIntents (In-Place Approve, Deny, Stop, Next & Mark Read)

/// `LiveActivityIntent` approving a waiting command directly from Dynamic Island / Lock Screen (Board `141`).
/// Uses `openAppWhenRun = false` so the intent executes cleanly in the main app process without
/// breaking ActivityKit's expanded Dynamic Island presentation; iOS natively requires device unlock
/// before running any `LiveActivityIntent` control from a locked screen.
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

    @Parameter(title: "Request ID")
    public var requestId: String

    @Parameter(title: "Shown At Epoch Ms")
    public var shownAtEpochMs: Int

    public init() {
        self.cascadeId = ""
        self.stepIndex = -1
        self.requestId = ""
        self.shownAtEpochMs = 0
    }

    public init(cascadeId: String, stepIndex: Int, requestId: String, shownAtEpochMs: Int = 0) {
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
        self.requestId = requestId
        self.shownAtEpochMs = shownAtEpochMs
    }

    public func perform() async throws -> some IntentResult {
        await LiveActivityIntentDispatcher.dispatchApproval(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            requestId: requestId,
            shownAtEpochMs: shownAtEpochMs,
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

    @Parameter(title: "Request ID")
    public var requestId: String

    @Parameter(title: "Shown At Epoch Ms")
    public var shownAtEpochMs: Int

    public init() {
        self.cascadeId = ""
        self.stepIndex = -1
        self.requestId = ""
        self.shownAtEpochMs = 0
    }

    public init(cascadeId: String, stepIndex: Int, requestId: String, shownAtEpochMs: Int = 0) {
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
        self.requestId = requestId
        self.shownAtEpochMs = shownAtEpochMs
    }

    public func perform() async throws -> some IntentResult {
        await LiveActivityIntentDispatcher.dispatchApproval(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            requestId: requestId,
            shownAtEpochMs: shownAtEpochMs,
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

    @Parameter(title: "Shown At Epoch Ms")
    public var shownAtEpochMs: Int

    public init() {
        self.cascadeId = ""
        self.shownAtEpochMs = 0
    }

    public init(cascadeId: String, shownAtEpochMs: Int = 0) {
        self.cascadeId = cascadeId
        self.shownAtEpochMs = shownAtEpochMs
    }

    public func perform() async throws -> some IntentResult {
        await LiveActivityIntentDispatcher.dispatchStop(
            cascadeId: cascadeId,
            shownAtEpochMs: shownAtEpochMs
        )
        return .result()
    }
}

/// `LiveActivityIntent` advancing the expanded Dynamic Island card to the next conversation in `LiveQueue`.
/// Reads the persisted `LiveQueueSnapshotStore` immediately without waiting on the network.
public struct NextConversationIntent: LiveActivityIntent {
    public static let title: LocalizedStringResource = "Next Conversation"
    public static let description = IntentDescription(
        "Flips to the next conversation in the PocketIon live queue."
    )
    public static let openAppWhenRun: Bool = false
    public static let isDiscoverable: Bool = false

    public init() {}

    public func perform() async throws -> some IntentResult {
        await LiveActivityIntentDispatcher.dispatchNext()
        return .result()
    }
}

/// `LiveActivityIntent` marking an unread or failed conversation as read directly from Dynamic Island or Lock Screen.
public struct MarkReadIntent: LiveActivityIntent {
    public static let title: LocalizedStringResource = "Mark Conversation Read"
    public static let description = IntentDescription(
        "Marks the conversation as read in place without opening the app."
    )
    public static let openAppWhenRun: Bool = false
    public static let isDiscoverable: Bool = false

    @Parameter(title: "Cascade ID")
    public var cascadeId: String

    @Parameter(title: "Shown At Epoch Ms")
    public var shownAtEpochMs: Int

    public init() {
        self.cascadeId = ""
        self.shownAtEpochMs = 0
    }

    public init(cascadeId: String, shownAtEpochMs: Int = 0) {
        self.cascadeId = cascadeId
        self.shownAtEpochMs = shownAtEpochMs
    }

    public func perform() async throws -> some IntentResult {
        await LiveActivityIntentDispatcher.dispatchMarkRead(
            cascadeId: cascadeId,
            shownAtEpochMs: shownAtEpochMs
        )
        return .result()
    }
}

private enum LiveActivityIntentDispatcher {
    static func dispatchApproval(
        cascadeId: String,
        stepIndex: Int,
        requestId: String,
        shownAtEpochMs: Int,
        approved: Bool
    ) async {
        #if !ANTIGRAVITY_LIVE_ACTIVITY_EXTENSION
        await LiveActivityCoordinator.shared.performIntentAction(
            cascadeId: cascadeId,
            stepIndex: stepIndex >= 0 ? stepIndex : nil,
            requestId: requestId,
            shownAtEpochMs: shownAtEpochMs > 0 ? Int64(shownAtEpochMs) : nil,
            action: approved ? .approve : .deny
        )
        #else
        _ = (cascadeId, stepIndex, requestId, shownAtEpochMs, approved)
        #endif
    }

    static func dispatchStop(cascadeId: String, shownAtEpochMs: Int) async {
        #if !ANTIGRAVITY_LIVE_ACTIVITY_EXTENSION
        await LiveActivityCoordinator.shared.performIntentAction(
            cascadeId: cascadeId,
            stepIndex: nil,
            shownAtEpochMs: shownAtEpochMs > 0 ? Int64(shownAtEpochMs) : nil,
            action: .stop
        )
        #else
        _ = (cascadeId, shownAtEpochMs)
        #endif
    }

    static func dispatchNext() async {
        #if !ANTIGRAVITY_LIVE_ACTIVITY_EXTENSION
        await LiveActivityCoordinator.shared.performNextConversationIntent()
        #endif
    }

    static func dispatchMarkRead(cascadeId: String, shownAtEpochMs: Int) async {
        #if !ANTIGRAVITY_LIVE_ACTIVITY_EXTENSION
        await LiveActivityCoordinator.shared.performMarkReadIntent(
            cascadeId: cascadeId,
            shownAtEpochMs: shownAtEpochMs > 0 ? Int64(shownAtEpochMs) : nil
        )
        #else
        _ = (cascadeId, shownAtEpochMs)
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

    static func language(isChinese: Bool) -> AppLanguage { isChinese ? .zhHans : .english }
}

// MARK: - Shared Live Activity Primitives (3-State Segmented Bar, Switcher Pill & Live Relative Time)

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

public enum DynamicIslandExpandedLayout {
    /// Consistent card height in `.bottom` so nothing shifts under the finger as you flip (strictly <= 81pt).
    public static let bottomCardHeight: CGFloat = CGFloat(LiveActivityLayoutBudget.expandedBottomCardHeight)
    public static let maxBottomBudget: CGFloat = CGFloat(LiveActivityLayoutBudget.expandedBottomMaxHeight)
    public static let maxLockScreenBudget: CGFloat = CGFloat(LiveActivityLayoutBudget.lockScreenMaxHeight)
    public static let switcherWidth: CGFloat = CGFloat(LiveActivityLayoutBudget.switcherWidth)
    public static let switcherHeight: CGFloat = CGFloat(LiveActivityLayoutBudget.switcherHeight)
    static let stackSpacing: CGFloat = 8
    static let commandStackSpacing: CGFloat = 4
    static let headerSpacing: CGFloat = 1
    static let titleFontSize: CGFloat = 15
    static let commandTitleFontSize: CGFloat = 14
    static let subtitleFontSize: CGFloat = 12
    static let statusFontSize: CGFloat = 12
    static let commandFontSize: CGFloat = 11.5
    static let commandHorizontalPadding: CGFloat = 8
    static let commandVerticalPadding: CGFloat = 2
    static let commandCornerRadius: CGFloat = 7
    static let buttonFontSize: CGFloat = 13
    static let buttonHorizontalPadding: CGFloat = 14
    static let buttonHeight: CGFloat = CGFloat(LiveActivityLayoutBudget.expandedActionButtonHeight)
}

/// Counts up by itself, without ActivityKit updates.
private struct LiveActivityRunningClock: View {
    let startedAt: Date
    let alignment: TextAlignment

    var body: some View {
        // Bound the interval to ActivityKit's 12-hour lifespan instead of `Date.distantFuture`.
        Text(timerInterval: startedAt...startedAt.addingTimeInterval(12 * 3600), countsDown: false)
            .multilineTextAlignment(alignment)
    }
}

private struct LiveActivityElapsedLabel: View {
    let state: AntigravityActivityAttributes.ContentState
    let isStale: Bool
    let fontSize: CGFloat
    let alignment: TextAlignment

    init(
        state: AntigravityActivityAttributes.ContentState,
        isStale: Bool,
        fontSize: CGFloat = 13,
        alignment: TextAlignment = .trailing
    ) {
        self.state = state
        self.isStale = isStale
        self.fontSize = fontSize
        self.alignment = alignment
    }

    var body: some View {
        Group {
            if !isStale {
                if state.shouldShowLiveTimer(isStale: false), let startedAt = state.startedAt {
                    LiveActivityRunningClock(startedAt: startedAt, alignment: alignment)
                } else if let elapsed = state.formattedElapsed {
                    Text(elapsed)
                }
            }
        }
        .font(.system(size: fontSize, weight: .regular, design: .monospaced))
        .monospacedDigit()
        .foregroundStyle(LiveActivityStyle.inkSecondary)
        .lineLimit(1)
    }
}

/// How long ago, in one unit: `13s`, `5m`, `3h`. The system counts on by itself, without an update of the card. It writes in
/// the language of the view around it: give that one `LiveActivityAge.locale`.
private enum LiveActivityAge {
    private static let format = Duration.UnitsFormatStyle(
        allowedUnits: [.days, .hours, .minutes, .seconds],
        width: .narrow,
        maximumUnitCount: 1,
        fractionalPart: .hide(rounded: .down)
    )

    static func text(since finishedAt: Date, isZh: Bool) -> Text {
        // The clocks of the computer and the phone differ a little: a time ahead of the phone's is now.
        let age = Text(TimeDataSource<Duration>.durationOffset(to: min(finishedAt, Date())), format: format)
        return isZh ? Text("\(age)前") : age
    }

    static func locale(isZh: Bool) -> Locale { Locale(identifier: isZh ? "zh-Hans" : "en") }
}

/// The age at the end of an `unread` or `failed` card.
private struct LiveActivityRelativeAgeText: View {
    let finishedAt: Date
    let fontSize: CGFloat
    let isZh: Bool

    init(finishedAt: Date, fontSize: CGFloat = 12, isZh: Bool) {
        self.finishedAt = finishedAt
        self.fontSize = fontSize
        self.isZh = isZh
    }

    var body: some View {
        LiveActivityAge.text(since: finishedAt, isZh: isZh)
            .font(.system(size: fontSize, weight: .regular))
            .monospacedDigit()
            .foregroundStyle(LiveActivityStyle.inkSecondary)
            .lineLimit(1)
            .environment(\.locale, LiveActivityAge.locale(isZh: isZh))
    }
}

/// `MacBook Pro · New reply, 5m`. Where there is no room the name of the computer gets shorter, never the state or the age.
private struct LiveActivityFinishedLine: View {
    let agent: AntigravityActivityAttributes.AgentSummaryItem
    let finishedAt: Date
    let isZh: Bool

    var body: some View {
        let words = agent.nameAndState(LiveActivityLocale.language(isChinese: isZh))
        let age = LiveActivityAge.text(since: finishedAt, isZh: isZh)
        HStack(spacing: 0) {
            if let name = words.name {
                Text(verbatim: name)
            }
            Text("\(words.name == nil ? "" : " · ")\(words.state)\(isZh ? " · " : ", ")\(age)")
                .layoutPriority(1)
        }
        .font(.system(size: 12).monospacedDigit())
        .foregroundStyle(LiveActivityStyle.inkSecondary)
        .lineLimit(1)
        .environment(\.locale, LiveActivityAge.locale(isZh: isZh))
        .accessibilityElement(children: .combine)
    }
}

/// Single-line `Not live` status (`"Not live · 4 of 7, 9m ago"` / `"未实时同步 · 9 分钟前 4/7"`),
/// counting on by itself via `LiveActivityAge.text(since:)` without ActivityKit updates.
private struct LiveActivityNotLiveLine: View {
    let state: AntigravityActivityAttributes.ContentState
    let isZh: Bool
    let fontSize: CGFloat

    var body: some View {
        let parts = state.notLiveLineParts(isChinese: isZh)
        if let syncedAt = parts.syncedAt {
            let age = LiveActivityAge.text(since: syncedAt, isZh: isZh)
            let headText = Text(parts.head)
                .font(.system(size: fontSize, weight: .medium))
                .foregroundStyle(LiveActivityStyle.inkBody)
            let detailText = Text("\(parts.beforeAge)\(age)\(parts.afterAge)")
                .font(.system(size: fontSize, weight: .regular))
                .foregroundStyle(LiveActivityStyle.inkSecondary)
            Text("\(headText)\(detailText)")
                .monospacedDigit()
                .lineLimit(1)
                .environment(\.locale, LiveActivityAge.locale(isZh: isZh))
        } else {
            Text(parts.head)
                .font(.system(size: fontSize, weight: .medium))
                .foregroundStyle(LiveActivityStyle.inkBody)
                .lineLimit(1)
        }
    }
}

/// Single `2/3 ›` queue-switcher pill in Expanded `.trailing` (`60 × 32pt`, `#232427`, `13pt` mono semibold).
private struct LiveActivityQueueSwitcherPill: View {
    let focusIndex: Int
    let queueCount: Int
    let isZh: Bool

    var body: some View {
        Button(intent: NextConversationIntent()) {
            HStack(spacing: 5) {
                Text("\(focusIndex + 1)/\(queueCount)")
                    .font(.system(size: 13, weight: .semibold, design: .monospaced))
                    .monospacedDigit()
                    .foregroundStyle(LiveActivityStyle.inkPrimary)
                    .lineLimit(1)
                Image(systemName: "chevron.right")
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundStyle(LiveActivityStyle.inkPrimary)
            }
            .frame(
                width: DynamicIslandExpandedLayout.switcherWidth,
                height: DynamicIslandExpandedLayout.switcherHeight
            )
            .background(LiveActivityStyle.denyButtonFill)
            .clipShape(Capsule())
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(
            LiveActivityLocale.t(
                "Next conversation, \(focusIndex + 1) of \(queueCount)",
                "下一个对话，第 \(focusIndex + 1) 个，共 \(queueCount) 个",
                isChinese: isZh
            )
        )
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

/// How the last tap is going (`Allowing…`, `Denied`), in the row where the buttons were.
private struct LiveActivityTapStatusLine: View {
    let status: LiveCardTapStatus
    let fontSize: CGFloat

    var body: some View {
        HStack(spacing: PocketIonSpacing.s6) {
            switch status {
            case .sending(let label):
                LiveActivityRunningIndicator()
                text(label, color: LiveActivityStyle.inkBody)
            case .confirmed(let label):
                Image(systemName: "checkmark")
                    .font(.system(size: 12, weight: .bold))
                    .foregroundStyle(LiveActivityStyle.emerald)
                text(label, color: LiveActivityStyle.inkBody)
            case .failed(let label):
                text(label, color: LiveActivityStyle.coral)
            }
            Spacer(minLength: 0)
        }
    }

    private func text(_ label: String, color: Color) -> some View {
        Text(label)
            .font(.system(size: fontSize, weight: .semibold))
            .foregroundStyle(color)
            .lineLimit(1)
    }
}

/// Adaptive Minimal Dynamic Island mark (`22pt` in `36.67pt`/`45pt` slot, `18pt` in `28pt` limited slot — Board `141`).
/// Always represents the **front** of the queue (`effectiveFrontPhase`), never a flipped unread card.
private struct LiveActivityMinimalMark: View {
    let frontPhase: AntigravityActivityAttributes.Phase
    let isStale: Bool
    let isJustResolved: Bool
    let notice: Int

    var body: some View {
        let effectivePhase: AntigravityActivityAttributes.Phase = isJustResolved ? .completed : frontPhase
        ViewThatFits(in: .horizontal) {
            PocketIonLiveStatusMark(
                phase: effectivePhase,
                size: 22,
                isOfflineOrStale: isStale,
                notice: notice
            )
            PocketIonLiveStatusMark(
                phase: effectivePhase,
                size: 18,
                isOfflineOrStale: isStale,
                notice: notice
            )
        }
    }
}

/// Compact trailing view respecting 393-class `52.33pt` HIG width (`<= 3 glyphs` — `v2-ds-live-queue`).
/// Always reflects the **front** of the queue (`state.effectiveFrontPhase`).
private struct LiveActivityCompactTrailingView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let state: AntigravityActivityAttributes.ContentState
    let isStale: Bool
    let isZh: Bool

    private static let font = Font.system(size: 14, weight: .semibold, design: .monospaced)

    var body: some View {
        // Always as wide as the longest text: the system cuts what still fades out to the width of what comes.
        ZStack(alignment: .trailing) {
            Text(verbatim: "0/0").font(Self.font).hidden()
            content
        }
    }

    @ViewBuilder private var content: some View {
        let frontPhase = state.effectiveFrontPhase
        let frontNotLive = (isStale || state.processingAction == .next) && state.canRenderStaleForFront
        let stateColor = frontPhase.stateColor ?? LiveActivityStyle.inkPrimary
        let lang = LiveActivityLocale.language(isChinese: isZh)

        if frontNotLive {
            if let text = state.effectiveCompactTrailingText(isChinese: isZh, isStale: true) {
                Text(text)
                    .font(Self.font)
                    .monospacedDigit()
                    .foregroundStyle(LiveActivityStyle.inkSecondary)
                    .lineLimit(1)
            }
        } else if state.isJustAllowed == true || state.isJustRead == true || frontPhase == .completed {
            Image(systemName: "checkmark")
                .font(.system(size: 15, weight: .bold))
                .foregroundStyle(LiveActivityStyle.emerald)
                .accessibilityLabel(PocketIonWords.finished(lang))
        } else if state.processingAction != nil && state.effectiveFrontCascadeId(fallback: "") == state.focusCascadeId {
            LiveActivityRunningIndicator()
                .accessibilityLabel(LiveActivityLocale.t("Sending", "发送中", isChinese: isZh))
        } else if frontPhase == .waitingApproval {
            ZStack {
                Circle()
                    .fill(stateColor.opacity(0.18))
                    .frame(width: 24, height: 24)
                Image(systemName: "terminal.fill")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(stateColor)
            }
            .accessibilityLabel(frontPhase.word(lang))
        } else if frontPhase == .failed {
            Circle()
                .fill(stateColor)
                .frame(width: 8, height: 8)
                .accessibilityLabel(frontPhase.word(lang))
        } else if frontPhase == .unread {
            let countText = state.compactTrailingText(isChinese: isZh) ?? "1"
            Text(countText)
                .font(Self.font)
                .monospacedDigit()
                .foregroundStyle(stateColor)
                .lineLimit(1)
                .contentTransition(reduceMotion ? .identity : .numericText())
                .accessibilityLabel(frontPhase.conversationState().voice(lang) ?? "")
        } else if let text = state.compactTrailingText(isChinese: isZh) {
            Text(text)
                .font(Self.font)
                .monospacedDigit()
                .foregroundStyle(LiveActivityStyle.inkPrimary)
                .lineLimit(1)
                .contentTransition(reduceMotion ? .identity : .numericText())
        } else {
            Circle()
                .fill(LiveActivityStyle.brandStroke.opacity(0.85))
                .frame(width: 6, height: 6)
                .accessibilityLabel(frontPhase.word(lang))
        }
    }
}

// MARK: - Expanded Dynamic Island Bottom Card (`77pt` consistent height, `<= 81pt` HIG cap)

/// Extracted reusable view for the Expanded Dynamic Island `.bottom` region so both
/// `AntigravityLiveActivityWidget` and layout/showcase tests exercise the exact same view tree.
public struct AntigravityExpandedIslandBottomView: View {
    public let attributes: AntigravityActivityAttributes
    public let state: AntigravityActivityAttributes.ContentState
    public let isStale: Bool

    public init(
        attributes: AntigravityActivityAttributes,
        state: AntigravityActivityAttributes.ContentState,
        isStale: Bool = false
    ) {
        self.attributes = attributes
        self.state = state
        self.isStale = isStale
    }

    public var body: some View {
        let isZh = LiveActivityLocale.isChinese(preferredLanguageCode: state.preferredLanguageCode)
        let focusCascadeId = state.focusCascadeId ?? attributes.cascadeId
        let focusTitle = state.focusTitle ?? attributes.cascadeTitle
        let focusWorkspace = state.effectiveFocusWorkspaceName(fallback: attributes.workspaceName)
        let focusHost = PocketIonComputerWords.label(
            state.effectiveFocusHostName(fallback: attributes.hostName),
            LiveActivityLocale.language(isChinese: isZh)
        )
        let subtitleLine = "\(focusWorkspace) · \(focusHost)"
        let focusStale = isStale && state.canRenderStaleForFocus
        let focusSyncing = !focusStale && state.isSyncingFocus
        let isJustAllowed = state.isJustAllowed == true
        let isJustRead = state.isJustRead == true
        let tapStatus = state.tapStatus(isChinese: isZh)
        let hasSwitcher = state.effectiveQueueCount > 1
        let shownAtMs = Int(state.shownAtEpochMs)
        let focusURL = URL(string: "pocketion://cascade/\(focusCascadeId)") ?? URL(string: "pocketion://home")!

        Group {
            if isJustRead {
                VStack(alignment: .leading, spacing: DynamicIslandExpandedLayout.stackSpacing) {
                    Link(destination: focusURL) {
                        titleSubtitleBlock(title: focusTitle, subtitle: subtitleLine)
                    }

                    HStack(spacing: PocketIonSpacing.s6) {
                        Image(systemName: "checkmark")
                            .font(.system(size: 12, weight: .bold))
                            .foregroundStyle(LiveActivityStyle.emerald)
                        Text(LiveActivityLocale.t("Read", "已读", isChinese: isZh))
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(LiveActivityStyle.emerald)
                            .lineLimit(1)
                        Spacer(minLength: 0)
                    }
                    .frame(height: DynamicIslandExpandedLayout.buttonHeight)
                }
            } else if focusStale {
                // Stale (`Not live`) applies only to Running / Needs you; no buttons, no clock, no bar.
                VStack(alignment: .leading, spacing: DynamicIslandExpandedLayout.stackSpacing) {
                    Link(destination: focusURL) {
                        titleSubtitleBlock(title: focusTitle, subtitle: subtitleLine)
                    }

                    HStack(spacing: PocketIonSpacing.s6) {
                        LiveActivityNotLiveLine(state: state, isZh: isZh, fontSize: 12)
                        Spacer(minLength: 0)
                    }
                    .frame(height: DynamicIslandExpandedLayout.buttonHeight)
                }
            } else if focusSyncing {
                // After `›` while Not live: small ring + `Syncing`, no buttons, mark stays grey until an answer arrives.
                VStack(alignment: .leading, spacing: DynamicIslandExpandedLayout.stackSpacing) {
                    Link(destination: focusURL) {
                        titleSubtitleBlock(title: focusTitle, subtitle: subtitleLine)
                    }

                    HStack(spacing: PocketIonSpacing.s8) {
                        LiveActivityRunningIndicator()
                        Text(PocketIonWords.syncing(LiveActivityLocale.language(isChinese: isZh)))
                            .font(.system(size: 12.5, weight: .regular))
                            .foregroundStyle(LiveActivityStyle.inkBody)
                            .lineLimit(1)
                        Spacer(minLength: 0)
                    }
                    .frame(height: DynamicIslandExpandedLayout.buttonHeight)
                }
            } else if case .sending = tapStatus, let tapStatus {
                VStack(alignment: .leading, spacing: DynamicIslandExpandedLayout.stackSpacing) {
                    Link(destination: focusURL) {
                        titleSubtitleBlock(title: focusTitle, subtitle: subtitleLine)
                    }

                    LiveActivityTapStatusLine(status: tapStatus, fontSize: 13)
                        .frame(height: DynamicIslandExpandedLayout.buttonHeight)
                }
            } else if state.canAnswerRequest {
                let visibleCommand = state.dynamicIslandVisibleCommand
                VStack(
                    alignment: .leading,
                    spacing: visibleCommand == nil
                        ? DynamicIslandExpandedLayout.stackSpacing
                        : DynamicIslandExpandedLayout.commandStackSpacing
                ) {
                    if let visibleCommand {
                        Link(destination: focusURL) {
                            VStack(alignment: .leading, spacing: DynamicIslandExpandedLayout.commandStackSpacing) {
                                Text(focusTitle)
                                    .font(.system(size: DynamicIslandExpandedLayout.commandTitleFontSize, weight: .semibold))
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
                            }
                        }
                    } else {
                        Link(destination: focusURL) {
                            titleSubtitleBlock(title: focusTitle, subtitle: subtitleLine)
                        }
                    }

                    HStack(alignment: .center, spacing: PocketIonSpacing.s8) {
                        HStack(spacing: 4) {
                            if case .failed(let failure) = tapStatus {
                                Text(failure)
                                    .font(.system(size: DynamicIslandExpandedLayout.statusFontSize, weight: .medium))
                                    .foregroundStyle(LiveActivityStyle.coral)
                                    .lineLimit(2)
                                    .minimumScaleFactor(0.85)
                            } else {
                                Text(state.phase.word(LiveActivityLocale.language(isChinese: isZh)))
                                    .font(.system(size: DynamicIslandExpandedLayout.statusFontSize, weight: .medium))
                                    .foregroundStyle(state.phase.stateColor ?? LiveActivityStyle.inkSecondary)
                                    .lineLimit(1)
                                if hasSwitcher && state.formattedElapsed != nil {
                                    Text("·")
                                        .font(.system(size: DynamicIslandExpandedLayout.statusFontSize))
                                        .foregroundStyle(LiveActivityStyle.inkSecondary)
                                    LiveActivityElapsedLabel(
                                        state: state,
                                        isStale: false,
                                        fontSize: DynamicIslandExpandedLayout.statusFontSize,
                                        alignment: .leading
                                    )
                                }
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)

                        Button(intent: DenyWaitingStepIntent(
                            cascadeId: focusCascadeId,
                            stepIndex: state.pendingApprovalStepIndex ?? -1,
                            requestId: state.pendingApprovalRequestId ?? "",
                            shownAtEpochMs: shownAtMs
                        )) {
                            Text(PocketIonWords.deny(LiveActivityLocale.language(isChinese: isZh)))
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
                            stepIndex: state.pendingApprovalStepIndex ?? -1,
                            requestId: state.pendingApprovalRequestId ?? "",
                            shownAtEpochMs: shownAtMs
                        )) {
                            HStack(spacing: PocketIonSpacing.s6) {
                                Image(systemName: "checkmark")
                                    .font(.system(size: 12, weight: .bold))
                                Text(PocketIonWords.allow(LiveActivityLocale.language(isChinese: isZh)))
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
            } else if state.phase == .unread || state.phase == .failed {
                let statusTitle = state.phase.word(LiveActivityLocale.language(isChinese: isZh))

                VStack(alignment: .leading, spacing: DynamicIslandExpandedLayout.stackSpacing) {
                    Link(destination: focusURL) {
                        titleSubtitleBlock(title: focusTitle, subtitle: subtitleLine)
                    }

                    HStack(alignment: .center, spacing: PocketIonSpacing.s8) {
                        HStack(spacing: 4) {
                            Text(statusTitle)
                                .font(.system(size: DynamicIslandExpandedLayout.statusFontSize, weight: .medium))
                                .foregroundStyle(state.phase.stateColor ?? LiveActivityStyle.inkSecondary)
                                .lineLimit(1)
                            if let finishedAt = state.finishedAt {
                                Text("·")
                                    .font(.system(size: DynamicIslandExpandedLayout.statusFontSize))
                                    .foregroundStyle(LiveActivityStyle.inkSecondary)
                                LiveActivityRelativeAgeText(
                                    finishedAt: finishedAt,
                                    fontSize: DynamicIslandExpandedLayout.statusFontSize,
                                    isZh: isZh
                                )
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)

                        Button(intent: MarkReadIntent(
                            cascadeId: focusCascadeId,
                            shownAtEpochMs: shownAtMs
                        )) {
                            HStack(spacing: 5) {
                                Image(systemName: "checkmark")
                                    .font(.system(size: 11.5, weight: .bold))
                                Text(LiveActivityLocale.t("Mark read", "标为已读", isChinese: isZh))
                                    .font(.system(size: DynamicIslandExpandedLayout.buttonFontSize, weight: .semibold))
                                    .lineLimit(1)
                            }
                            .foregroundStyle(LiveActivityStyle.allowButtonInk)
                            .padding(.horizontal, DynamicIslandExpandedLayout.buttonHorizontalPadding)
                            .frame(height: DynamicIslandExpandedLayout.buttonHeight)
                            .background(LiveActivityStyle.allowButtonFill)
                            .clipShape(Capsule())
                            .contentShape(Capsule())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(LiveActivityLocale.t("Mark read", "标为已读", isChinese: isZh))
                    }
                }
            } else if state.phase == .running || isJustAllowed {
                // Expanded · Running ("Stop lives in the app, not on the island")
                let useMonospaced = state.activeToolActionIsMonospaced == true && state.showCommandInDynamicIsland == true
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    Link(destination: focusURL) {
                        titleSubtitleBlock(title: focusTitle, subtitle: subtitleLine)
                    }

                    HStack(spacing: PocketIonSpacing.s8) {
                        if let tapStatus {
                            LiveActivityTapStatusLine(status: tapStatus, fontSize: 12.5)
                        } else {
                            LiveActivityRunningIndicator()

                            Text(state.localizedToolAction(isChinese: isZh))
                                .font(.system(
                                    size: 12.5,
                                    weight: .regular,
                                    design: useMonospaced ? .monospaced : .default
                                ))
                                .foregroundStyle(LiveActivityStyle.inkBody)
                                .lineLimit(1)

                            Spacer(minLength: PocketIonSpacing.s6)
                        }

                        HStack(spacing: 4) {
                            if let stepCounter = state.expandedStepCounterLabel(isChinese: isZh) {
                                Text(stepCounter)
                                    .font(.system(size: 12, weight: .regular))
                                    .monospacedDigit()
                                    .foregroundStyle(LiveActivityStyle.inkSecondary)
                                    .lineLimit(1)
                            }
                            if hasSwitcher && state.formattedElapsed != nil {
                                if state.expandedStepCounterLabel(isChinese: isZh) != nil {
                                    Text("·")
                                        .font(.system(size: 12))
                                        .foregroundStyle(LiveActivityStyle.inkSecondary)
                                }
                                LiveActivityElapsedLabel(
                                    state: state,
                                    isStale: false,
                                    fontSize: 12,
                                    alignment: .trailing
                                )
                            }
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
            } else {
                // Completed fallback
                VStack(alignment: .leading, spacing: DynamicIslandExpandedLayout.stackSpacing) {
                    Link(destination: focusURL) {
                        titleSubtitleBlock(title: focusTitle, subtitle: subtitleLine)
                    }

                    Group {
                        if let tapStatus {
                            LiveActivityTapStatusLine(status: tapStatus, fontSize: 13)
                        } else {
                            HStack(spacing: PocketIonSpacing.s6) {
                                Image(systemName: "checkmark")
                                    .font(.system(size: 12, weight: .bold))
                                    .foregroundStyle(LiveActivityStyle.emerald)
                                Text(PocketIonWords.finished(LiveActivityLocale.language(isChinese: isZh)))
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundStyle(LiveActivityStyle.emerald)
                                Spacer(minLength: 0)
                            }
                        }
                    }
                    .frame(height: DynamicIslandExpandedLayout.buttonHeight)
                }
            }
        }
        .frame(
            maxWidth: .infinity,
            minHeight: DynamicIslandExpandedLayout.bottomCardHeight,
            maxHeight: DynamicIslandExpandedLayout.bottomCardHeight,
            alignment: .topLeading
        )
        .padding(.horizontal, PocketIonSpacing.s4)
    }

    private func titleSubtitleBlock(title: String, subtitle: String) -> some View {
        VStack(alignment: .leading, spacing: DynamicIslandExpandedLayout.headerSpacing) {
            Text(title)
                .font(.system(size: DynamicIslandExpandedLayout.titleFontSize, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
                .lineLimit(1)
            Text(subtitle)
                .font(.system(size: DynamicIslandExpandedLayout.subtitleFontSize))
                .foregroundStyle(LiveActivityStyle.inkSecondary)
                .lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

// MARK: - WidgetKit ActivityConfiguration (`AntigravityLiveActivityWidget` — v2-ds-live-queue)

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
            .widgetURL(Self.cascadeURL(for: focusCascadeId))
        } dynamicIsland: { context in
            let isZh = LiveActivityLocale.isChinese(preferredLanguageCode: context.state.preferredLanguageCode)
            let focusStale = context.isStale && context.state.canRenderStaleForFocus
            let focusSyncing = !focusStale && context.state.isSyncingFocus
            let focusMarkGrey = focusStale || focusSyncing
            let frontStale = context.isStale && context.state.canRenderStaleForFront
            let frontMarkGrey = frontStale || context.state.isSyncingFront
            let isJustResolved = context.state.isJustAllowed == true || context.state.isJustRead == true
            let notice = context.state.noticeCount ?? 0
            let focusCascadeId = context.state.focusCascadeId ?? context.attributes.cascadeId
            let frontCascadeId = context.state.effectiveFrontCascadeId(fallback: context.attributes.cascadeId)
            let fallbackCascadeId = context.state.effectiveIslandFallbackCascadeId(fallback: context.attributes.cascadeId)
            let focusEffectivePhase: AntigravityActivityAttributes.Phase = isJustResolved ? .completed : context.state.phase
            let frontEffectivePhase: AntigravityActivityAttributes.Phase = isJustResolved ? .completed : context.state.effectiveFrontPhase
            let focusURL = Self.cascadeURL(for: focusCascadeId)
            let frontURL = Self.cascadeURL(for: frontCascadeId)
            let fallbackURL = Self.cascadeURL(for: fallbackCascadeId)

            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    PocketIonLiveStatusMark(
                        phase: focusEffectivePhase,
                        size: 28,
                        isOfflineOrStale: focusMarkGrey,
                        notice: notice
                    )
                    .padding(.leading, PocketIonSpacing.s4)
                    .widgetURL(focusURL)
                }

                DynamicIslandExpandedRegion(.trailing) {
                    if context.state.effectiveQueueCount > 1 && context.state.isJustRead != true {
                        LiveActivityQueueSwitcherPill(
                            focusIndex: context.state.effectiveFocusIndex,
                            queueCount: context.state.effectiveQueueCount,
                            isZh: isZh
                        )
                        .padding(.trailing, PocketIonSpacing.s4)
                    } else if !focusMarkGrey && (context.state.phase == .running || context.state.phase == .waitingApproval) {
                        LiveActivityElapsedLabel(state: context.state, isStale: false)
                            .frame(maxWidth: 64, alignment: .trailing)
                            .padding(.trailing, PocketIonSpacing.s4)
                    } else {
                        // Single Unread / Failed / Just Read / Completed / Not live / Syncing: intentionally empty top-right per v2-ds-live-queue.
                        Color.clear
                            .frame(width: 1, height: 1)
                    }
                }

                DynamicIslandExpandedRegion(.bottom) {
                    AntigravityExpandedIslandBottomView(
                        attributes: context.attributes,
                        state: context.state,
                        isStale: context.isStale
                    )
                    .widgetURL(focusURL)
                }
            } compactLeading: {
                // Compact views must hug their content: with `maxWidth: .infinity`, iPhone 18 Pro's narrower island stays empty.
                PocketIonLiveStatusMark(
                    phase: frontEffectivePhase,
                    size: 22,
                    isOfflineOrStale: frontMarkGrey,
                    notice: notice
                )
                .padding(.leading, PocketIonSpacing.s4)
                .widgetURL(frontURL)
            } compactTrailing: {
                IslandNoticeSide(notice: notice) {
                    LiveActivityCompactTrailingView(
                        state: context.state,
                        isStale: context.isStale,
                        isZh: isZh
                    )
                }
                .padding(.trailing, PocketIonSpacing.s4)
                .widgetURL(frontURL)
            } minimal: {
                LiveActivityMinimalMark(
                    frontPhase: context.state.effectiveFrontPhase,
                    isStale: frontMarkGrey,
                    isJustResolved: isJustResolved,
                    notice: notice
                )
                .widgetURL(frontURL)
            }
            .widgetURL(fallbackURL)
            .keylineTint(keylineColor(for: frontEffectivePhase, isStale: frontMarkGrey))
        }
        .supplementalActivityFamilies([.small])
    }

    private static func cascadeURL(for cascadeId: String) -> URL? {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return URL(string: "pocketion://home") }
        let encoded = trimmed.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? trimmed
        return URL(string: "pocketion://cascade/\(encoded)") ?? URL(string: "pocketion://home")
    }

    private func keylineColor(
        for phase: AntigravityActivityAttributes.Phase,
        isStale: Bool
    ) -> Color {
        if isStale { return LiveActivityStyle.inkSecondary }
        return phase.stateColor ?? LiveActivityStyle.hairline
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
        isStale && state.canRenderStaleForFocus
    }

    private var effectiveSyncing: Bool {
        !effectiveStale && state.isSyncingFocus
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

    // MARK: Lock Screen · One Agent (Board 141 & v2-ios-live-lock-unread — <= 160pt, ZERO raw commands or reply text)

    private var lockScreenSingleAgentBody: some View {
        let isZh = LiveActivityLocale.isChinese(preferredLanguageCode: state.preferredLanguageCode)
        let focusTitle = state.focusTitle ?? attributes.cascadeTitle
        let focusCascadeId = state.focusCascadeId ?? attributes.cascadeId
        let focusWorkspace = state.effectiveFocusWorkspaceName(fallback: attributes.workspaceName)
        let focusHost = PocketIonComputerWords.label(
            state.effectiveFocusHostName(fallback: attributes.hostName),
            LiveActivityLocale.language(isChinese: isZh)
        )
        let isJustAllowed = state.isJustAllowed == true
        let isJustRead = state.isJustRead == true
        let effectivePhase: AntigravityActivityAttributes.Phase = (isJustAllowed || isJustRead) ? .completed : state.phase
        let subtitleLine = "\(focusWorkspace) · \(focusHost)"
        let shownAtMs = Int(state.shownAtEpochMs)
        let isUnreadOrFailed = (state.phase == .unread || state.phase == .failed)
        let didTapFail = state.actionFeedbackIsError == true && state.tapStatus(isChinese: isZh) != nil
        let isNotLiveOrSyncing = effectiveStale || effectiveSyncing

        return VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 10) {
                PocketIonLiveStatusMark(
                    phase: effectivePhase,
                    size: 32,
                    isOfflineOrStale: isNotLiveOrSyncing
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

                if isJustRead {
                    EmptyView()
                } else if isUnreadOrFailed, let finishedAt = state.finishedAt {
                    LiveActivityRelativeAgeText(finishedAt: finishedAt, fontSize: 13, isZh: isZh)
                        .frame(maxWidth: 72, alignment: .trailing)
                } else if !isNotLiveOrSyncing && (state.phase == .running || state.phase == .waitingApproval) {
                    LiveActivityElapsedLabel(state: state, isStale: false)
                        .frame(maxWidth: 64, alignment: .trailing)
                }
            }

            // Progress bar appears ONLY for live Running / Needs approval / Completed (NEVER for Not live, Syncing, Unread, Failed, or Just Read).
            if !isJustRead && !isNotLiveOrSyncing && (state.phase == .running || state.phase == .waitingApproval || state.phase == .completed) {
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

            if isJustRead {
                HStack(spacing: PocketIonSpacing.s6) {
                    Image(systemName: "checkmark")
                        .font(.system(size: 12.5, weight: .bold))
                        .foregroundStyle(LiveActivityStyle.emerald)
                    Text(LiveActivityLocale.t("Read", "已读", isChinese: isZh))
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(LiveActivityStyle.emerald)
                        .lineLimit(1)
                    Spacer(minLength: 0)
                }
                .frame(height: 34)
            } else if isUnreadOrFailed {
                HStack(alignment: .center, spacing: PocketIonSpacing.s8) {
                    Text(state.phase.word(LiveActivityLocale.language(isChinese: isZh)))
                    .font(.system(size: 13, weight: .medium))
                    .foregroundStyle(state.phase.stateColor ?? LiveActivityStyle.inkSecondary)
                    .lineLimit(1)
                    .frame(maxWidth: .infinity, alignment: .leading)

                    Button(intent: MarkReadIntent(
                        cascadeId: focusCascadeId,
                        shownAtEpochMs: shownAtMs
                    )) {
                        HStack(spacing: PocketIonSpacing.s6) {
                            Image(systemName: "checkmark")
                                .font(.system(size: 12.5, weight: .bold))
                            Text(LiveActivityLocale.t("Mark read", "标为已读", isChinese: isZh))
                                .font(.system(size: 13, weight: .semibold))
                                .lineLimit(1)
                        }
                        .foregroundStyle(LiveActivityStyle.allowButtonInk)
                        .padding(.horizontal, 14)
                        .frame(height: 34)
                        .background(LiveActivityStyle.allowButtonFill)
                        .clipShape(Capsule())
                        .contentShape(Capsule())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(LiveActivityLocale.t("Mark read", "标为已读", isChinese: isZh))
                }
            } else if effectiveStale {
                LiveActivityNotLiveLine(state: state, isZh: isZh, fontSize: 12)
            } else if effectiveSyncing {
                HStack(spacing: PocketIonSpacing.s8) {
                    LiveActivityRunningIndicator()
                    Text(PocketIonWords.syncing(LiveActivityLocale.language(isChinese: isZh)))
                        .font(.system(size: 12.5, weight: .regular))
                        .foregroundStyle(LiveActivityStyle.inkBody)
                        .lineLimit(1)
                    Spacer(minLength: 0)
                }
            } else if let tapStatus = state.tapStatusInsteadOfButtons(isChinese: isZh) {
                LiveActivityTapStatusLine(status: tapStatus, fontSize: 13)
                    .frame(height: 34)
            } else if state.canAnswerRequest {
                HStack(alignment: .center, spacing: PocketIonSpacing.s8) {
                    Text(state.lockScreenDetailSubtitle(
                        hostName: focusHost,
                        isChinese: isZh,
                        isStale: false
                    ))
                    .font(.system(size: 12, weight: .regular))
                    .foregroundStyle(didTapFail ? LiveActivityStyle.coral : LiveActivityStyle.inkSecondary)
                    .lineSpacing(1.5)
                    .lineLimit(2)
                    .frame(maxWidth: .infinity, alignment: .leading)

                    Button(intent: DenyWaitingStepIntent(
                        cascadeId: focusCascadeId,
                        stepIndex: state.pendingApprovalStepIndex ?? -1,
                        requestId: state.pendingApprovalRequestId ?? "",
                        shownAtEpochMs: shownAtMs
                    )) {
                        Text(PocketIonWords.deny(LiveActivityLocale.language(isChinese: isZh)))
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(LiveActivityStyle.inkPrimary)
                            .padding(.horizontal, 14)
                            .frame(height: 34)
                            .background(LiveActivityStyle.denyButtonFill)
                            .clipShape(Capsule())
                            .contentShape(Capsule())
                    }
                    .buttonStyle(.plain)

                    Button(intent: ApproveWaitingStepIntent(
                        cascadeId: focusCascadeId,
                        stepIndex: state.pendingApprovalStepIndex ?? -1,
                        requestId: state.pendingApprovalRequestId ?? "",
                        shownAtEpochMs: shownAtMs
                    )) {
                        HStack(spacing: PocketIonSpacing.s6) {
                            Image(systemName: "checkmark")
                                .font(.system(size: 12.5, weight: .bold))
                            Text(PocketIonWords.allow(LiveActivityLocale.language(isChinese: isZh)))
                                .font(.system(size: 13, weight: .semibold))
                        }
                        .foregroundStyle(LiveActivityStyle.allowButtonInk)
                        .padding(.horizontal, 14)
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
                    hostName: focusHost,
                    isChinese: isZh,
                    isStale: false
                ))
                .font(.system(size: 12, weight: .regular))
                .foregroundStyle(state.phase == .completed ? LiveActivityStyle.emerald : LiveActivityStyle.inkSecondary)
                .lineLimit(1)
            }
        }
        .padding(14)
        .background(LiveActivityStyle.lockCardTint)
    }

    // MARK: Lock Screen · Several Agents Grouped (`v2-ios-live-lock` — up to 3 rows, 38pt each, <= 160pt total)

    private var lockScreenMultiAgentBody: some View {
        let isZh = LiveActivityLocale.isChinese(preferredLanguageCode: state.preferredLanguageCode)
        let agents = Array((state.topAgents ?? []).prefix(3))
        let groupedNotLive = isStale || state.processingAction == .next
        let headerSummary = state.portfolioSummaryLabel(isChinese: isZh, isStale: groupedNotLive)
            ?? LiveActivityLocale.t("Conversations", "对话", isChinese: isZh)

        return VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: PocketIonSpacing.s8) {
                AntigravityBrandMark(size: 15, appearance: .dark)
                Text("PocketIon · \(headerSummary)")
                    .font(.system(size: 12, weight: .regular))
                    .foregroundStyle(LiveActivityStyle.inkSecondary)
                    .lineLimit(1)
                Spacer(minLength: 0)
            }
            .frame(height: CGFloat(LiveActivityLayoutBudget.lockScreenGroupedHeaderHeight))
            .padding(.bottom, PocketIonSpacing.s4)

            ForEach(Array(agents.enumerated()), id: \.element.id) { index, agent in
                if index > 0 {
                    Rectangle()
                        .fill(LiveActivityStyle.hairline)
                        .frame(height: 1)
                        .padding(.leading, 36)
                }
                multiAgentRow(agent, isZh: isZh, groupedNotLive: groupedNotLive)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(LiveActivityStyle.lockCardTint)
    }

    private func multiAgentRow(
        _ agent: AntigravityActivityAttributes.AgentSummaryItem,
        isZh: Bool,
        groupedNotLive: Bool
    ) -> some View {
        let destination = URL(string: "pocketion://cascade/\(agent.id)") ?? URL(string: "pocketion://home")!
        let rowStale = groupedNotLive && agent.phase != .completed && agent.phase != .failed && agent.phase != .unread
        let isRowJustRead = agent.isJustRead == true
        let rowPhase: AntigravityActivityAttributes.Phase = isRowJustRead ? .completed : agent.phase
        let rowShownAtMs: Int = {
            if let shown = agent.shownAt {
                return Int((shown.timeIntervalSince1970 * 1000.0).rounded())
            }
            return Int(state.shownAtEpochMs)
        }()

        return HStack(spacing: 10) {
            PocketIonLiveStatusMark(
                phase: rowPhase,
                size: 26,
                isOfflineOrStale: rowStale
            )

            VStack(alignment: .leading, spacing: 1) {
                Text(agent.title)
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(LiveActivityStyle.inkPrimary)
                    .lineLimit(1)
                if (agent.phase == .unread || agent.phase == .failed) && !isRowJustRead, let finishedAt = agent.finishedAt {
                    LiveActivityFinishedLine(agent: agent, finishedAt: finishedAt, isZh: isZh)
                } else {
                    Text(state.rowSubtitle(agent, isChinese: isZh))
                        .font(.system(size: 12))
                        .foregroundStyle(LiveActivityStyle.inkSecondary)
                        .lineLimit(1)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            if agent.phase == .waitingApproval && !rowStale {
                Link(destination: destination) {
                    Text(PocketIonWords.review(LiveActivityLocale.language(isChinese: isZh)))
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(LiveActivityStyle.allowButtonInk)
                        .padding(.horizontal, PocketIonSpacing.s12)
                        .frame(height: 30)
                        .background(LiveActivityStyle.allowButtonFill)
                        .clipShape(Capsule())
                }
            } else if isRowJustRead {
                HStack(spacing: 4) {
                    Image(systemName: "checkmark")
                        .font(.system(size: 11, weight: .bold))
                        .foregroundStyle(LiveActivityStyle.emerald)
                    Text(LiveActivityLocale.t("Read", "已读", isChinese: isZh))
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(LiveActivityStyle.emerald)
                        .lineLimit(1)
                }
            } else if agent.phase == .unread || agent.phase == .failed {
                Button(intent: MarkReadIntent(
                    cascadeId: agent.id,
                    shownAtEpochMs: rowShownAtMs
                )) {
                    Text(LiveActivityLocale.t("Mark read", "标为已读", isChinese: isZh))
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(LiveActivityStyle.inkPrimary)
                        .padding(.horizontal, PocketIonSpacing.s12)
                        .frame(height: 30)
                        .background(LiveActivityStyle.denyButtonFill)
                        .clipShape(Capsule())
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(LiveActivityLocale.t("Mark read", "标为已读", isChinese: isZh))
            } else if rowStale {
                if let syncedAt = state.syncedAt {
                    LiveActivityRelativeAgeText(finishedAt: syncedAt, fontSize: 12, isZh: isZh)
                        .frame(maxWidth: 64, alignment: .trailing)
                }
            } else {
                Group {
                    if agent.phase == .running, let startedAt = agent.startedAt {
                        LiveActivityRunningClock(startedAt: startedAt, alignment: .trailing)
                            .frame(maxWidth: 64, alignment: .trailing)
                    } else {
                        Text(agent.trailingLabel)
                    }
                }
                .font(.system(size: 12, weight: .regular, design: .monospaced))
                .monospacedDigit()
                .foregroundStyle(LiveActivityStyle.inkSecondary)
                .lineLimit(1)
            }
        }
        .frame(height: 38)
    }

    // MARK: Apple Watch Smart Stack (`.supplementalActivityFamilies([.small])` — privacy-safe)

    private var watchSmartStackBody: some View {
        let isZh = LiveActivityLocale.isChinese(preferredLanguageCode: state.preferredLanguageCode)
        let focusTitle = state.focusTitle ?? attributes.cascadeTitle
        let focusHost = PocketIonComputerWords.label(
            state.effectiveFocusHostName(fallback: attributes.hostName),
            LiveActivityLocale.language(isChinese: isZh)
        )
        let markPhase: AntigravityActivityAttributes.Phase = (state.isJustAllowed == true || state.isJustRead == true)
            ? .completed
            : state.phase
        let isNotLiveOrSyncing = effectiveStale || effectiveSyncing
        let badge = state.smallCardBadge(isChinese: isZh, isStale: effectiveStale)
        let badgeColor: Color = {
            if isNotLiveOrSyncing { return LiveActivityStyle.inkSecondary }
            if badge.isAnswer { return LiveActivityStyle.emerald }
            return markPhase.stateColor ?? LiveActivityStyle.inkSecondary
        }()

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
            HStack(spacing: PocketIonSpacing.s6) {
                PocketIonLiveStatusMark(
                    phase: markPhase,
                    size: 18,
                    isOfflineOrStale: isNotLiveOrSyncing
                )
                Text(badge.word)
                    .font(.system(size: 11, weight: .bold))
                    .foregroundStyle(badgeColor)
                    .lineLimit(1)
                Spacer(minLength: PocketIonSpacing.s2)
            }

            Text(focusTitle)
                .font(.system(size: 13.5, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
                .lineLimit(1)

            if effectiveStale {
                LiveActivityNotLiveLine(state: state, isZh: isZh, fontSize: 11)
            } else if effectiveSyncing {
                Text(PocketIonWords.syncing(LiveActivityLocale.language(isChinese: isZh)))
                    .font(.system(size: 11))
                    .foregroundStyle(LiveActivityStyle.inkSecondary)
                    .lineLimit(1)
            } else {
                Text(state.lockScreenDetailSubtitle(
                    hostName: focusHost,
                    isChinese: isZh,
                    isStale: false
                ).replacingOccurrences(of: "\n", with: " · "))
                .font(.system(size: 11))
                .foregroundStyle(LiveActivityStyle.inkSecondary)
                .lineLimit(1)
            }
        }
        .padding(.horizontal, 10)
        .padding(.vertical, PocketIonSpacing.s8)
        .background(LiveActivityStyle.lockCardTint)
    }
}

// MARK: - UE13 v2 Showcase Spec Board (Preserves All 7 ESDD Accessibility IDs + Live Queue States)

public struct AntigravityLiveActivitySpecShowcaseView: View {
    @State private var isWaitingApproved: Bool = false
    @State private var isUnreadMarkedRead: Bool = false

    public init() {}

    public init(store: AntigravitySessionStore) {}

    public var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: 14) {
                specHeader

                LazyVGrid(
                    columns: [
                        GridItem(.flexible(), spacing: 10, alignment: .top),
                        GridItem(.flexible(), spacing: 10, alignment: .top)
                    ],
                    spacing: 10
                ) {
                    compactRunningTile
                    compactWaitingTile
                    minimalRingTile
                    compactDoneTile
                    compactUnreadTile
                    compactFailedTile
                    compactNotLiveTile
                    compactNotLiveSingleTile
                }

                expandedRunningTile
                expandedWaitingTile
                expandedUnreadTile
                expandedNotLiveRunningTile
                expandedNotLiveNoStepsTile
                expandedNotLiveWaitingTile
                expandedSyncingTile
                lockScreenSingleUnreadTile
                lockScreenSingleAgentTile
                lockScreenSingleNotLiveTile
                lockScreenMultiAgentTile
                lockScreenMultiAgentNotLiveTile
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
                HStack(spacing: PocketIonSpacing.s8) {
                    legendItem(color: LiveActivityStyle.amber, label: "Needs you")
                    legendItem(color: LiveActivityStyle.brandStroke, label: "Running")
                    legendItem(color: LiveActivityStyle.emerald, label: "Unread")
                }
            }
            Text("Designed to 393×852 HIG budgets first (compact 52.33pt, expanded .bottom 77pt <= 81pt, Lock Screen <= 160pt). Commands & replies stay hidden on Lock Screen.")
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

    /// Where a compact island is, for the UI test that reads its colours. The mark itself is hidden from accessibility.
    private func compactPillAnchor(_ phase: AntigravityActivityAttributes.Phase) -> some View {
        Color.clear
            .frame(width: 158, height: 36.67)
            .allowsHitTesting(false)
            .accessibilityElement()
            .accessibilityIdentifier("live-activity-spec-\(phase.rawValue)")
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
            .overlay { compactPillAnchor(.running) }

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
                    PocketIonLiveStatusMark(phase: .waitingApproval, size: 22)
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
            .overlay { compactPillAnchor(.waitingApproval) }

            Text("Compact · Needs you")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
            Text("Amber gap dot · 24pt terminal badge (front of queue)")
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
                        PocketIonLiveStatusMark(phase: .waitingApproval, size: 22)
                    }

                    ZStack {
                        Circle()
                            .fill(LiveActivityStyle.islandBlack)
                            .frame(width: 28, height: 28)
                            .overlay(Circle().stroke(LiveActivityStyle.hairline, lineWidth: 1))
                        PocketIonLiveStatusMark(phase: .unread, size: 18)
                    }
                }
            }
            .accessibilityIdentifier("di-minimal-ring")

            Text("Minimal & 28pt limited")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
            Text("22pt standard · 18pt limited · follows front of queue")
                .font(.system(size: 11))
                .foregroundStyle(LiveActivityStyle.inkSecondary)
                .lineLimit(2)
        }
    }

    // MARK: 4. Compact Done / Just Read (`di-compact-done`)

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
            .overlay { compactPillAnchor(.completed) }

            Text("Compact · Just read / Done")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
            Text("No dot + check · ends after 1s on last read")
                .font(.system(size: 11))
                .foregroundStyle(LiveActivityStyle.inkSecondary)
                .lineLimit(2)
        }
    }

    // MARK: 4b. Compact Unread (`di-compact-unread`)

    private static let threeUnread = AntigravityActivityAttributes.ContentState(
        statusRaw: AntigravityActivityAttributes.Phase.unread.rawValue,
        currentStepIndex: 4,
        totalSteps: 4,
        activeToolAction: "",
        unreadCount: 3,
        frontPhase: .unread
    )

    private var compactUnreadTile: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            ZStack {
                RoundedRectangle(cornerRadius: PocketIonRadii.iconBadge, style: .continuous)
                    .fill(LiveActivityStyle.showcaseTileBg)
                    .frame(height: 54)

                HStack {
                    PocketIonLiveStatusMark(phase: .unread, size: 22)
                    Spacer()
                    LiveActivityCompactTrailingView(state: Self.threeUnread, isStale: false, isZh: false)
                }
                .padding(.horizontal, PocketIonSpacing.s12)
                .frame(width: 158, height: 36.67)
                .background(LiveActivityStyle.islandBlack)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(LiveActivityStyle.hairline, lineWidth: 1))
            }
            .accessibilityIdentifier("di-compact-unread")
            .overlay { compactPillAnchor(.unread) }

            Text("Compact · Unread")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
            Text("Emerald dot in gap + count")
                .font(.system(size: 11))
                .foregroundStyle(LiveActivityStyle.inkSecondary)
                .lineLimit(2)
        }
    }

    // MARK: 4c. Compact Failed (`di-compact-failed`)

    private var compactFailedTile: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            ZStack {
                RoundedRectangle(cornerRadius: PocketIonRadii.iconBadge, style: .continuous)
                    .fill(LiveActivityStyle.showcaseTileBg)
                    .frame(height: 54)

                HStack {
                    PocketIonLiveStatusMark(phase: .failed, size: 22)
                    Spacer()
                    Circle()
                        .fill(LiveActivityStyle.coral)
                        .frame(width: 8, height: 8)
                }
                .padding(.horizontal, PocketIonSpacing.s12)
                .frame(width: 158, height: 36.67)
                .background(LiveActivityStyle.islandBlack)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(LiveActivityStyle.hairline, lineWidth: 1))
            }
            .accessibilityIdentifier("di-compact-failed")
            .overlay { compactPillAnchor(.failed) }

            Text("Compact · Failed")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
            Text("Coral dot in gap + trailing coral dot")
                .font(.system(size: 11))
                .foregroundStyle(LiveActivityStyle.inkSecondary)
                .lineLimit(2)
        }
    }

    // MARK: 5. Expanded Running (`di-expanded-running`)

    private var expandedRunningTile: some View {
        let attributes = AntigravityActivityAttributes(
            cascadeId: "cas-rate-limiter",
            cascadeTitle: "Add rate limiter",
            hostName: "MacBook Pro",
            workspaceName: "ledger-svc",
            branchName: "main"
        )
        let state = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Running the tests",
            elapsedSeconds: 372,
            runningTaskCount: 1,
            waitingTaskCount: 1,
            focusTitle: "Dark mode for settings",
            focusCascadeId: "cas-dark-settings",
            focusWorkspaceName: "pocketion",
            focusHostName: "Cloud",
            focusIndex: 1,
            queueCount: 3,
            unreadCount: 1,
            frontCascadeId: "cas-rate-limiter",
            frontPhase: .waitingApproval
        )
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                HStack {
                    PocketIonLiveStatusMark(phase: .running, size: 28)
                    Spacer()
                    HStack(spacing: 5) {
                        Text("2/3")
                            .font(.system(size: 13, weight: .semibold, design: .monospaced))
                            .foregroundStyle(LiveActivityStyle.inkPrimary)
                        Image(systemName: "chevron.right")
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundStyle(LiveActivityStyle.inkPrimary)
                    }
                    .frame(width: 60, height: 32)
                    .background(LiveActivityStyle.denyButtonFill)
                    .clipShape(Capsule())
                }
                AntigravityExpandedIslandBottomView(attributes: attributes, state: state)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, 14)
            .background(LiveActivityStyle.islandBlack)
            .clipShape(RoundedRectangle(cornerRadius: 44, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 44, style: .continuous)
                    .stroke(LiveActivityStyle.hairline, lineWidth: 1)
            )
            .accessibilityIdentifier("di-expanded-running")

            Text("Expanded · Running with 2/3 › switcher (timer inline)")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
        }
    }

    // MARK: 6. Expanded Waiting (`di-expanded-waiting`)

    private var expandedWaitingTile: some View {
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
            activeToolAction: "Needs approval",
            pendingApprovalCommand: "vegeta attack -rate=2000/s -duration=30s",
            elapsedSeconds: 161,
            runningTaskCount: 1,
            waitingTaskCount: 1,
            focusTitle: "Add rate limiter",
            focusCascadeId: "cas-rate-limiter",
            showCommandInDynamicIsland: true,
            hasPendingCommandApproval: true,
            isJustAllowed: isWaitingApproved,
            focusWorkspaceName: "ledger-svc",
            focusHostName: "MacBook Pro",
            focusIndex: 0,
            queueCount: 3,
            unreadCount: 1,
            frontCascadeId: "cas-rate-limiter",
            frontPhase: .waitingApproval
        )
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                HStack {
                    PocketIonLiveStatusMark(phase: isWaitingApproved ? .completed : .waitingApproval, size: 28)
                    Spacer()
                    HStack(spacing: 5) {
                        Text("1/3")
                            .font(.system(size: 13, weight: .semibold, design: .monospaced))
                            .foregroundStyle(LiveActivityStyle.inkPrimary)
                        Image(systemName: "chevron.right")
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundStyle(LiveActivityStyle.inkPrimary)
                    }
                    .frame(width: 60, height: 32)
                    .background(LiveActivityStyle.denyButtonFill)
                    .clipShape(Capsule())
                }
                AntigravityExpandedIslandBottomView(attributes: attributes, state: state)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, 14)
            .background(LiveActivityStyle.islandBlack)
            .clipShape(RoundedRectangle(cornerRadius: 44, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 44, style: .continuous)
                    .stroke(LiveActivityStyle.hairline, lineWidth: 1)
            )
            .accessibilityIdentifier("di-expanded-waiting")

            Text("Expanded · Needs you (command opt-in, 1/3 › switcher)")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
        }
    }

    // MARK: 6a. Expanded Unread (`di-expanded-unread`)

    private var expandedUnreadTile: some View {
        let attributes = AntigravityActivityAttributes(
            cascadeId: "cas-rate-limiter",
            cascadeTitle: "Add rate limiter",
            hostName: "MacBook Pro",
            workspaceName: "ledger-svc",
            branchName: "main"
        )
        let state = AntigravityActivityAttributes.ContentState(
            statusRaw: AntigravityActivityAttributes.Phase.unread.rawValue,
            currentStepIndex: 0,
            totalSteps: 0,
            activeToolAction: "New reply",
            runningTaskCount: 1,
            waitingTaskCount: 1,
            focusTitle: "Fix flaky retry test",
            focusCascadeId: "cas-flaky-test",
            focusWorkspaceName: "ledger-svc",
            focusHostName: "MacBook Pro",
            focusIndex: 2,
            queueCount: 3,
            unreadCount: 1,
            finishedAt: Date().addingTimeInterval(-300),
            isJustRead: isUnreadMarkedRead,
            frontCascadeId: "cas-rate-limiter",
            frontPhase: .waitingApproval
        )
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                HStack {
                    PocketIonLiveStatusMark(phase: isUnreadMarkedRead ? .completed : .unread, size: 28)
                    Spacer()
                    HStack(spacing: 5) {
                        Text("3/3")
                            .font(.system(size: 13, weight: .semibold, design: .monospaced))
                            .foregroundStyle(LiveActivityStyle.inkPrimary)
                        Image(systemName: "chevron.right")
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundStyle(LiveActivityStyle.inkPrimary)
                    }
                    .frame(width: 60, height: 32)
                    .background(LiveActivityStyle.denyButtonFill)
                    .clipShape(Capsule())
                }
                AntigravityExpandedIslandBottomView(attributes: attributes, state: state)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, 14)
            .background(LiveActivityStyle.islandBlack)
            .clipShape(RoundedRectangle(cornerRadius: 44, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 44, style: .continuous)
                    .stroke(LiveActivityStyle.hairline, lineWidth: 1)
            )
            .accessibilityIdentifier("di-expanded-unread")

            Text("Expanded · Unread (Mark read in place, 77pt consistent height)")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
        }
    }

    // MARK: 6b. Lock Screen Single Unread (`lockscreen-single-unread-card`)

    private var lockScreenSingleUnreadTile: some View {
        let attributes = AntigravityActivityAttributes(
            cascadeId: "cas-flaky-test",
            cascadeTitle: "Fix flaky retry test",
            hostName: "MacBook Pro",
            workspaceName: "ledger-svc",
            branchName: "main"
        )
        let state = AntigravityActivityAttributes.ContentState(
            statusRaw: AntigravityActivityAttributes.Phase.unread.rawValue,
            currentStepIndex: 0,
            totalSteps: 0,
            activeToolAction: "New reply",
            focusTitle: "Fix flaky retry test",
            focusCascadeId: "cas-flaky-test",
            focusWorkspaceName: "ledger-svc",
            focusHostName: "MacBook Pro",
            unreadCount: 1,
            finishedAt: Date().addingTimeInterval(-300)
        )
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            AntigravityLiveActivityView(attributes: attributes, state: state)
                .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 24, style: .continuous)
                        .stroke(LiveActivityStyle.hairline, lineWidth: 1)
                )
                .accessibilityIdentifier("lockscreen-single-unread-card")

            Text("Lock Screen · One unread (105pt, no progress bar, Mark read)")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
        }
    }

    // MARK: 6c. Lock Screen Single Agent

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
            activeToolAction: "Needs approval",
            pendingApprovalCommand: nil,
            elapsedSeconds: 161,
            hasPendingCommandApproval: true
        )
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            AntigravityLiveActivityView(attributes: attributes, state: state)
                .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 24, style: .continuous)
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
            activeToolAction: "Needs approval",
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
                    trailingLabel: "6:12"
                ),
                AntigravityActivityAttributes.AgentSummaryItem(
                    id: "cas-flaky-test",
                    title: "Fix flaky retry test",
                    subtitle: "MacBook Pro · new reply",
                    phase: .unread,
                    trailingLabel: "Mark read",
                    finishedAt: Date().addingTimeInterval(-300)
                )
            ],
            unreadCount: 1
        )
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            AntigravityLiveActivityView(attributes: attributes, state: state)
                .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 24, style: .continuous)
                        .stroke(LiveActivityStyle.hairline, lineWidth: 1)
                )
                .accessibilityIdentifier("lockscreen-multi-agent-card")

            Text("Lock Screen · Several agents (up to 3 rows, Review white, Mark read dark)")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
        }
    }

    // MARK: 8. Not live & Syncing Showcase States (`v2-ds-live-queue` sections 1, 3, 4)

    private var compactNotLiveTile: some View {
        let state = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Running the tests",
            runningTaskCount: 2,
            waitingTaskCount: 2,
            queueCount: 6,
            unreadCount: 2,
            frontPhase: .running,
            syncedAt: Date().addingTimeInterval(-540)
        )
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            ZStack {
                RoundedRectangle(cornerRadius: PocketIonRadii.iconBadge, style: .continuous)
                    .fill(LiveActivityStyle.showcaseTileBg)
                    .frame(height: 54)

                HStack {
                    PocketIonLiveStatusMark(phase: .running, size: 22, isOfflineOrStale: true)
                    Spacer()
                    LiveActivityCompactTrailingView(state: state, isStale: true, isZh: false)
                }
                .padding(.horizontal, PocketIonSpacing.s12)
                .frame(width: 158, height: 36.67)
                .background(LiveActivityStyle.islandBlack)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(LiveActivityStyle.hairline, lineWidth: 1))
            }
            .accessibilityIdentifier("di-compact-not-live")

            Text("Compact · Not live")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
            Text("Grey mark · grey 6 (all cards in queue)")
                .font(.system(size: 11))
                .foregroundStyle(LiveActivityStyle.inkSecondary)
                .lineLimit(2)
        }
    }

    private var compactNotLiveSingleTile: some View {
        let state = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Running the tests",
            runningTaskCount: 1,
            queueCount: 1,
            frontPhase: .running,
            syncedAt: Date().addingTimeInterval(-540)
        )
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            ZStack {
                RoundedRectangle(cornerRadius: PocketIonRadii.iconBadge, style: .continuous)
                    .fill(LiveActivityStyle.showcaseTileBg)
                    .frame(height: 54)

                HStack {
                    PocketIonLiveStatusMark(phase: .running, size: 22, isOfflineOrStale: true)
                    Spacer()
                    LiveActivityCompactTrailingView(state: state, isStale: true, isZh: false)
                }
                .padding(.horizontal, PocketIonSpacing.s12)
                .frame(width: 158, height: 36.67)
                .background(LiveActivityStyle.islandBlack)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(LiveActivityStyle.hairline, lineWidth: 1))
            }
            .accessibilityIdentifier("di-compact-not-live-single")

            Text("Compact · Not live (1)")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
            Text("Grey mark · no number when only one")
                .font(.system(size: 11))
                .foregroundStyle(LiveActivityStyle.inkSecondary)
                .lineLimit(2)
        }
    }

    private func expandedNotLiveShell(
        attributes: AntigravityActivityAttributes,
        state: AntigravityActivityAttributes.ContentState,
        isStale: Bool,
        switcherLabel: String?,
        accessibilityId: String,
        caption: String
    ) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                HStack {
                    PocketIonLiveStatusMark(phase: state.phase, size: 28, isOfflineOrStale: true)
                    Spacer()
                    if let switcherLabel {
                        HStack(spacing: 5) {
                            Text(switcherLabel)
                                .font(.system(size: 13, weight: .semibold, design: .monospaced))
                                .foregroundStyle(LiveActivityStyle.inkPrimary)
                            Image(systemName: "chevron.right")
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundStyle(LiveActivityStyle.inkPrimary)
                        }
                        .frame(width: 60, height: 32)
                        .background(LiveActivityStyle.denyButtonFill)
                        .clipShape(Capsule())
                    }
                }
                AntigravityExpandedIslandBottomView(attributes: attributes, state: state, isStale: isStale)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, 14)
            .background(LiveActivityStyle.islandBlack)
            .clipShape(RoundedRectangle(cornerRadius: 44, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 44, style: .continuous)
                    .stroke(LiveActivityStyle.hairline, lineWidth: 1)
            )
            .accessibilityIdentifier(accessibilityId)

            Text(caption)
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
        }
    }

    private var expandedNotLiveRunningTile: some View {
        let attributes = AntigravityActivityAttributes(
            cascadeId: "cas-dark-settings",
            cascadeTitle: "Dark mode for settings",
            hostName: "Cloud",
            workspaceName: "pocketion",
            branchName: "main"
        )
        let state = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Running the tests",
            runningTaskCount: 2,
            waitingTaskCount: 2,
            focusTitle: "Dark mode for settings",
            focusCascadeId: "cas-dark-settings",
            focusWorkspaceName: "pocketion",
            focusHostName: "Cloud",
            focusIndex: 2,
            queueCount: 6,
            unreadCount: 2,
            frontCascadeId: "cas-rate-limiter",
            frontPhase: .waitingApproval,
            syncedAt: Date().addingTimeInterval(-540)
        )
        return expandedNotLiveShell(
            attributes: attributes,
            state: state,
            isStale: true,
            switcherLabel: "3/6",
            accessibilityId: "di-expanded-not-live-running",
            caption: "Expanded · Not live · Running (4 of 7, 9m ago — no bar, no clock)"
        )
    }

    private var expandedNotLiveNoStepsTile: some View {
        let attributes = AntigravityActivityAttributes(
            cascadeId: "cas-audit-logs",
            cascadeTitle: "Rotate the audit logs",
            hostName: "MacBook Pro",
            workspaceName: "ledger-svc",
            branchName: "main"
        )
        let state = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 0,
            totalSteps: 0,
            activeToolAction: "Working",
            runningTaskCount: 2,
            waitingTaskCount: 2,
            focusTitle: "Rotate the audit logs",
            focusCascadeId: "cas-audit-logs",
            focusWorkspaceName: "ledger-svc",
            focusHostName: "MacBook Pro",
            focusIndex: 3,
            queueCount: 6,
            unreadCount: 2,
            frontCascadeId: "cas-rate-limiter",
            frontPhase: .waitingApproval,
            syncedAt: Date().addingTimeInterval(-540)
        )
        return expandedNotLiveShell(
            attributes: attributes,
            state: state,
            isStale: true,
            switcherLabel: "4/6",
            accessibilityId: "di-expanded-not-live-no-steps",
            caption: "Expanded · Not live · No steps known (9m ago)"
        )
    }

    private var expandedNotLiveWaitingTile: some View {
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
            activeToolAction: "Needs approval",
            runningTaskCount: 2,
            waitingTaskCount: 2,
            focusTitle: "Add rate limiter",
            focusCascadeId: "cas-rate-limiter",
            hasPendingCommandApproval: true,
            focusWorkspaceName: "ledger-svc",
            focusHostName: "MacBook Pro",
            focusIndex: 0,
            queueCount: 6,
            unreadCount: 2,
            frontCascadeId: "cas-rate-limiter",
            frontPhase: .waitingApproval,
            syncedAt: Date().addingTimeInterval(-540)
        )
        return expandedNotLiveShell(
            attributes: attributes,
            state: state,
            isStale: true,
            switcherLabel: "1/6",
            accessibilityId: "di-expanded-not-live-waiting",
            caption: "Expanded · Not live · Needs approval (no Deny, no Allow)"
        )
    }

    private var expandedSyncingTile: some View {
        let attributes = AntigravityActivityAttributes(
            cascadeId: "cas-dark-settings",
            cascadeTitle: "Dark mode for settings",
            hostName: "Cloud",
            workspaceName: "pocketion",
            branchName: "main"
        )
        let state = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Running the tests",
            runningTaskCount: 2,
            waitingTaskCount: 2,
            focusTitle: "Dark mode for settings",
            focusCascadeId: "cas-dark-settings",
            focusWorkspaceName: "pocketion",
            focusHostName: "Cloud",
            focusIndex: 2,
            queueCount: 6,
            unreadCount: 2,
            frontCascadeId: "cas-rate-limiter",
            frontPhase: .waitingApproval,
            processingAction: .next,
            syncedAt: Date().addingTimeInterval(-540)
        )
        return expandedNotLiveShell(
            attributes: attributes,
            state: state,
            isStale: false,
            switcherLabel: "3/6",
            accessibilityId: "di-expanded-syncing",
            caption: "Expanded · After › (grey mark, small ring + Syncing, no buttons)"
        )
    }

    private var lockScreenSingleNotLiveTile: some View {
        let attributes = AntigravityActivityAttributes(
            cascadeId: "cas-dark-settings",
            cascadeTitle: "Dark mode for settings",
            hostName: "Cloud",
            workspaceName: "pocketion",
            branchName: "main"
        )
        let state = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Running the tests",
            focusTitle: "Dark mode for settings",
            focusCascadeId: "cas-dark-settings",
            focusWorkspaceName: "pocketion",
            focusHostName: "Cloud",
            syncedAt: Date().addingTimeInterval(-540)
        )
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            AntigravityLiveActivityView(attributes: attributes, state: state, isStale: true)
                .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 24, style: .continuous)
                        .stroke(LiveActivityStyle.hairline, lineWidth: 1)
                )
                .accessibilityIdentifier("lockscreen-single-not-live-card")

            Text("Lock Screen · One not live (grey mark, no clock, no bar)")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
        }
    }

    private var lockScreenMultiAgentNotLiveTile: some View {
        let attributes = AntigravityActivityAttributes(
            cascadeId: "cas-rate-limiter",
            cascadeTitle: "Add rate limiter",
            hostName: "MacBook Pro",
            workspaceName: "ledger-svc",
            branchName: "main"
        )
        let syncedAt = Date().addingTimeInterval(-540)
        let state = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.waiting.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Needs approval",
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
                    subtitle: "Cloud · 4 of 7 done",
                    phase: .running,
                    trailingLabel: "6:12"
                ),
                AntigravityActivityAttributes.AgentSummaryItem(
                    id: "cas-flaky-test",
                    title: "Fix flaky CI retry",
                    subtitle: "MacBook Pro · new reply",
                    phase: .unread,
                    trailingLabel: "Mark read",
                    finishedAt: Date().addingTimeInterval(-300)
                )
            ],
            queueCount: 3,
            unreadCount: 1,
            syncedAt: syncedAt
        )
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            AntigravityLiveActivityView(attributes: attributes, state: state, isStale: true)
                .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 24, style: .continuous)
                        .stroke(LiveActivityStyle.hairline, lineWidth: 1)
                )
                .accessibilityIdentifier("lockscreen-multi-agent-not-live-card")

            Text("Lock Screen · Mixed not live (Not live · 1 unread, stale rows show age, Unread keeps Mark read)")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(LiveActivityStyle.inkPrimary)
        }
    }
}
