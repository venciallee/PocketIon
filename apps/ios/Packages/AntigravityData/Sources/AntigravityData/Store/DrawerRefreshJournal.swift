import Foundation
import Synchronization

/// Scoped to one refresh, including the producer of a joined request. No RPC bodies or error text.
public enum DrawerRefreshContext {
    @TaskLocal public static var stage: (@Sendable (String) -> Void)?
    /// The user asked for this refresh, so it must reach a computer the app is holding back from.
    @TaskLocal public static var isUserInitiated = false
}

/// Keep the previous process separate so a retry burst after relaunch cannot evict the failure.
/// All file access and formatting for persistence run on the writer, never on the UI thread.
final class DrawerRefreshJournal: Sendable {
    static let shared = DrawerRefreshJournal()
    private let writer = DispatchQueue(label: "drawer.refresh.evidence", qos: .utility)
    private let file: URL?
    private let boot = String(UUID().uuidString.prefix(8))
    private struct State {
        var previous = ""
        var current: [String] = []
        var writeFailed = false
        var loaded = false
    }
    private let state = Mutex(State())
    private let limit = 128

    init(file: URL? = nil) {
        self.file = file
        writer.async { self.restore() }
    }

    private var location: URL {
        file ?? URL.cachesDirectory.appendingPathComponent("drawer-refresh-v1.log")
    }

    private func restore() {
        let lines = (try? String(contentsOf: location, encoding: .utf8)) ?? ""
        state.withLock {
            $0.previous = lines.split(separator: "\n").suffix(limit).joined(separator: "\n")
            $0.loaded = true
        }
    }

    func record(_ event: String) {
        let ms = Int64(Date().timeIntervalSince1970 * 1000)
        let line = "\(ms) \(boot) \(event)"
        state.withLock {
            $0.current.append(line)
            if $0.current.count > limit { $0.current.removeFirst() }
        }
        // Collapse queued writes while retaining all stages in memory.
        writer.async {
            guard let data = self.state.withLock({ state -> String? in
                guard state.current.last == line else { return nil }
                return state.current.joined(separator: "\n")
            }) else { return }
            do {
                try data.write(to: self.location, atomically: true, encoding: .utf8)
                self.state.withLock { $0.writeFailed = false }
            } catch {
                self.state.withLock { $0.writeFailed = true }
            }
        }
    }

    func recentHistory() -> String? {
        state.withLock { state in
            let events = state.current.filter { $0.contains(" history ") }.suffix(20)
            guard !events.isEmpty else { return nil }
            return "History loads (epochMs, run, attempt):\n" + events.joined(separator: "\n")
        }
    }

    func report() -> String {
        state.withLock {
            let status = !$0.loaded ? "loading" : ($0.writeFailed ? "write-failed" : "loaded")
            return """
            Drawer Refresh (epochMs, run, task, stage) cache=\(status)
            Previous run:
            \($0.previous.isEmpty ? "-" : $0.previous)
            Current run \(boot):
            \($0.current.joined(separator: "\n"))
            """
        }
    }

    // Tests use this to simulate a subsequent process after the async write has completed.
    func drain() async {
        await withCheckedContinuation { continuation in
            writer.async { continuation.resume() }
        }
    }

    // Same UTF-16 FNV-1a tags as SmartHeartbeatCoordinator.anonymizeHostTag.
    static func tag(_ id: String) -> String {
        let clean = id.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return "h#00000000" }
        let hash = clean.utf16.reduce(UInt32(0x811c9dc5)) { ($0 ^ UInt32($1)) &* 0x01000193 }
        return String(format: "h#%08x", hash)
    }

    static func scopeTag(_ scope: AgentsHostFilterScope) -> String {
        if case .localHost(let id, _) = scope { return tag(id) }
        return scope == .allHosts ? "all" : "cloud"
    }

    static func failure(_ error: Error) -> String {
        if error is CancellationError { return "cancelled" }
        if let url = error as? URLError { return "url-\(url.errorCode)" }
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) { return "unregistered" }
        if case AntigravityRPCError.httpError(let code, _) = error { return "rpc-\(code)" }
        if case AntigravityRPCError.unauthorized = error { return "auth" }
        return "other"
    }
}

extension AntigravitySessionStore {
    internal func refreshEvidence(_ scope: AgentsHostFilterScope) -> String {
        let host: String
        if case .localHost(let id, _) = scope {
            host = id
        } else {
            host = activeHost.instanceId
        }
        let circuit = kmpEngine?.hostCircuitStateLabel(hostId: host) ?? "unknown"
        let safe = ["circuit-open", "half-open", "healthy", "shedding"].contains(circuit) ? circuit : "unknown"
        return "scope=\(DrawerRefreshJournal.scopeTag(scope)) active=\(DrawerRefreshJournal.tag(activeHost.instanceId)) switch=\(hostSwitchGeneration) stream=\(summaryStreamGeneration) circuit=\(safe) live=\(isLiveBackendConnected) cloud=\(isCloudOnline)"
    }

    public func recordDrawerSnapshot(pinned: Int, projects: Int, recent: Int, flat: Int) {
        refreshJournal.record("snapshot revision=\(sidebarSnapshotRevision) scope=\(DrawerRefreshJournal.scopeTag(selectedHostScope)) pinned=\(pinned) projects=\(projects) recent=\(recent) flat=\(flat)")
    }

    public func refreshFromDrawerPull() async {
        let scope = selectedHostScope
        let gesture = String(UUID().uuidString.prefix(8))
        let start = ProcessInfo.processInfo.systemUptime
        refreshJournal.record("\(gesture) pull \(refreshEvidence(scope))")
        let outcome: String
        if isLiveBackendConnected || isCloudOnline {
            let task = ensureInFlightHostRefreshTask(scope, forceFullSync: true, isUserInitiated: true, gesture: gesture)
            let reachable = await task.value
            outcome = "reachable=\(reachable)"
        } else {
            refreshJournal.record("\(gesture) reconnect-start")
            await reconnectNow(userInitiated: true)
            outcome = "reconnect-return"
        }
        let ms = Int((ProcessInfo.processInfo.systemUptime - start) * 1000)
        refreshJournal.record("\(gesture) pull-end \(outcome) ms=\(ms) cancelled=\(Task.isCancelled) \(refreshEvidence(selectedHostScope))")
    }

    /// Handles pull-to-refresh on the Home screen inside a store-owned task so SwiftUI
    /// `.refreshable` gesture cancellation never aborts an in-flight sync or reconnect.
    /// Uses the selected host scope's live sync state so pulling while offline triggers reconnect,
    /// and pulling while online triggers a coalesced full sync.
    public func refreshFromHomePull() async {
        guard !isVerificationMode || hasPairedBackend || isLiveBackendConnected else { return }
        guard hasPairedBackend else { return }
        let scope = selectedHostScope
        let gesture = String(UUID().uuidString.prefix(8))
        let start = ProcessInfo.processInfo.systemUptime
        refreshJournal.record("\(gesture) home-pull \(refreshEvidence(scope))")
        let isScopeOnline = displaySyncState(for: scope) != .unavailable
        let outcome: String
        if isScopeOnline {
            let task = ensureInFlightHostRefreshTask(scope, forceFullSync: true, isUserInitiated: true, gesture: gesture)
            let reachable = await task.value
            outcome = "reachable=\(reachable)"
        } else {
            refreshJournal.record("\(gesture) home-reconnect-start")
            let reconnectTask = Task { @MainActor [weak self] in
                guard let self else { return }
                await self.reconnectNow(userInitiated: true)
            }
            await reconnectTask.value
            outcome = "reconnect-return"
        }
        let ms = Int((ProcessInfo.processInfo.systemUptime - start) * 1000)
        refreshJournal.record("\(gesture) home-pull-end \(outcome) ms=\(ms) cancelled=\(Task.isCancelled) \(refreshEvidence(selectedHostScope))")
    }
}
