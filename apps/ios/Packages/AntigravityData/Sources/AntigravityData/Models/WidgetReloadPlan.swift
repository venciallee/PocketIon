import Foundation

/// Decides when the Home Screen and Lock Screen widgets are drawn again. iOS allows only so many redraws a day, so
/// progress waits for its turn. A dot that goes on or out doesn't: it has to go out when the conversation is opened.
public struct WidgetReloadPlan: Equatable, Sendable {
    public struct Row: Equatable, Sendable {
        let id: String
        let phase: AntigravityActivityAttributes.Phase
        let currentStepIndex: Int
        let totalSteps: Int

        public init(id: String, phase: AntigravityActivityAttributes.Phase, currentStepIndex: Int, totalSteps: Int) {
            self.id = id
            self.phase = phase
            self.currentStepIndex = currentStepIndex
            self.totalSteps = totalSteps
        }
    }

    public struct Content: Equatable, Sendable {
        let isHostOnline: Bool
        let waitingCount: Int
        let runningCount: Int
        let rows: [Row]

        public init(isHostOnline: Bool, waitingCount: Int, runningCount: Int, rows: [Row]) {
            self.isHostOnline = isHostOnline
            self.waitingCount = waitingCount
            self.runningCount = runningCount
            self.rows = rows
        }

        /// Which conversations are shown, and how they are. Running ones only count: each step puts another one of
        /// them first, and that is progress.
        private var states: (settled: Set<String>, running: Int) {
            let settled = rows.filter { $0.phase != .running }.map { "\($0.phase.rawValue):\($0.id)" }
            return (Set(settled), rows.count - settled.count)
        }

        func showsSameStates(as other: Content) -> Bool {
            states == other.states
        }
    }

    /// Shortest time between redraws that only move the progress along.
    public static let progressInterval: TimeInterval = 60

    private struct Shown: Equatable, Sendable {
        let content: Content
        let reloadedAt: Date
    }

    private var shown: Shown?

    public init() {}

    public func isDue(for content: Content, now: Date) -> Bool {
        guard let shown else { return true }
        if content != shown.content {
            if content.waitingCount > 0 || !content.isHostOnline || !shown.content.isHostOnline { return true }
            if !content.showsSameStates(as: shown.content) { return true }
        }
        return !(0..<Self.progressInterval).contains(now.timeIntervalSince(shown.reloadedAt))
    }

    public func showing(_ content: Content, at date: Date) -> WidgetReloadPlan {
        var next = self
        next.shown = Shown(content: content, reloadedAt: date)
        return next
    }
}

/// Serializes persistence work off the main thread while collapsing rapid bursts into the latest value.
///
/// If several updates arrive while a filesystem write is blocked on `openat`/`fsync`/`renameat`,
/// intermediate values are dropped and only the newest value is written next, while `flag` (such as
/// whether a WidgetKit timeline reload is due) is OR-combined so no reload request is lost.
public final class LatestWinsAsyncWriter<Value: Sendable>: @unchecked Sendable {
    private let queue: DispatchQueue
    private let lock = NSLock()
    private var pendingValue: Value?
    private var pendingFlag: Bool = false
    private var isDraining: Bool = false
    private var drainWaiters: [CheckedContinuation<Void, Never>] = []
    private let write: @Sendable (Value, Bool) -> Void

    public init(
        label: String,
        qos: DispatchQoS = .utility,
        write: @escaping @Sendable (Value, Bool) -> Void
    ) {
        self.queue = DispatchQueue(label: label, qos: qos)
        self.write = write
    }

    /// Enqueues `value` for off-main execution without blocking the caller.
    public func enqueue(_ value: Value, flag: Bool = false) {
        lock.lock()
        pendingValue = value
        pendingFlag = pendingFlag || flag
        let shouldStart = !isDraining
        if shouldStart {
            isDraining = true
        }
        lock.unlock()

        if shouldStart {
            queue.async { [weak self] in
                self?.drain()
            }
        }
    }

    /// Suspends until all currently queued and in-flight writes have finished.
    public func drainAll() async {
        await withCheckedContinuation { continuation in
            lock.lock()
            if !isDraining && pendingValue == nil {
                lock.unlock()
                continuation.resume()
                return
            }
            drainWaiters.append(continuation)
            lock.unlock()
        }
    }

    private func drain() {
        while true {
            lock.lock()
            guard let nextValue = pendingValue else {
                isDraining = false
                let waiters = drainWaiters
                drainWaiters.removeAll()
                lock.unlock()
                for waiter in waiters {
                    waiter.resume()
                }
                return
            }
            let nextFlag = pendingFlag
            pendingValue = nil
            pendingFlag = false
            lock.unlock()

            write(nextValue, nextFlag)
        }
    }
}
