import AVFoundation
import AntigravityData
import Foundation
import Observation

/// One time of speaking, from the finger that lands until it is sent or thrown away. The page around it only shows it, so
/// the pill keeps its place under the finger. `WatchHoldToSpeak` decides, this carries it out.
@MainActor
@Observable
public final class WatchVoiceSession {
    /// The page says whom you speak to.
    public struct Page: Equatable, Sendable {
        public var target: WatchVoiceTarget
        /// The computer, the conversation, or the question.
        public var name: String

        public init(target: WatchVoiceTarget, name: String) {
            self.target = target
            self.name = name
        }
    }

    public private(set) var hold = WatchHoldToSpeak()
    public private(set) var page: Page?
    /// The page whose pill was touched. `nil` when it began without a finger: then the page in front shows it.
    public private(set) var frameID: UUID?
    /// How wide the control was that was touched. The pill grows out of it.
    public private(set) var startWidth: CGFloat = 0

    /// The iPhone is out of reach: a tap opens the system's dictation instead.
    @ObservationIgnored public var usesDictation: () -> Bool = { false }
    @ObservationIgnored public var nameOf: (WatchVoiceTarget) -> String = { _ in "" }
    @ObservationIgnored public var onDictate: (WatchVoiceTarget) -> Void = { _ in }
    /// Words from the system's own page.
    @ObservationIgnored public var onWords: (WatchVoiceTarget, String) -> Void = { _, _ in }
    /// With the recording, or without one in samples.
    @ObservationIgnored public var onSend: (WatchVoiceTarget, URL?) -> Void = { _, _ in }
    /// The Watch stops talking first, or it would hear itself.
    @ObservationIgnored public var beforeRecording: () async -> Void = {}
    @ObservationIgnored public var onProblem: (WatchVoiceTarget, WatchVoiceEngine.Problem) -> Void = { _, _ in }
    /// Samples record nothing and play no haptics.
    @ObservationIgnored public var isSample = false

    /// Normally the microphone is on in a fraction of a second. After this it won't come on.
    private static let longestStart: Duration = .seconds(4)

    /// The bars. Flat until the microphone hears something, so moving bars mean that it does.
    public nonisolated let meter: WatchSoundMeter
    @ObservationIgnored private var engine: WatchVoiceEngine
    /// One after the other, so that a quick finger can't stop what hasn't started.
    @ObservationIgnored private var work: Task<Void, Never>?
    @ObservationIgnored private var startLimit: Task<Void, Never>?
    @ObservationIgnored private var limit: Task<Void, Never>?
    /// Said once, not again when the finger lifts.
    @ObservationIgnored private var hasFailed = false
    @ObservationIgnored private var interruptions: Task<Void, Never>?

    public init() {
        let meter = WatchSoundMeter()
        self.meter = meter
        engine = WatchVoiceEngine(meter: meter)
        interruptions = Task { [weak self] in
            for await note in NotificationCenter.default.notifications(named: AVAudioSession.interruptionNotification) {
                let type = (note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt)
                    .flatMap(AVAudioSession.InterruptionType.init)
                if type == .began { self?.interrupt() }
            }
        }
    }

    deinit { interruptions?.cancel() }

    public var isSpeaking: Bool { hold.phase.isSpeaking }
    public var isHandsFree: Bool { hold.phase == .handsFree }
    /// Letting go now throws it away.
    public var isArmed: Bool { hold.phase == .offPill }

    public func isSpeaking(on frame: UUID) -> Bool {
        isSpeaking && (frameID == nil || frameID == frame)
    }

    // MARK: - The finger

    public func fingerLanded(on target: WatchVoiceTarget, frame: UUID?, width: CGFloat) {
        guard !usesDictation() else { return }
        guard isReadyToRecord(for: target) else { return }
        begin(target, frame: frame, width: width) { $0.fingerLanded(at: Date()) }
    }

    public func fingerMoved(distanceOffPill distance: CGFloat) {
        step { $0.fingerMoved(distanceOffPill: distance) }
    }

    public func fingerLifted(distanceOffPill distance: CGFloat) {
        step { $0.fingerLifted(distanceOffPill: distance, at: Date()) }
    }

    // MARK: - Without a finger

    /// VoiceOver, Double Tap, the complication: starts hands free, and the next time sends.
    public func activate(_ target: WatchVoiceTarget, frame: UUID? = nil, width: CGFloat = 0) {
        guard !usesDictation() else { return onDictate(target) }
        guard isSpeaking || isReadyToRecord(for: target) else { return }
        begin(target, frame: frame, width: width) { $0.activated(at: Date()) }
    }

    public func send() {
        step { $0.activated(at: Date()) }
    }

    public func cancel() {
        step { $0.cancelled() }
    }

    /// A call, or the wrist went down.
    public func interrupt() {
        step { $0.interrupted() }
    }

    /// For samples: a page as it looks in the middle of it.
    public func show(_ phase: WatchHoldToSpeak.Phase, _ target: WatchVoiceTarget) {
        isSample = true
        cancel()
        switch phase {
        case .idle: return
        case .handsFree: activate(target)
        case .holding, .offPill: fingerLanded(on: target, frame: nil, width: 0)
        }
        if phase == .offPill { fingerMoved(distanceOffPill: WatchHoldToSpeak.armDistance) }
    }

    // MARK: - Carrying it out

    private func isReadyToRecord(for target: WatchVoiceTarget) -> Bool {
        if isSample { return true }
        switch WatchVoiceEngine.permission {
        case .granted:
            return true
        case .undetermined:
            // watchOS asks, and that takes the finger off the pill. Nothing is recorded this time.
            Task { _ = await WatchVoiceEngine.askPermission() }
            return false
        default:
            onProblem(target, .notAllowed)
            return false
        }
    }

    private func begin(
        _ target: WatchVoiceTarget,
        frame: UUID?,
        width: CGFloat,
        _ change: (inout WatchHoldToSpeak) -> [WatchHoldToSpeak.Effect]
    ) {
        if !isSpeaking {
            page = Page(target: target, name: nameOf(target))
            frameID = frame
            startWidth = width
        }
        step(change)
    }

    /// The finger moves sixty times a second. The page is drawn again only when something came of it.
    private func step(_ change: (inout WatchHoldToSpeak) -> [WatchHoldToSpeak.Effect]) {
        var next = hold
        let effects = change(&next)
        if next != hold { hold = next }
        run(effects)
    }

    private func run(_ effects: [WatchHoldToSpeak.Effect]) {
        for effect in effects {
            switch effect {
            case .startRecording: startRecording()
            case .stopRecording: pauseRecording()
            case .send: finish(sends: true)
            case .throwAway: finish(sends: false)
            case .startHaptic: play(WatchHaptics.start)
            case .stopHaptic: play(WatchHaptics.stop)
            case .clickHaptic: play(WatchHaptics.click)
            }
        }
    }

    private func play(_ haptic: () -> Void) {
        if !isSample { haptic() }
    }

    private func startRecording() {
        guard !isSample, let target = page?.target else { return }
        hasFailed = false
        let engine = engine
        then { [weak self] in
            await self?.beforeRecording()
            do {
                try await engine.start()
                guard let self, self.engine === engine else { return await engine.discard() }
                self.startLimit?.cancel()
            } catch {
                guard let self, self.engine === engine else { return }
                self.fail(target, error as? WatchVoiceEngine.Problem ?? .unavailable)
            }
        }
        startLimit?.cancel()
        startLimit = Task { [weak self] in
            guard (try? await Task.sleep(for: Self.longestStart)) != nil, let self, self.engine === engine else { return }
            // The system holds the microphone back. The next try must not wait behind this one.
            self.engine = WatchVoiceEngine(meter: self.meter)
            self.work = nil
            self.fail(target, .unavailable)
        }
        limit = Task { [weak self] in
            guard (try? await Task.sleep(for: .seconds(WatchHoldToSpeak.longestMessage))) != nil, let self else { return }
            self.step { $0.reachedLimit() }
        }
    }

    private func fail(_ target: WatchVoiceTarget, _ problem: WatchVoiceEngine.Problem) {
        startLimit?.cancel()
        limit?.cancel()
        hasFailed = true
        hold.couldNotRecord()
        onProblem(target, problem)
    }

    private func pauseRecording() {
        limit?.cancel()
        guard !isSample else { return }
        then { [engine] in await engine.pause() }
    }

    private func finish(sends: Bool) {
        limit?.cancel()
        if !sends { startLimit?.cancel() }
        guard let target = page?.target else { return }
        guard !isSample else {
            if sends { onSend(target, nil) }
            return
        }
        then { [weak self, engine] in
            guard sends, let self, self.engine === engine else { return await engine.discard() }
            let sound = await engine.finishForSend()
            guard !self.hasFailed else { return }
            if let sound { self.onSend(target, sound) } else { self.onProblem(target, .unavailable) }
        }
    }

    private func then(_ step: @escaping @MainActor () async -> Void) {
        work = Task { [work] in
            await work?.value
            await step()
        }
    }
}
