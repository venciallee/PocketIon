import AntigravityData
import SwiftUI

// The pieces a conversation is made of on the Watch: v2-ds-watch-chat, v2-ds-watch-render, v2-ds-watch-asks.

extension EnvironmentValues {
    /// Rings stand still on pictures, and in tests that wait until nothing moves.
    @Entry var watchHoldsStill = false
}

enum WatchChatMetrics {
    /// The boards' words begin a little over the content of the frame.
    static let wordsLift: CGFloat = -2
    static let wordsY = WatchMetrics.contentStartY + wordsLift
    /// Between a sign and its line.
    static let signGap: CGFloat = 6
    static let sign: CGFloat = 13
    static let ring: CGFloat = 14
    static let dot: CGFloat = 8
    /// Cards reach further out than the words.
    static let cardOutset = WatchMetrics.shapeEdge - WatchMetrics.wordEdge
    /// Between a turn and the next one, besides the usual gap.
    static let turnGap = WatchMetrics.sibling * 2
    /// A finger needs this much. The words on it are smaller.
    static let touch: CGFloat = 44
}

// MARK: - Letters

/// The boards set lines a little closer than the system does.
private struct WatchBoardLines: ViewModifier {
    /// Over the size of the letters: 17 has lines of 19.5.
    private static let lead: CGFloat = 2.5

    @ScaledMetric private var size: CGFloat
    /// The system's letters stand lower in their line than those of the boards.
    @ScaledMetric private var lift: CGFloat

    init(_ style: WatchTypeStyle) {
        _lift = ScaledMetric(wrappedValue: Self.lift(style), relativeTo: style.relativeTextStyle)
        _size = ScaledMetric(
            wrappedValue: style.baseSize(compact: WatchTypography.isCompactWatch), relativeTo: style.relativeTextStyle
        )
    }

    func body(content: Content) -> some View {
        if #available(watchOS 26.0, *) {
            content.lineHeight(.exact(points: size + Self.lead)).offset(y: -lift)
        } else {
            content
        }
    }

    private static func lift(_ style: WatchTypeStyle) -> CGFloat {
        switch style {
        case .read: return 3.25
        case .act: return 1
        case .glance, .mono: return 1.75
        }
    }
}

extension View {
    func watchBoardLines(_ style: WatchTypeStyle) -> some View {
        modifier(WatchBoardLines(style))
    }
}

// MARK: - Signs

/// An open ring that turns once a second. Without motion it stands still and still says that something goes on.
struct WatchTurningRing: View {
    private static let share: CGFloat = 16.4 / 24
    private static let strokeShare: CGFloat = 2.2 / 24
    private static let length: CGFloat = 305.0 / 360
    private static let start: Double = -25
    private static let frame: Double = 1.0 / 15

    var size = WatchChatMetrics.ring
    var tint = WatchTheme.ink
    var turns = true

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.isLuminanceReduced) private var isLuminanceReduced
    @Environment(\.watchHoldsStill) private var holdsStill

    var body: some View {
        if turns, !reduceMotion, !isLuminanceReduced, !holdsStill, scenePhase == .active {
            TimelineView(.animation(minimumInterval: Self.frame)) { context in
                let turn = context.date.timeIntervalSinceReferenceDate / WatchMotion.ringSpinDuration
                ring(at: turn.truncatingRemainder(dividingBy: 1) * 360)
            }
        } else {
            ring(at: 0)
        }
    }

    private func ring(at angle: Double) -> some View {
        Circle()
            .trim(from: 0, to: Self.length)
            .stroke(tint, style: StrokeStyle(lineWidth: size * Self.strokeShare, lineCap: .round))
            .frame(width: size * Self.share, height: size * Self.share)
            .rotationEffect(.degrees(Self.start + angle))
            .frame(width: size, height: size)
            .accessibilityHidden(true)
    }
}

/// `>_` without the window around it that the system's sign has.
private struct WatchPromptSign: Shape {
    func path(in rect: CGRect) -> Path {
        func point(_ x: CGFloat, _ y: CGFloat) -> CGPoint {
            CGPoint(x: rect.minX + rect.width * x / 24, y: rect.minY + rect.height * y / 24)
        }
        return Path { path in
            path.move(to: point(5, 7))
            path.addLine(to: point(10, 12))
            path.addLine(to: point(5, 17))
            path.move(to: point(12.5, 17))
            path.addLine(to: point(19, 17))
        }
    }
}

struct WatchStepSign: View {
    private static let strokeShare: CGFloat = 2.2 / 24
    private static let glyphShare: CGFloat = 0.85

    let glyph: WatchStepGlyph
    let tint: Color

    var body: some View {
        let size = WatchChatMetrics.sign
        Group {
            if glyph == .command {
                WatchPromptSign()
                    .stroke(tint, style: StrokeStyle(lineWidth: size * Self.strokeShare, lineCap: .round, lineJoin: .round))
            } else {
                Image(systemName: systemName)
                    .font(.system(size: size * Self.glyphShare, weight: .semibold))
                    .foregroundStyle(tint)
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }

    private var systemName: String {
        switch glyph {
        case .command: return "terminal"
        case .edit: return "pencil"
        case .read: return "doc"
        case .folder: return "folder"
        case .search: return "magnifyingglass"
        case .web, .browser: return "globe"
        case .tool: return "wrench.adjustable"
        case .picture: return "photo"
        case .thought: return "sparkle"
        case .subagent: return "person"
        case .other: return "circle.dotted"
        }
    }
}

// MARK: - Hold to answer

/// The longest sentence of the pills. Its letters stand closer, so that it isn't cut on a large Watch.
struct WatchAnswerPill: View {
    private static let leading: CGFloat = 12
    private static let tracking: CGFloat = -0.45

    let target: WatchVoiceTarget

    @Environment(\.watchLanguage) private var language

    var body: some View {
        let words = PocketIonWords.holdToAnswer(language)
        WatchHoldToSpeakButton(target, accessibilityName: words, accessibilityId: "watch.chat.answerPill") {
            HStack(spacing: 0) {
                WatchPillWords(words, short: PocketIonWords.speak(language))
                    .tracking(Self.tracking)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Image(systemName: "mic")
                    .font(.system(size: WatchPillMetrics.glyph, weight: .semibold))
                    .frame(width: WatchPillMetrics.sign, height: WatchPillMetrics.sign)
            }
            .foregroundStyle(WatchTheme.ink)
            .padding(.leading, Self.leading)
            .padding(.trailing, WatchPillMetrics.trailing)
            .frame(height: WatchMetrics.control)
            .background(WatchGlassCapsuleBackground())
            .frame(maxWidth: .infinity, minHeight: WatchMetrics.touchTarget, maxHeight: WatchMetrics.touchTarget)
            .contentShape(Rectangle())
        }
    }
}

// MARK: - Lines

/// A sign and one line of small words. Not a button.
struct WatchSignLine<Sign: View>: View {
    private static var smallest: CGFloat { 0.6 }

    let words: String
    var weight: Font.Weight = .regular
    var tint = WatchTheme.soft
    var isStruck = false
    /// Says what to do, so large letters get smaller before anything is cut.
    var isWhole = false
    @ViewBuilder let sign: () -> Sign

    var body: some View {
        HStack(spacing: WatchChatMetrics.signGap) {
            sign()
            Text(words)
                .strikethrough(isStruck)
                .watchFont(.glance, weight: weight)
                .watchBoardLines(.glance)
                .foregroundStyle(tint)
                .lineLimit(1)
                .minimumScaleFactor(isWhole ? Self.smallest : 1)
        }
    }
}

/// Worked 39s · 1 failed, and what it did last under it.
struct WatchWorkView: View {
    let work: WatchWorkLine

    @Environment(\.watchLanguage) private var language
    @Environment(PageNow.self) private var pageNow: PageNow?

    var body: some View {
        VStack(alignment: .leading, spacing: WatchMetrics.pair) {
            if let title = work.title(language) {
                // Without room for both only the time stays.
                ViewThatFits(in: .horizontal) {
                    line(title, withDetail: true)
                    line(title, withDetail: false)
                }
                .accessibilityElement()
                .accessibilityLabel(work.title(style: .voice, language)?.sentence ?? title.sentence)
                .accessibilityIdentifier("watch.chat.work")
            }
            if let ask = work.ask {
                WatchSignLine(words: words(of: ask, style: .row)) { WatchStepSign(glyph: .command, tint: WatchTheme.soft) }
                    .accessibilityElement()
                    .accessibilityLabel(words(of: ask, style: .voice))
                    .accessibilityIdentifier("watch.chat.settledAsk")
            } else if let step = work.lastStep {
                let tint = step.isFailed ? WatchTheme.coral : WatchTheme.soft
                WatchSignLine(words: step.text, tint: tint, isStruck: step.isSkipped) {
                    WatchStepSign(glyph: step.glyph, tint: tint)
                }
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("watch.chat.lastStep")
            }
        }
    }

    private func line(_ title: WatchWorkTitle, withDetail: Bool) -> some View {
        let isAlone = title.detail == nil || !withDetail
        return HStack(spacing: 0) {
            Text(title.text).foregroundStyle(title.isFailed && title.detail == nil ? WatchTheme.coral : WatchTheme.soft)
            if !isAlone, let detail = title.detail {
                Text(" · \(detail)").foregroundStyle(title.isDetailFailed ? WatchTheme.coral : WatchTheme.soft)
            }
        }
        .watchFont(.glance, weight: .semibold)
        .watchBoardLines(.glance)
        .lineLimit(1)
    }

    /// You allowed go test · 5m
    private func words(of ask: WatchSettledAsk, style: PocketIonTime.Style) -> String {
        let page = pageNow ?? PageNow()
        let ago = PocketIonTime.agoOrNil(ask.at, now: page.now, timeZone: page.timeZone, style: style, language)
        return [ask.words(language), ago].compactMap { $0 }.joined(separator: " · ")
    }
}

/// The amber line of a conversation that waits: Needs approval · 3m
struct WatchNeedLine: View {
    let need: WatchNeed

    @Environment(\.watchLanguage) private var language
    @Environment(PageNow.self) private var pageNow: PageNow?

    var body: some View {
        WatchSignLine(words: words(.row), weight: .semibold, tint: WatchTheme.amber, isWhole: true) {
            WatchStatusDot(color: WatchTheme.amber, size: WatchChatMetrics.dot)
        }
        .accessibilityElement()
        .accessibilityLabel(words(.voice))
        .accessibilityIdentifier("watch.chat.need")
    }

    private func words(_ style: PocketIonTime.Style) -> String {
        let page = pageNow ?? PageNow()
        let ago = PocketIonTime.agoOrNil(need.since, now: page.now, timeZone: page.timeZone, style: style, language)
        return [need.words(language), ago].compactMap { $0 }.joined(separator: " · ")
    }
}

/// Without a way to the agent: what is shown is from before.
struct WatchCutLine: View {
    let link: WatchLinkState
    let snapshot: WatchCompanionSnapshot

    @Environment(\.watchLanguage) private var language

    var body: some View {
        HStack(spacing: WatchChatMetrics.signGap) {
            sign
            WatchCachedText(words: words, snapshot: snapshot)
                .watchFont(.glance, weight: .semibold)
                .watchBoardLines(.glance)
                .foregroundStyle(WatchTheme.soft)
                .lineLimit(1)
                .minimumScaleFactor(0.6)
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("watch.chat.cachedLabel")
    }

    private var words: String {
        switch link {
        case .hostOffline(let name): return PocketIonWords.whatOffline(name, language)
        case .signInNeeded: return PocketIonWords.signInNeeded(language)
        case .phoneNoNetwork: return PocketIonWords.noNetwork(language)
        case .phoneUnreachable, .ok: return PocketIonWords.cached(language)
        }
    }

    @ViewBuilder private var sign: some View {
        switch link {
        case .hostOffline, .signInNeeded: WatchStatusDot(color: WatchTheme.coral, size: WatchChatMetrics.dot)
        case .phoneNoNetwork: WatchCutSign(link: link)
        case .phoneUnreachable, .ok: WatchTurningRing(tint: WatchTheme.greyDot, turns: false)
        }
    }
}

/// Coral, crossed out: the part of the way that is missing.
struct WatchCutSign: View {
    let link: WatchLinkState

    var body: some View {
        Image(systemName: link.approvalBlockedSymbolName)
            .font(.system(size: WatchChatMetrics.sign * 0.9, weight: .semibold))
            .foregroundStyle(WatchTheme.coral)
            .frame(width: WatchChatMetrics.sign, height: WatchChatMetrics.sign)
            .accessibilityHidden(true)
    }
}

/// What it does right now, at the end of the page.
struct WatchLiveLine: View {
    let live: WatchConversationPage.Live
    var progress: WatchPlanProgress?

    @Environment(\.watchLanguage) private var language

    var body: some View {
        VStack(alignment: .leading, spacing: WatchMetrics.pair) {
            if let progress {
                Text(progress.words(language))
                    .watchFont(.glance, weight: .semibold)
                    .watchBoardLines(.glance)
                    .foregroundStyle(WatchTheme.soft)
                    .lineLimit(1)
            }
            WatchSignLine(words: words) { WatchTurningRing() }
        }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.updatesFrequently)
        .accessibilityIdentifier("watch.chat.live")
    }

    private var words: String {
        switch live {
        case .step(let words): return words
        case .working: return PocketIonWords.agentWorking(language)
        case .sending: return PocketIonWords.sending(language) + "…"
        }
    }
}

/// Couldn’t load · Retry
struct WatchRetryLine: View {
    let reason: String
    let canRetry: Bool
    let accessibilityId: String
    let retry: () -> Void

    @Environment(\.watchLanguage) private var language

    var body: some View {
        if canRetry {
            Button(action: retry) {
                (Text("\(reason) · ").foregroundStyle(WatchTheme.soft)
                    + Text(PocketIonWords.retry(language)).foregroundStyle(WatchTheme.ink))
                    .watchFont(.glance, weight: .semibold)
                    .watchBoardLines(.glance)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                    .watchTouchHeight(WatchChatMetrics.ring)
            }
            .buttonStyle(WatchTactileButtonStyle())
            .accessibilityIdentifier(accessibilityId)
        } else {
            Text(reason)
                .watchFont(.glance, weight: .semibold)
                .foregroundStyle(WatchTheme.soft)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
                .accessibilityIdentifier(accessibilityId)
        }
    }
}

extension View {
    /// Lets a finger hit something lower than 44 without making room for it.
    func watchTouchHeight(_ height: CGFloat) -> some View {
        contentShape(Rectangle().inset(by: min(0, (height - WatchChatMetrics.touch) / 2)))
    }
}

// MARK: - Cards

/// The card that was tapped a moment ago, and what it says since.
struct WatchToldCard: Equatable, Sendable {
    /// Long enough to read, then the card is itself again.
    static let duration: Duration = .seconds(3)

    var id: String
    var words: String
}

/// A thing the Watch names: a tile, its name and its kind. It opens on the iPhone and says so in place of the kind.
struct WatchThingCard: View {
    let systemName: String
    let text: WatchCardText
    let told: String?
    let accessibilityId: String
    let action: () -> Void

    @Environment(\.watchLanguage) private var language

    var body: some View {
        WatchRow(
            title: text.name,
            action: action,
            lead: { WatchMark.tile(systemName) },
            subtitle: { WatchThingKind(text: text, told: told) }
        )
        .accessibilityElement(children: .combine)
        .accessibilityHint(PocketIonWords.onIPhone(language))
        .accessibilityIdentifier(accessibilityId)
    }
}

/// The second line of a card.
struct WatchThingKind: View {
    let text: WatchCardText
    let told: String?

    var body: some View {
        Group {
            if let told {
                Text(told).foregroundStyle(WatchTheme.ink)
            } else if let additions = text.additions, let deletions = text.deletions {
                Text("+\(additions) −\(deletions)").foregroundStyle(WatchTheme.soft)
            } else if let kind = text.kind {
                Text(kind).foregroundStyle(WatchTheme.soft)
            }
        }
        .watchFont(.glance)
        .lineLimit(1)
        // On a small Watch the whole line counts more than its size.
        .minimumScaleFactor(0.7)
        .transition(.opacity)
        .animation(WatchMotion.fade, value: told)
    }
}

extension WatchFileCard {
    var systemName: String {
        if role == .tasks { return "checklist" }
        switch kind {
        case .markdown, .document: return "doc.text"
        case .html: return "globe"
        case .link: return "link"
        case .pdf: return "doc.richtext"
        case .notebook: return "book.closed"
        case .image: return "photo"
        case .video: return "play.rectangle"
        case .audio: return "waveform"
        case .code: return "chevron.left.forwardslash.chevron.right"
        case .changes: return "doc.on.doc"
        case .other: return "cube"
        }
    }
}

extension WatchReplyRow {
    var systemName: String {
        switch kind {
        case .code: return "chevron.left.forwardslash.chevron.right"
        case .table: return "tablecells"
        case .diagram: return "flowchart"
        case .formula: return "sum"
        case .slides: return "rectangle.stack"
        case .widget: return "globe"
        case .panel, .plugin: return "powerplug"
        case .signIn: return "key"
        case .file: return file?.systemName ?? "cube"
        case .other: return "cube"
        }
    }
}

// MARK: - Bubbles

/// Your own words: the corner at the bottom right is almost square.
struct WatchBubbleShape: InsettableShape {
    private static let corner: CGFloat = 16
    private static let tail: CGFloat = 4

    private var inset: CGFloat = 0

    func path(in rect: CGRect) -> Path {
        UnevenRoundedRectangle(
            topLeadingRadius: Self.corner, bottomLeadingRadius: Self.corner,
            bottomTrailingRadius: Self.tail, topTrailingRadius: Self.corner, style: .circular
        )
        .path(in: rect.insetBy(dx: inset, dy: inset))
    }

    func inset(by amount: CGFloat) -> WatchBubbleShape {
        var copy = self
        copy.inset += amount
        return copy
    }
}

extension View {
    /// Dashed while it is on its way.
    func watchBubble(isWaiting: Bool = false) -> some View {
        background {
            WatchBubbleShape().fill(Color.white.opacity(isWaiting ? 0.09 : 0.16))
            if isWaiting {
                WatchBubbleShape()
                    .strokeBorder(Color.white.opacity(0.24), style: StrokeStyle(lineWidth: 1, dash: [3, 2]))
            }
        }
    }
}
