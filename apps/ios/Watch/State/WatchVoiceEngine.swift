import AVFoundation
import AntigravityData
import Foundation
import os
#if os(watchOS)
import WatchKit
#endif

/// How loud it was lately, oldest first. Written while recording, read by the bars.
public final class WatchSoundMeter: Sendable {
    public static let barCount = 14
    private static let quiet: Float = -45

    private let levels = OSAllocatedUnfairLock(initialState: [Double](repeating: 0, count: barCount))

    /// From 0 for silence to 1.
    public func latest() -> [Double] { levels.withLock { $0 } }

    func reset() {
        levels.withLock { $0 = [Double](repeating: 0, count: Self.barCount) }
    }

    func add(decibels: Float) {
        let level = Double(max(0, min(1, (decibels - Self.quiet) / -Self.quiet)))
        levels.withLock { $0 = Array($0.dropFirst()) + [level] }
    }
}

/// The Watch's microphone. It records packed sound into a file, so that half a minute is small enough to send and is still
/// there when the app was put to sleep in between.
public actor WatchVoiceEngine {
    public enum Problem: Error, Equatable, Sendable {
        case notAllowed
        case unavailable
    }

    private static let logger = Logger(subsystem: "com.thousandtimes.pocketion", category: "WatchVoice")
    private static let sampleRate = 16_000.0
    private static let bitRate = 24_000
    private static let meterInterval = Duration.milliseconds(60)
    /// Brief trailing capture after the finger lifts so the last syllable is not clipped on stop.
    private static let finishTailDrain = Duration.milliseconds(150)

    private let meter: WatchSoundMeter
    private var recorder: AVAudioRecorder?
    private var metering: Task<Void, Never>?
    /// Finished, and waiting for the finger to send it or throw it away.
    private var finished: URL?

    public init(meter: WatchSoundMeter) {
        self.meter = meter
    }

    public nonisolated static var permission: AVAudioApplication.recordPermission {
        AVAudioApplication.shared.recordPermission
    }

    public nonisolated static func askPermission() async -> Bool {
        await AVAudioApplication.requestRecordPermission()
    }

    public func start() throws {
        discard()
        guard Self.permission == .granted else { throw Problem.notAllowed }
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.record, mode: .default)
            // The wrist says when the finger leaves the pill and comes back, and that is while it records.
            try? session.setAllowHapticsAndSystemSoundsDuringRecording(true)
            try session.setActive(true)
            let url = FileManager.default.temporaryDirectory.appending(path: "voice-\(UUID().uuidString).m4a")
            let recorder = try AVAudioRecorder(url: url, settings: [
                AVFormatIDKey: kAudioFormatMPEG4AAC,
                AVSampleRateKey: Self.sampleRate,
                AVNumberOfChannelsKey: 1,
                AVEncoderBitRateKey: Self.bitRate,
            ])
            recorder.isMeteringEnabled = true
            recorder.prepareToRecord()
            guard recorder.record() else { throw Problem.unavailable }
            self.recorder = recorder
            startMetering()
        } catch {
            Self.logger.error("Recording didn't start: \(error.localizedDescription, privacy: .public)")
            discard()
            throw Problem.unavailable
        }
    }

    /// The microphone goes off, the recording stays.
    public func pause() {
        guard let recorder else { return }
        metering?.cancel()
        metering = nil
        recorder.stop()
        finished = recorder.url
        self.recorder = nil
        meter.reset()
        release()
    }

    /// Hands the recording over. `nil` when there is none.
    public func finish() -> URL? {
        pause()
        defer { finished = nil }
        return finished
    }

    /// Hands the recording over for sending, briefly draining the microphone if still recording so
    /// trailing syllables right as the finger lifts are preserved.
    public func finishForSend() async -> URL? {
        if let active = recorder, active.isRecording {
            try? await Task.sleep(for: Self.finishTailDrain)
            guard recorder === active else { return nil }
        }
        return finish()
    }

    public func discard() {
        pause()
        guard let url = finished else { return }
        finished = nil
        do {
            try FileManager.default.removeItem(at: url)
        } catch {
            Self.logger.error("A recording could not be removed: \(error.localizedDescription, privacy: .public)")
        }
    }

    private func startMetering() {
        meter.reset()
        metering = Task { [weak self] in
            while !Task.isCancelled {
                await self?.measure()
                try? await Task.sleep(for: Self.meterInterval)
            }
        }
    }

    private func measure() {
        guard let recorder, recorder.isRecording else { return }
        recorder.updateMeters()
        meter.add(decibels: recorder.averagePower(forChannel: 0))
    }

    private func release() {
        do {
            try AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        } catch {
            // Something else already has the sound.
            Self.logger.info("The audio session was not given back: \(error.localizedDescription, privacy: .public)")
        }
    }
}

/// The system's own page for speaking and typing, for when the iPhone can't hear.
@MainActor
public enum WatchSystemDictation {
    public enum Outcome: Equatable, Sendable {
        case said(String)
        /// Closed without words.
        case closed
        case couldntOpen
    }

    public static func present() async -> Outcome {
        #if os(watchOS)
        guard let controller = WKApplication.shared().visibleInterfaceController else { return .couldntOpen }
        return await withCheckedContinuation { continuation in
            controller.presentTextInputController(withSuggestions: nil, allowedInputMode: .plain) { results in
                let text = (results as? [String])?.first?.trimmingCharacters(in: .whitespacesAndNewlines)
                continuation.resume(returning: text.flatMap { $0.isEmpty ? nil : .said($0) } ?? .closed)
            }
        }
        #else
        return .couldntOpen
        #endif
    }
}
