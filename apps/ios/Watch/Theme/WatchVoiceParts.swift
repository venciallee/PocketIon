import AntigravityData
import SwiftUI

// MARK: - Sizes

public enum WatchVoiceMetrics {
    /// The pill next to the circle, whatever the control was before.
    public static var pillWidth: CGFloat {
        WatchTypography.screenWidth - 2 * WatchMetrics.shapeEdge - WatchMetrics.control - WatchMetrics.sibling
    }

    static let barWidth: CGFloat = 3
    static let barGap: CGFloat = 3.6
    static let flatBar: CGFloat = 4
    static let tallestBar: CGFloat = 20
    static let arrow: CGFloat = 26
    static let ring: CGFloat = 1
    /// Pages of words begin a little higher than rows.
    static let wordsY: CGFloat = 84.5
    static let wordsGap: CGFloat = 7
    static let nameMaxWidth: CGFloat = 176
    /// All fourteen, or the last ones where the pill is shorter.
    static var barsShown: Int {
        let room = pillWidth - WatchPillMetrics.leading - WatchMetrics.pair - arrow - (WatchMetrics.control - arrow) / 2
        return max(1, min(WatchSoundMeter.barCount, Int((room + barGap) / (barWidth + barGap))))
    }
    /// One bar after the other, from the arrow to the left.
    static let barDelay = 0.016
    static let sampleBars: [CGFloat] = [6, 9, 14, 10, 17, 12, 20, 15, 9, 16, 11, 7, 13, 8]
}

// MARK: - The control that is held

extension EnvironmentValues {
    /// The page a control stands on, so that only this page changes while you speak.
    @Entry var watchFrameID: UUID?
    @Entry public var watchLanguage: AppLanguage = .english
}

/// Hold it and speak, let go to send. A tap goes on without the finger. The look of the control comes from outside.
public struct WatchHoldToSpeakButton<Label: View>: View {
    @Environment(WatchVoiceSession.self) private var voice: WatchVoiceSession?
    @Environment(\.watchFrameID) private var frameID
    @Environment(\.watchLanguage) private var language
    @State private var width: CGFloat = 0
    @State private var isTouched = false
    @State private var isIgnored = false
    @State private var lastTouch = Date.distantPast

    private let target: WatchVoiceTarget
    private let ignoresTouch: (CGPoint) -> Bool
    private let accessibilityName: String
    private let accessibilityId: String
    private let label: Label

    /// How long after the finger the system may still report its tap.
    private static var tapEcho: TimeInterval { 0.3 }

    public init(
        _ target: WatchVoiceTarget,
        accessibilityName: String,
        accessibilityId: String,
        ignoresTouch: @escaping (CGPoint) -> Bool = { _ in false },
        @ViewBuilder label: () -> Label
    ) {
        self.target = target
        self.accessibilityName = accessibilityName
        self.accessibilityId = accessibilityId
        self.ignoresTouch = ignoresTouch
        self.label = label()
    }

    public var body: some View {
        Group {
            // Never while you speak: the button would go from under the finger.
            if let voice, voice.usesDictation(), !voice.isSpeaking {
                // The iPhone can't hear. The system's page writes the words down, and says over them what they are for.
                TextFieldLink(prompt: Text(PocketIonWords.sayWhat(language))) {
                    touchableLabel
                } onSubmit: { words in
                    voice.onWords(target, words)
                }
            } else {
                Button {
                    // The finger has done it already. What is left is VoiceOver and Double Tap.
                    guard !isTouched, Date().timeIntervalSince(lastTouch) > Self.tapEcho else { return }
                    voice?.activate(target, frame: frameID, width: width)
                } label: {
                    touchableLabel
                }
            }
        }
        .buttonStyle(WatchTactileButtonStyle())
        .watchTouch(
            onMove: { value in
                if !isTouched {
                    isTouched = true
                    isIgnored = ignoresTouch(value.startLocation)
                    if !isIgnored { voice?.fingerLanded(on: target, frame: frameID, width: width) }
                }
                if !isIgnored { voice?.fingerMoved(distanceOffPill: distanceOffPill(value.location)) }
            },
            onLift: { value in
                finishTouch()
                if !isIgnored { voice?.fingerLifted(distanceOffPill: distanceOffPill(value.location)) }
            },
            onLoss: {
                finishTouch()
                if !isIgnored { voice?.interrupt() }
            }
        )
        .watchPrimaryDoubleTap(enabled: voice?.isSpeaking != true)
        .onGeometryChange(for: CGFloat.self, of: \.size.width) { width = $0 }
        .accessibilityLabel(accessibilityName)
        .accessibilityIdentifier(accessibilityId)
    }

    private var touchableLabel: some View {
        label
            .frame(minHeight: WatchMetrics.touchTarget)
            .contentShape(Rectangle())
    }

    private func finishTouch() {
        isTouched = false
        lastTouch = Date()
    }

    /// While you speak the pill is as wide as the row allows and ends where this control ends.
    private func distanceOffPill(_ point: CGPoint) -> CGFloat {
        let left = width - WatchVoiceMetrics.pillWidth
        let top = (WatchMetrics.touchTarget - WatchMetrics.control) / 2
        let x = max(left - point.x, point.x - width, 0)
        let y = max(top - point.y, point.y - (top + WatchMetrics.control), 0)
        return hypot(x, y)
    }
}

/// Hold to speak, Hold to reply, Hold to answer: the pill beside the circle.
public struct WatchVoicePill: View {
    @Environment(\.watchLanguage) private var language
    private let target: WatchVoiceTarget
    private let isPrimary: Bool
    private let accessibilityId: String

    public init(_ target: WatchVoiceTarget, isPrimary: Bool = false, accessibilityId: String) {
        self.target = target
        self.isPrimary = isPrimary
        self.accessibilityId = accessibilityId
    }

    public var body: some View {
        WatchHoldToSpeakButton(target, accessibilityName: spokenName, accessibilityId: accessibilityId) {
            WatchPillLabel(words, shortTitle: PocketIonWords.speak(language), systemName: "mic", isPrimary: isPrimary)
        }
    }

    /// Nobody holds anything with VoiceOver.
    private var spokenName: String {
        switch target {
        case .newTask: return PocketIonWords.newTaskByVoice(language)
        case .reply: return PocketIonWords.replyByVoice(language)
        case .answer: return words
        }
    }

    private var words: String {
        switch target {
        case .newTask: return PocketIonWords.holdToSpeak(language)
        case .reply: return PocketIonWords.holdToReply(language)
        case .answer: return PocketIonWords.holdToAnswer(language)
        }
    }
}

// MARK: - While you speak

/// Takes the place of the control row: cancel on the left, the bars and the arrow on the right.
struct WatchSpeakingRow: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.watchLanguage) private var language
    let phase: WatchHoldToSpeak.Phase
    let voice: WatchVoiceSession
    @State private var isWide = false

    private var isArmed: Bool { phase == .offPill }

    var body: some View {
        HStack(spacing: 0) {
            cancel
            Spacer(minLength: WatchMetrics.sibling)
            Button(action: voice.send) { pill }
                .buttonStyle(WatchTactileButtonStyle())
                .watchPrimaryDoubleTap(enabled: phase == .handsFree)
                .accessibilityLabel(PocketIonWords.send(language))
                .accessibilityIdentifier("watch.voice.send")
        }
        // Until the finger is up, it still belongs to the control below.
        .allowsHitTesting(phase == .handsFree)
        .onAppear {
            withAnimation(WatchMotion.adaptive(WatchMotion.move, reduceMotion: reduceMotion)) { isWide = true }
        }
        .animation(WatchMotion.fade, value: isArmed)
    }

    private var cancel: some View {
        let horizontalOutset = (WatchMetrics.touchTarget - WatchMetrics.control) / 2
        return Button(action: voice.cancel) {
            Image(systemName: "xmark")
                .font(.system(size: 12, weight: isArmed ? .bold : .semibold))
                .foregroundStyle(isArmed ? WatchTheme.v2InkOnPrimaryCTA : WatchTheme.ink)
                .frame(width: WatchMetrics.control, height: WatchMetrics.control)
                .background {
                    if isArmed { Circle().fill(WatchTheme.coral) } else { WatchGlassCapsuleBackground() }
                }
                .frame(width: WatchMetrics.touchTarget, height: WatchMetrics.touchTarget)
                .contentShape(Rectangle())
        }
        .buttonStyle(WatchTactileButtonStyle())
        .padding(.horizontal, -horizontalOutset)
        .accessibilityLabel(PocketIonWords.cancel(language))
        .accessibilityIdentifier("watch.voice.cancel")
    }

    private var pill: some View {
        HStack(spacing: 0) {
            WatchSoundBars(
                meter: voice.meter,
                isFlat: isArmed,
                isSample: voice.isSample,
                color: isArmed ? WatchTheme.coral : WatchTheme.ink
            )
            Spacer(minLength: 0)
            arrow
        }
        .padding(.leading, WatchPillMetrics.leading)
        .padding(.trailing, (WatchMetrics.control - WatchVoiceMetrics.arrow) / 2)
        .frame(width: isWide || reduceMotion ? WatchVoiceMetrics.pillWidth : startWidth, height: WatchMetrics.control, alignment: .trailing)
        .background(WatchGlassCapsuleBackground())
        .clipShape(Capsule())
        .overlay {
            if isArmed { Capsule().strokeBorder(WatchTheme.coral, lineWidth: 1) }
        }
        .frame(height: WatchMetrics.touchTarget)
        .contentShape(Rectangle())
    }

    private var startWidth: CGFloat {
        voice.startWidth > 0 ? min(voice.startWidth, WatchVoiceMetrics.pillWidth) : WatchVoiceMetrics.pillWidth
    }

    private var arrow: some View {
        ZStack {
            if isArmed {
                Circle().strokeBorder(WatchTheme.coral, lineWidth: WatchVoiceMetrics.ring)
            } else {
                Circle().fill(WatchTheme.ink)
                Image(systemName: "arrow.up")
                    .font(.system(size: 12, weight: .bold))
                    .foregroundStyle(WatchTheme.v2InkOnPrimaryCTA)
            }
        }
        .frame(width: WatchVoiceMetrics.arrow, height: WatchVoiceMetrics.arrow)
    }
}

/// Fourteen bars that move with the sound.
struct WatchSoundBars: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scenePhase
    let meter: WatchSoundMeter
    let isFlat: Bool
    let isSample: Bool
    let color: Color
    @State private var isGrown = false

    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / WatchMotion.waveformFPS, paused: isSample || isFlat || scenePhase != .active)) { _ in
            let levels = meter.latest()
            HStack(spacing: WatchVoiceMetrics.barGap) {
                ForEach((WatchSoundMeter.barCount - WatchVoiceMetrics.barsShown)..<WatchSoundMeter.barCount, id: \.self) { index in
                    Capsule()
                        .fill(color)
                        .frame(width: WatchVoiceMetrics.barWidth, height: height(at: index, levels: levels))
                        .scaleEffect(isGrown || reduceMotion ? 1 : 0, anchor: .trailing)
                        .opacity(isGrown ? 1 : 0)
                        .animation(growing(index), value: isGrown)
                }
            }
        }
        .frame(height: WatchVoiceMetrics.tallestBar)
        .animation(isSample ? nil : .linear(duration: 0.05), value: isFlat)
        .onAppear { isGrown = true }
        .accessibilityHidden(true)
    }

    private func growing(_ index: Int) -> Animation {
        guard !reduceMotion else { return WatchMotion.fade }
        return WatchMotion.move.delay(Double(WatchSoundMeter.barCount - 1 - index) * WatchVoiceMetrics.barDelay)
    }

    private func height(at index: Int, levels: [Double]) -> CGFloat {
        if isFlat { return WatchVoiceMetrics.flatBar }
        if isSample { return WatchVoiceMetrics.sampleBars[index] }
        let room = WatchVoiceMetrics.tallestBar - WatchVoiceMetrics.flatBar
        return WatchVoiceMetrics.flatBar + room * levels[index]
    }
}

/// Whom you speak to, and the two ways out.
struct WatchSpeakingWords: View {
    @Environment(\.watchLanguage) private var language
    let phase: WatchHoldToSpeak.Phase
    let page: WatchVoiceSession.Page

    private var isArmed: Bool { phase == .offPill }

    var body: some View {
        VStack(alignment: .leading, spacing: WatchVoiceMetrics.wordsGap) {
            Text(whom)
                .watchFont(.glance)
                .lineLimit(1)
                .frame(maxWidth: WatchVoiceMetrics.nameMaxWidth, alignment: .leading)
                .accessibilityIdentifier("watch.voice.whom")
            Text(heading)
                .watchFont(.read, weight: .semibold)
                .foregroundStyle(isArmed ? WatchTheme.coral : WatchTheme.ink)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("watch.voice.heading")
            Text(help)
                .watchFont(.glance)
                .foregroundStyle(WatchTheme.soft)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("watch.voice.help")
        }
        .contentTransition(.identity)
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, WatchMetrics.wordEdge)
    }

    /// The sentence soft, the name in it strong.
    private var whom: AttributedString {
        let name = page.name
        var line = AttributedString(page.target.isNewTask ? PocketIonWords.on(name, language) : PocketIonWords.to(name, language))
        line.foregroundColor = WatchTheme.soft
        if let range = line.range(of: name) {
            line[range].foregroundColor = WatchTheme.ink
            line[range].inlinePresentationIntent = .stronglyEmphasized
        }
        return line
    }

    private var heading: String {
        if isArmed { return PocketIonWords.releaseToCancel(language) }
        return phase == .handsFree ? PocketIonWords.tapToSend(language) : PocketIonWords.releaseToSend(language)
    }

    private var help: String {
        if isArmed { return PocketIonWords.slideBackToGoOn(language) }
        return phase == .handsFree ? PocketIonWords.takeYourTime(language) : PocketIonWords.slideOffToCancel(language)
    }
}

extension WatchVoiceTarget {
    /// The name of the page while you speak.
    func pageName(_ language: AppLanguage) -> String {
        switch self {
        case .reply: return PocketIonWords.reply(language)
        case .answer: return PocketIonWords.answer(language)
        case .newTask: return PocketIonWords.newTask(language)
        }
    }
}

/// Lies over a page while you speak from it: whom you speak to, and the row with the bars.
struct WatchSpeakingPage: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let phase: WatchHoldToSpeak.Phase
    let page: WatchVoiceSession.Page
    let voice: WatchVoiceSession
    @State private var hasRisen = false

    var body: some View {
        let verticalOutset = (WatchMetrics.touchTarget - WatchMetrics.control) / 2
        return ZStack(alignment: .top) {
            WatchSpeakingRow(phase: phase, voice: voice)
                .padding(.horizontal, WatchMetrics.shapeEdge)
                .padding(.top, WatchMetrics.controlRowY - verticalOutset)
            WatchSpeakingWords(phase: phase, page: page)
                .offset(y: hasRisen || reduceMotion ? 0 : WatchMetrics.sibling)
                .padding(.top, WatchVoiceMetrics.wordsY)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        // What lies below can't be touched while you go on without a finger.
        .background {
            if phase == .handsFree { Color.clear.contentShape(Rectangle()) }
        }
        .onAppear {
            withAnimation(WatchMotion.adaptive(WatchMotion.move, reduceMotion: reduceMotion)) { hasRisen = true }
        }
    }
}
