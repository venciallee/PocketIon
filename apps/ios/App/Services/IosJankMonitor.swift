import Foundation
import Observation
#if canImport(UIKit)
import UIKit
#endif
#if canImport(QuartzCore)
import QuartzCore
#endif
#if canImport(Darwin)
import Darwin
#endif

/// One recorded iOS frame hitch/jank sample for Developer Options.
public struct IosJankEvent: Sendable, Equatable, Identifiable {
    public let id = UUID()
    public let timestamp: Date
    public let durationMs: Double
    public let screenTag: String
    public let severity: String
}

/// Opt-in `CADisplayLink` frame-hitch and resident memory monitor for Developer Options.
///
/// Strictly inert (no display link scheduled) until `setEnabled(true)` is called.
@MainActor
@Observable
public final class IosJankMonitor {
    public static let shared = IosJankMonitor()

    public private(set) var isMonitoring: Bool = false
    public private(set) var refreshRateHz: Int = 60
    public private(set) var totalFrames: Int = 0
    public private(set) var jankyFrames: Int = 0
    public private(set) var severeJankFrames: Int = 0
    public private(set) var frozenFrames: Int = 0
    public private(set) var maxFrameMs: Double = 0
    public private(set) var recentFps: Int = 0
    public private(set) var recentEvents: [IosJankEvent] = []

    public var jankPercent: Double {
        guard totalFrames > 0 else { return 0 }
        return (Double(jankyFrames) * 100.0) / Double(totalFrames)
    }

    @ObservationIgnored private var currentScreenTag: String = "App"
    #if canImport(QuartzCore) && canImport(UIKit)
    private final class DisplayLinkProxy: NSObject {
        private let onTick: @MainActor (CADisplayLink) -> Void

        init(onTick: @escaping @MainActor (CADisplayLink) -> Void) {
            self.onTick = onTick
            super.init()
        }

        @objc func tick(_ link: CADisplayLink) {
            MainActor.assumeIsolated {
                onTick(link)
            }
        }
    }

    @ObservationIgnored private var displayLink: CADisplayLink?
    @ObservationIgnored private var displayLinkProxy: DisplayLinkProxy?
    #endif
    @ObservationIgnored private var lastTimestamp: CFTimeInterval = 0
    @ObservationIgnored private var fpsWindowStart: CFTimeInterval = 0
    @ObservationIgnored private var fpsWindowFrames: Int = 0

    private static let maxRecentEvents = 20
    private static let severeJankMs = 100.0
    private static let frozenFrameMs = 500.0
    private static let maxSaneGapMs = 10_000.0

    private init() {}

    public func setCurrentScreen(_ tag: String) {
        let clean = tag.trimmingCharacters(in: .whitespacesAndNewlines)
        if !clean.isEmpty {
            currentScreenTag = String(clean.prefix(32))
        }
    }

    public func setEnabled(_ enabled: Bool) {
        guard enabled != isMonitoring else { return }
        isMonitoring = enabled
        lastTimestamp = 0
        fpsWindowStart = 0
        fpsWindowFrames = 0
        #if canImport(QuartzCore) && canImport(UIKit)
        if enabled {
            let proxy = DisplayLinkProxy { [weak self] link in
                self?.handleFrame(link)
            }
            let link = CADisplayLink(target: proxy, selector: #selector(DisplayLinkProxy.tick(_:)))
            link.add(to: .main, forMode: .common)
            displayLinkProxy = proxy
            displayLink = link
        } else {
            displayLink?.invalidate()
            displayLink = nil
            displayLinkProxy = nil
        }
        #endif
    }

    public func reset() {
        lastTimestamp = 0
        fpsWindowStart = 0
        fpsWindowFrames = 0
        totalFrames = 0
        jankyFrames = 0
        severeJankFrames = 0
        frozenFrames = 0
        maxFrameMs = 0
        recentFps = 0
        recentEvents = []
    }

    public func formatReportLines(now: Date = Date()) -> String {
        let pctStr = String(format: "%.1f", jankPercent)
        let maxStr = String(format: "%.1f", maxFrameMs)
        var lines: [String] = [
            "Jank Monitor: enabled=\(isMonitoring) hz=\(refreshRateHz) fps=\(recentFps) frames=\(totalFrames) jank=\(jankyFrames) (\(pctStr)%) severe>100ms=\(severeJankFrames) frozen>500ms=\(frozenFrames) max=\(maxStr)ms"
        ]
        if !recentEvents.isEmpty {
            lines.append("Recent Frame Stalls (\(recentEvents.count)):")
            for ev in recentEvents.prefix(10) {
                let ageSec = max(0, Int(now.timeIntervalSince(ev.timestamp)))
                lines.append("  [-\(ageSec)s] \(ev.screenTag) \(String(format: "%.1f", ev.durationMs))ms (\(ev.severity))")
            }
        }
        return lines.joined(separator: "\n")
    }

    public func readMemorySummary() -> String {
        #if canImport(Darwin)
        var info = task_vm_info_data_t()
        var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size) / 4
        let result: kern_return_t = withUnsafeMutablePointer(to: &info) { ptr in
            ptr.withMemoryRebound(to: integer_t.self, capacity: Int(count)) { intPtr in
                task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), intPtr, &count)
            }
        }
        if result == KERN_SUCCESS {
            let footprintMb = Double(info.phys_footprint) / (1024.0 * 1024.0)
            return String(format: "Footprint %.1f MB", footprintMb)
        }
        #endif
        return "Footprint n/a"
    }

    #if canImport(QuartzCore) && canImport(UIKit)
    private func handleFrame(_ link: CADisplayLink) {
        let now = link.timestamp
        if lastTimestamp == 0 {
            lastTimestamp = now
            fpsWindowStart = now
            fpsWindowFrames = 0
            return
        }
        let expectedInterval = max(0.004, link.targetTimestamp - link.timestamp)
        let observedHz = Int((1.0 / expectedInterval).rounded())
        if observedHz >= 30 && observedHz <= 240 {
            refreshRateHz = observedHz
        }
        let deltaMs = (now - lastTimestamp) * 1000.0
        lastTimestamp = now
        if deltaMs <= 0 || deltaMs > Self.maxSaneGapMs {
            fpsWindowStart = now
            fpsWindowFrames = 0
            return
        }
        fpsWindowFrames += 1
        let windowElapsed = now - fpsWindowStart
        if windowElapsed >= 1.0 {
            recentFps = Int((Double(fpsWindowFrames) / windowElapsed).rounded())
            fpsWindowStart = now
            fpsWindowFrames = 0
        }
        totalFrames += 1
        if deltaMs > maxFrameMs {
            maxFrameMs = deltaMs
        }
        let jankThresholdMs = max(20.0, expectedInterval * 1000.0 * 1.5)
        guard deltaMs >= jankThresholdMs else { return }

        jankyFrames += 1
        let severity: String
        if deltaMs >= Self.frozenFrameMs {
            frozenFrames += 1
            severeJankFrames += 1
            severity = "frozen"
        } else if deltaMs >= Self.severeJankMs {
            severeJankFrames += 1
            severity = "severe"
        } else {
            severity = "jank"
        }
        recentEvents.insert(
            IosJankEvent(
                timestamp: Date(),
                durationMs: deltaMs,
                screenTag: currentScreenTag,
                severity: severity
            ),
            at: 0
        )
        if recentEvents.count > Self.maxRecentEvents {
            recentEvents.removeLast(recentEvents.count - Self.maxRecentEvents)
        }
    }
    #endif
}
