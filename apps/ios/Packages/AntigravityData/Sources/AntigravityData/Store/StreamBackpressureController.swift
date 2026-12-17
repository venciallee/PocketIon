import Foundation

/// Critical stream events that bypass coalescing delays and must ALWAYS be delivered reliably.
public enum StreamCriticalEventKind: String, Sendable, Equatable {
    case firstReadableContent = "FIRST_READABLE_CONTENT"
    case terminalDone = "TERMINAL_DONE"
    case terminalFailed = "TERMINAL_FAILED"
    case error = "ERROR"
    case sendAck = "SEND_ACK"
    case waitingApproval = "WAITING_APPROVAL"
    case delete = "DELETE"
    case disconnect = "DISCONNECT"
    case reconnect = "RECONNECT"
}

public enum StreamEventChannel: String, Sendable, Equatable {
    case activeUIDelta = "ACTIVE_UI_DELTA"
    case nonActiveSummary = "NON_ACTIVE_SUMMARY"
    case ordinaryDiskWrite = "ORDINARY_DISK_WRITE"
    case criticalEvent = "CRITICAL_EVENT"
}

public struct StreamRawEvent: Sendable, Equatable {
    public let cascadeId: String
    public let generation: Int64
    public let sequence: Int64
    public let channel: StreamEventChannel
    public let stepIndex: Int?
    public let textDelta: String?
    public let summaryRevision: Int64?
    public let payloadBytes: Int
    public let criticalKind: StreamCriticalEventKind?
    public let detailTag: String?

    public init(
        cascadeId: String,
        generation: Int64,
        sequence: Int64,
        channel: StreamEventChannel,
        stepIndex: Int? = nil,
        textDelta: String? = nil,
        summaryRevision: Int64? = nil,
        payloadBytes: Int = 0,
        criticalKind: StreamCriticalEventKind? = nil,
        detailTag: String? = nil
    ) {
        self.cascadeId = cascadeId
        self.generation = generation
        self.sequence = sequence
        self.channel = channel
        self.stepIndex = stepIndex
        self.textDelta = textDelta
        self.summaryRevision = summaryRevision
        self.payloadBytes = payloadBytes
        self.criticalKind = criticalKind
        self.detailTag = detailTag
    }
}

public struct CoalescedStepTextDelta: Sendable, Equatable {
    public let cascadeId: String
    public let generation: Int64
    public let stepIndex: Int
    public let combinedText: String
    public let firstSequence: Int64
    public let lastSequence: Int64
    public let mergedDeltaCount: Int
    public let totalPayloadBytes: Int
}

public struct CoalescedSummaryCommit: Sendable, Equatable {
    public let cascadeId: String
    public let generation: Int64
    public let latestSequence: Int64
    public let latestSummaryRevision: Int64?
    public let mergedUpdateCount: Int
}

public struct CoalescedDiskWriteCommit: Sendable, Equatable {
    public let cascadeId: String
    public let generation: Int64
    public let latestSequence: Int64
    public let mergedWriteCount: Int
    public let totalPayloadBytes: Int
}

public struct DeliveredCriticalEvent: Sendable, Equatable {
    public let cascadeId: String
    public let generation: Int64
    public let sequence: Int64
    public let kind: StreamCriticalEventKind
    public let stepIndex: Int?
    public let detailTag: String?
    public let emittedAtMs: Int64
}

public struct StreamCommitBatch: Sendable, Equatable {
    public let uiDeltas: [CoalescedStepTextDelta]
    public let criticalEvents: [DeliveredCriticalEvent]
    public let summaryCommits: [CoalescedSummaryCommit]
    public let diskWrites: [CoalescedDiskWriteCommit]
    public let emittedAtMs: Int64
    public let isImmediateCriticalFlush: Bool

    public init(
        uiDeltas: [CoalescedStepTextDelta] = [],
        criticalEvents: [DeliveredCriticalEvent] = [],
        summaryCommits: [CoalescedSummaryCommit] = [],
        diskWrites: [CoalescedDiskWriteCommit] = [],
        emittedAtMs: Int64 = 0,
        isImmediateCriticalFlush: Bool = false
    ) {
        self.uiDeltas = uiDeltas
        self.criticalEvents = criticalEvents
        self.summaryCommits = summaryCommits
        self.diskWrites = diskWrites
        self.emittedAtMs = emittedAtMs
        self.isImmediateCriticalFlush = isImmediateCriticalFlush
    }

    public var isEmpty: Bool {
        uiDeltas.isEmpty && criticalEvents.isEmpty && summaryCommits.isEmpty && diskWrites.isEmpty
    }
}

public struct StreamIngestResult: Sendable, Equatable {
    public let accepted: Bool
    public let droppedAsStale: Bool
    public let emittedBatch: StreamCommitBatch?
    public let currentUiBacklog: Int
    public let isBackpressureActive: Bool
}

public struct StreamBackpressureConfig: Sendable, Equatable {
    public var uiCommitWindowMs: Int64
    public var summaryCommitWindowMs: Int64
    public var diskWriteWindowMs: Int64
    public var maxPendingStepSlots: Int
    public var maxPendingSummarySlots: Int
    public var maxPendingDiskWriteSlots: Int
    public var backpressureHighWatermark: Int
    public var backpressureLowWatermark: Int

    public init(
        uiCommitWindowMs: Int64 = 32,
        summaryCommitWindowMs: Int64 = 200,
        diskWriteWindowMs: Int64 = 1_000,
        maxPendingStepSlots: Int = 32,
        maxPendingSummarySlots: Int = 64,
        maxPendingDiskWriteSlots: Int = 32,
        backpressureHighWatermark: Int = 16,
        backpressureLowWatermark: Int = 8
    ) {
        self.uiCommitWindowMs = uiCommitWindowMs
        self.summaryCommitWindowMs = summaryCommitWindowMs
        self.diskWriteWindowMs = diskWriteWindowMs
        self.maxPendingStepSlots = maxPendingStepSlots
        self.maxPendingSummarySlots = maxPendingSummarySlots
        self.maxPendingDiskWriteSlots = maxPendingDiskWriteSlots
        self.backpressureHighWatermark = backpressureHighWatermark
        self.backpressureLowWatermark = backpressureLowWatermark
    }

    public var effectiveUiCommitWindowMs: Int64 {
        min(max(uiCommitWindowMs, 16), 50)
    }

    public var effectiveSummaryCommitWindowMs: Int64 {
        min(max(summaryCommitWindowMs, 100), 300)
    }

    public var effectiveDiskWriteWindowMs: Int64 {
        min(max(diskWriteWindowMs, 500), 2_000)
    }
}

public struct StreamBackpressureDiagnostics: Sendable, Equatable {
    public let staleUpdatesDropped: Int64
    public let uiBacklogPeak: Int
    public let currentUiBacklog: Int
    public let pendingSummaryCount: Int
    public let pendingDiskWriteCount: Int
    public let rawDeltasIngested: Int64
    public let uiCommitsEmitted: Int64
    public let summaryCommitsEmitted: Int64
    public let diskWritesEmitted: Int64
    public let criticalEventsDelivered: Int64
    public let backpressureActivations: Int64
    public let isBackpressureActive: Bool
}

/// Pure Swift 6 actor implementing bounded end-side decode/I/O/UI backpressure with 1:1 parity to
/// KMP `StreamBackpressureController.kt` (zero UIKit dependencies).
public actor StreamBackpressureController {
    private struct StepSlotKey: Hashable {
        let cascadeId: String
        let generation: Int64
        let stepIndex: Int
    }

    private struct GenerationKey: Hashable {
        let cascadeId: String
        let generation: Int64
    }

    private final class PendingStepAccumulator {
        let key: StepSlotKey
        let firstSequence: Int64
        var lastSequence: Int64
        let firstEnqueuedAtMs: Int64
        var text: String = ""
        var mergedDeltaCount: Int = 0
        var totalPayloadBytes: Int = 0

        init(key: StepSlotKey, firstSequence: Int64, firstEnqueuedAtMs: Int64) {
            self.key = key
            self.firstSequence = firstSequence
            self.lastSequence = firstSequence
            self.firstEnqueuedAtMs = firstEnqueuedAtMs
        }

        func toCoalesced() -> CoalescedStepTextDelta {
            CoalescedStepTextDelta(
                cascadeId: key.cascadeId,
                generation: key.generation,
                stepIndex: key.stepIndex,
                combinedText: text,
                firstSequence: firstSequence,
                lastSequence: lastSequence,
                mergedDeltaCount: mergedDeltaCount,
                totalPayloadBytes: totalPayloadBytes
            )
        }
    }

    private final class PendingSummaryAccumulator {
        let cascadeId: String
        var generation: Int64
        var latestSequence: Int64
        var latestSummaryRevision: Int64?
        let firstEnqueuedAtMs: Int64
        var mergedUpdateCount: Int = 0

        init(cascadeId: String, generation: Int64, latestSequence: Int64, latestSummaryRevision: Int64?, firstEnqueuedAtMs: Int64) {
            self.cascadeId = cascadeId
            self.generation = generation
            self.latestSequence = latestSequence
            self.latestSummaryRevision = latestSummaryRevision
            self.firstEnqueuedAtMs = firstEnqueuedAtMs
        }

        func toCoalesced() -> CoalescedSummaryCommit {
            CoalescedSummaryCommit(
                cascadeId: cascadeId,
                generation: generation,
                latestSequence: latestSequence,
                latestSummaryRevision: latestSummaryRevision,
                mergedUpdateCount: mergedUpdateCount
            )
        }
    }

    private final class PendingDiskWriteAccumulator {
        let cascadeId: String
        var generation: Int64
        var latestSequence: Int64
        let firstEnqueuedAtMs: Int64
        var mergedWriteCount: Int = 0
        var totalPayloadBytes: Int = 0

        init(cascadeId: String, generation: Int64, latestSequence: Int64, firstEnqueuedAtMs: Int64) {
            self.cascadeId = cascadeId
            self.generation = generation
            self.latestSequence = latestSequence
            self.firstEnqueuedAtMs = firstEnqueuedAtMs
        }

        func toCoalesced() -> CoalescedDiskWriteCommit {
            CoalescedDiskWriteCommit(
                cascadeId: cascadeId,
                generation: generation,
                latestSequence: latestSequence,
                mergedWriteCount: mergedWriteCount,
                totalPayloadBytes: totalPayloadBytes
            )
        }
    }

    private let clockMs: @Sendable () -> Int64
    public nonisolated let config: StreamBackpressureConfig
    private let onBackpressureChanged: (@Sendable (Int, Bool) -> Void)?

    private var activeGenerationByCascadeId: [String: Int64] = [:]
    private var firstReadableDelivered: Set<GenerationKey> = []

    private var pendingStepDeltas: [StepSlotKey: PendingStepAccumulator] = [:]
    private var pendingStepOrder: [StepSlotKey] = []
    private var pendingSummaries: [String: PendingSummaryAccumulator] = [:]
    private var pendingSummaryOrder: [String] = []
    private var pendingDiskWrites: [String: PendingDiskWriteAccumulator] = [:]
    private var pendingDiskWriteOrder: [String] = []

    private var uiPendingBatchCount: Int = 0
    private var uiWindowStartedAtMs: Int64?
    private var summaryWindowStartedAtMs: Int64?
    private var diskWindowStartedAtMs: Int64?

    private var staleUpdatesDropped: Int64 = 0
    private var uiBacklogPeak: Int = 0
    private var rawDeltasIngested: Int64 = 0
    private var uiCommitsEmitted: Int64 = 0
    private var summaryCommitsEmitted: Int64 = 0
    private var diskWritesEmitted: Int64 = 0
    private var criticalEventsDelivered: Int64 = 0
    private var backpressureActivations: Int64 = 0
    private var isBackpressureActive: Bool = false

    public init(
        clockMs: @escaping @Sendable () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1_000.0) },
        config: StreamBackpressureConfig = StreamBackpressureConfig(),
        onBackpressureChanged: (@Sendable (Int, Bool) -> Void)? = nil
    ) {
        self.clockMs = clockMs
        self.config = config
        self.onBackpressureChanged = onBackpressureChanged
    }

    @discardableResult
    public func advanceGeneration(cascadeId: String, newGeneration: Int64) -> Int64 {
        let current = activeGenerationByCascadeId[cascadeId] ?? 0
        let effective = max(current, newGeneration)
        activeGenerationByCascadeId[cascadeId] = effective
        pruneStalePending(cascadeId: cascadeId, activeGeneration: effective)
        notifyBackpressureIfNeeded(updateBackpressureState())
        return effective
    }

    public func activeGeneration(cascadeId: String) -> Int64 {
        activeGenerationByCascadeId[cascadeId] ?? 0
    }

    public func ingest(_ event: StreamRawEvent, nowMs: Int64? = nil) -> StreamIngestResult {
        let now = nowMs ?? clockMs()
        let currentGen = activeGenerationByCascadeId[event.cascadeId] ?? 0
        if event.generation < currentGen {
            staleUpdatesDropped += 1
            return StreamIngestResult(
                accepted: false,
                droppedAsStale: true,
                emittedBatch: nil,
                currentUiBacklog: currentUiBacklog(),
                isBackpressureActive: isBackpressureActive
            )
        }
        if event.generation > currentGen {
            activeGenerationByCascadeId[event.cascadeId] = event.generation
            pruneStalePending(cascadeId: event.cascadeId, activeGeneration: event.generation)
        }

        var emitted: StreamCommitBatch?
        switch event.channel {
        case .activeUIDelta:
            rawDeltasIngested += 1
            let stepIdx = event.stepIndex ?? 0
            let key = StepSlotKey(cascadeId: event.cascadeId, generation: event.generation, stepIndex: stepIdx)
            let acc: PendingStepAccumulator
            if let existing = pendingStepDeltas[key] {
                acc = existing
            } else {
                acc = PendingStepAccumulator(key: key, firstSequence: event.sequence, firstEnqueuedAtMs: now)
                pendingStepDeltas[key] = acc
                pendingStepOrder.append(key)
            }
            if let delta = event.textDelta {
                acc.text.append(delta)
            }
            acc.lastSequence = max(acc.lastSequence, event.sequence)
            acc.mergedDeltaCount += 1
            acc.totalPayloadBytes += max(event.payloadBytes, event.textDelta?.utf8.count ?? 0)
            uiPendingBatchCount = min(uiPendingBatchCount + 1, config.maxPendingStepSlots)
            if uiWindowStartedAtMs == nil {
                uiWindowStartedAtMs = now
            }

            let firstKey = GenerationKey(cascadeId: event.cascadeId, generation: event.generation)
            let hasReadableText = !(event.textDelta?.isEmpty ?? true)
            let isFirstReadable = hasReadableText && firstReadableDelivered.insert(firstKey).inserted
            let windowExpired = uiWindowStartedAtMs.map { (now - $0) >= config.effectiveUiCommitWindowMs } ?? false
            let capacityReached = pendingStepDeltas.count >= config.maxPendingStepSlots

            notifyBackpressureIfNeeded(updateBackpressureState())

            if isFirstReadable {
                let flushedDeltas = drainPendingStepDeltas(cascadeIdFilter: event.cascadeId, generationFilter: event.generation)
                let critical = DeliveredCriticalEvent(
                    cascadeId: event.cascadeId,
                    generation: event.generation,
                    sequence: event.sequence,
                    kind: .firstReadableContent,
                    stepIndex: stepIdx,
                    detailTag: event.detailTag,
                    emittedAtMs: now
                )
                criticalEventsDelivered += 1
                emitted = StreamCommitBatch(
                    uiDeltas: flushedDeltas,
                    criticalEvents: [critical],
                    emittedAtMs: now,
                    isImmediateCriticalFlush: true
                )
                notifyBackpressureIfNeeded(updateBackpressureState())
            } else if capacityReached || windowExpired {
                let flushedDeltas = drainPendingStepDeltas()
                emitted = StreamCommitBatch(
                    uiDeltas: flushedDeltas,
                    emittedAtMs: now,
                    isImmediateCriticalFlush: false
                )
                notifyBackpressureIfNeeded(updateBackpressureState())
            }

        case .criticalEvent:
            let kind = event.criticalKind ?? .error
            if kind == .delete {
                let keysToRemove = pendingStepOrder.filter { $0.cascadeId == event.cascadeId }
                for k in keysToRemove {
                    pendingStepDeltas.removeValue(forKey: k)
                }
                pendingStepOrder.removeAll { $0.cascadeId == event.cascadeId }
                pendingSummaries.removeValue(forKey: event.cascadeId)
                pendingSummaryOrder.removeAll { $0 == event.cascadeId }
                pendingDiskWrites.removeValue(forKey: event.cascadeId)
                pendingDiskWriteOrder.removeAll { $0 == event.cascadeId }
                uiPendingBatchCount = pendingStepDeltas.count
                uiWindowStartedAtMs = pendingStepDeltas.values.map(\.firstEnqueuedAtMs).min()
                summaryWindowStartedAtMs = pendingSummaries.values.map(\.firstEnqueuedAtMs).min()
                diskWindowStartedAtMs = pendingDiskWrites.values.map(\.firstEnqueuedAtMs).min()
            }
            let flushedDeltas = kind == .delete
                ? []
                : drainPendingStepDeltas(cascadeIdFilter: event.cascadeId, generationFilter: event.generation)
            var allDeltas = flushedDeltas
            if let inlineText = event.textDelta, !inlineText.isEmpty, let stepIdx = event.stepIndex {
                allDeltas.append(
                    CoalescedStepTextDelta(
                        cascadeId: event.cascadeId,
                        generation: event.generation,
                        stepIndex: stepIdx,
                        combinedText: inlineText,
                        firstSequence: event.sequence,
                        lastSequence: event.sequence,
                        mergedDeltaCount: 1,
                        totalPayloadBytes: max(event.payloadBytes, inlineText.utf8.count)
                    )
                )
                uiCommitsEmitted += 1
            }
            criticalEventsDelivered += 1
            emitted = StreamCommitBatch(
                uiDeltas: allDeltas,
                criticalEvents: [
                    DeliveredCriticalEvent(
                        cascadeId: event.cascadeId,
                        generation: event.generation,
                        sequence: event.sequence,
                        kind: kind,
                        stepIndex: event.stepIndex,
                        detailTag: event.detailTag,
                        emittedAtMs: now
                    )
                ],
                emittedAtMs: now,
                isImmediateCriticalFlush: true
            )
            notifyBackpressureIfNeeded(updateBackpressureState())

        case .nonActiveSummary:
            let acc: PendingSummaryAccumulator
            if let existing = pendingSummaries[event.cascadeId] {
                acc = existing
            } else {
                acc = PendingSummaryAccumulator(
                    cascadeId: event.cascadeId,
                    generation: event.generation,
                    latestSequence: event.sequence,
                    latestSummaryRevision: event.summaryRevision,
                    firstEnqueuedAtMs: now
                )
                pendingSummaries[event.cascadeId] = acc
                pendingSummaryOrder.append(event.cascadeId)
            }
            acc.generation = max(acc.generation, event.generation)
            acc.latestSequence = max(acc.latestSequence, event.sequence)
            if let rev = event.summaryRevision {
                acc.latestSummaryRevision = rev
            }
            acc.mergedUpdateCount += 1
            if summaryWindowStartedAtMs == nil {
                summaryWindowStartedAtMs = now
            }
            let due = (summaryWindowStartedAtMs.map { (now - $0) >= config.effectiveSummaryCommitWindowMs } ?? false) ||
                pendingSummaries.count >= config.maxPendingSummarySlots
            if due {
                emitted = StreamCommitBatch(summaryCommits: drainPendingSummaries(), emittedAtMs: now)
            }

        case .ordinaryDiskWrite:
            let acc: PendingDiskWriteAccumulator
            if let existing = pendingDiskWrites[event.cascadeId] {
                acc = existing
            } else {
                acc = PendingDiskWriteAccumulator(
                    cascadeId: event.cascadeId,
                    generation: event.generation,
                    latestSequence: event.sequence,
                    firstEnqueuedAtMs: now
                )
                pendingDiskWrites[event.cascadeId] = acc
                pendingDiskWriteOrder.append(event.cascadeId)
            }
            acc.generation = max(acc.generation, event.generation)
            acc.latestSequence = max(acc.latestSequence, event.sequence)
            acc.mergedWriteCount += 1
            acc.totalPayloadBytes += max(0, event.payloadBytes)
            if diskWindowStartedAtMs == nil {
                diskWindowStartedAtMs = now
            }
            let due = (diskWindowStartedAtMs.map { (now - $0) >= config.effectiveDiskWriteWindowMs } ?? false) ||
                pendingDiskWrites.count >= config.maxPendingDiskWriteSlots
            if due {
                emitted = StreamCommitBatch(diskWrites: drainPendingDiskWrites(), emittedAtMs: now)
            }
        }

        let nonEmptyBatch = emitted.flatMap { $0.isEmpty ? nil : $0 }
        return StreamIngestResult(
            accepted: true,
            droppedAsStale: false,
            emittedBatch: nonEmptyBatch,
            currentUiBacklog: currentUiBacklog(),
            isBackpressureActive: isBackpressureActive
        )
    }

    public func drainDue(nowMs: Int64? = nil) -> StreamCommitBatch {
        let now = nowMs ?? clockMs()
        let uiDeltas: [CoalescedStepTextDelta]
        if let start = uiWindowStartedAtMs, !pendingStepDeltas.isEmpty, (now - start) >= config.effectiveUiCommitWindowMs {
            uiDeltas = drainPendingStepDeltas()
        } else {
            uiDeltas = []
        }

        let summaries: [CoalescedSummaryCommit]
        if let start = summaryWindowStartedAtMs, !pendingSummaries.isEmpty, (now - start) >= config.effectiveSummaryCommitWindowMs {
            summaries = drainPendingSummaries()
        } else {
            summaries = []
        }

        let diskWrites: [CoalescedDiskWriteCommit]
        if let start = diskWindowStartedAtMs, !pendingDiskWrites.isEmpty, (now - start) >= config.effectiveDiskWriteWindowMs {
            diskWrites = drainPendingDiskWrites()
        } else {
            diskWrites = []
        }

        if !uiDeltas.isEmpty {
            notifyBackpressureIfNeeded(updateBackpressureState())
        }

        return StreamCommitBatch(
            uiDeltas: uiDeltas,
            summaryCommits: summaries,
            diskWrites: diskWrites,
            emittedAtMs: now
        )
    }

    public func flushAll(nowMs: Int64? = nil) -> StreamCommitBatch {
        let now = nowMs ?? clockMs()
        let uiDeltas = drainPendingStepDeltas()
        let summaries = drainPendingSummaries()
        let diskWrites = drainPendingDiskWrites()
        notifyBackpressureIfNeeded(updateBackpressureState())
        return StreamCommitBatch(
            uiDeltas: uiDeltas,
            summaryCommits: summaries,
            diskWrites: diskWrites,
            emittedAtMs: now
        )
    }

    public func diagnosticsSnapshot() -> StreamBackpressureDiagnostics {
        StreamBackpressureDiagnostics(
            staleUpdatesDropped: staleUpdatesDropped,
            uiBacklogPeak: uiBacklogPeak,
            currentUiBacklog: currentUiBacklog(),
            pendingSummaryCount: pendingSummaries.count,
            pendingDiskWriteCount: pendingDiskWrites.count,
            rawDeltasIngested: rawDeltasIngested,
            uiCommitsEmitted: uiCommitsEmitted,
            summaryCommitsEmitted: summaryCommitsEmitted,
            diskWritesEmitted: diskWritesEmitted,
            criticalEventsDelivered: criticalEventsDelivered,
            backpressureActivations: backpressureActivations,
            isBackpressureActive: isBackpressureActive
        )
    }

    private func currentUiBacklog() -> Int {
        max(pendingStepDeltas.count, uiPendingBatchCount)
    }

    private func updateBackpressureState() -> (Int, Bool)? {
        let backlog = currentUiBacklog()
        if backlog > uiBacklogPeak {
            uiBacklogPeak = backlog
        }
        if !isBackpressureActive && backlog >= config.backpressureHighWatermark {
            isBackpressureActive = true
            backpressureActivations += 1
            return (backlog, true)
        }
        if isBackpressureActive && backlog <= config.backpressureLowWatermark {
            isBackpressureActive = false
            return (backlog, false)
        }
        return nil
    }

    private func notifyBackpressureIfNeeded(_ update: (Int, Bool)?) {
        if let (backlog, pressured) = update {
            onBackpressureChanged?(backlog, pressured)
        }
    }

    private func pruneStalePending(cascadeId: String, activeGeneration: Int64) {
        var removedCount = 0
        var keptKeys: [StepSlotKey] = []
        for key in pendingStepOrder {
            if key.cascadeId == cascadeId && key.generation < activeGeneration {
                pendingStepDeltas.removeValue(forKey: key)
                removedCount += 1
            } else {
                keptKeys.append(key)
            }
        }
        pendingStepOrder = keptKeys
        if removedCount > 0 {
            staleUpdatesDropped += Int64(removedCount)
        }
        if pendingStepDeltas.isEmpty {
            uiPendingBatchCount = 0
            uiWindowStartedAtMs = nil
        } else {
            uiPendingBatchCount = pendingStepDeltas.count
        }

        if let sum = pendingSummaries[cascadeId], sum.generation < activeGeneration {
            pendingSummaries.removeValue(forKey: cascadeId)
            pendingSummaryOrder.removeAll { $0 == cascadeId }
            staleUpdatesDropped += 1
            if pendingSummaries.isEmpty { summaryWindowStartedAtMs = nil }
        }
        if let disk = pendingDiskWrites[cascadeId], disk.generation < activeGeneration {
            pendingDiskWrites.removeValue(forKey: cascadeId)
            pendingDiskWriteOrder.removeAll { $0 == cascadeId }
            staleUpdatesDropped += 1
            if pendingDiskWrites.isEmpty { diskWindowStartedAtMs = nil }
        }
    }

    private func drainPendingStepDeltas(
        cascadeIdFilter: String? = nil,
        generationFilter: Int64? = nil
    ) -> [CoalescedStepTextDelta] {
        guard !pendingStepDeltas.isEmpty else { return [] }
        var emitted: [CoalescedStepTextDelta] = []
        var keptOrder: [StepSlotKey] = []
        for key in pendingStepOrder {
            let matchesCascade = cascadeIdFilter == nil || key.cascadeId == cascadeIdFilter
            let matchesGen = generationFilter == nil || key.generation == generationFilter
            if matchesCascade && matchesGen, let acc = pendingStepDeltas.removeValue(forKey: key) {
                emitted.append(acc.toCoalesced())
            } else if pendingStepDeltas[key] != nil {
                keptOrder.append(key)
            }
        }
        pendingStepOrder = keptOrder
        if !emitted.isEmpty {
            uiCommitsEmitted += 1
        }
        if pendingStepDeltas.isEmpty {
            uiPendingBatchCount = 0
            uiWindowStartedAtMs = nil
        } else {
            uiPendingBatchCount = pendingStepDeltas.count
            uiWindowStartedAtMs = pendingStepDeltas.values.map(\.firstEnqueuedAtMs).min()
        }
        return emitted
    }

    private func drainPendingSummaries() -> [CoalescedSummaryCommit] {
        guard !pendingSummaries.isEmpty else { return [] }
        let emitted = pendingSummaryOrder.compactMap { pendingSummaries[$0]?.toCoalesced() }
        pendingSummaries.removeAll()
        pendingSummaryOrder.removeAll()
        summaryWindowStartedAtMs = nil
        summaryCommitsEmitted += 1
        return emitted
    }

    private func drainPendingDiskWrites() -> [CoalescedDiskWriteCommit] {
        guard !pendingDiskWrites.isEmpty else { return [] }
        let emitted = pendingDiskWriteOrder.compactMap { pendingDiskWrites[$0]?.toCoalesced() }
        pendingDiskWrites.removeAll()
        pendingDiskWriteOrder.removeAll()
        diskWindowStartedAtMs = nil
        diskWritesEmitted += 1
        return emitted
    }
}
