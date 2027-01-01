import Foundation

/// Priority-ordered groups for the unified Live Queue (`needsYou -> running -> failed -> unread`).
public enum LiveQueueGroup: String, Codable, Sendable, Equatable, Hashable, CaseIterable {
    case needsYou = "NEEDS_YOU"
    case running = "RUNNING"
    case failed = "FAILED"
    case unread = "UNREAD"

    public var priorityRank: Int {
        switch self {
        case .needsYou: return 0
        case .running: return 1
        case .failed: return 2
        case .unread: return 3
        }
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        let raw = (try? container.decode(String.self)) ?? ""
        self = LiveQueueGroup(rawValue: raw) ?? .unread
    }
}

/// Snapshot of a single conversation inside the persisted `LiveQueueState`.
///
/// Decodes missing fields with defaults so payloads written by older versions
/// remain backward-compatible.
public struct LiveQueueItem: Codable, Sendable, Equatable, Hashable, Identifiable {
    public var id: String { cascadeId }
    public var cascadeId: String
    public var title: String
    public var group: LiveQueueGroup
    public var status: CortexStepStatus
    public var updatedAt: Date
    public var hostName: String
    public var workspaceName: String
    public var branchName: String
    public var currentStepIndex: Int
    public var totalSteps: Int
    public var pendingApprovalStepIndex: Int?
    public var pendingApprovalCommand: String?
    public var activeToolAction: String
    public var isHostOnline: Bool
    public var isUnread: Bool
    public var isCloud: Bool

    public init(
        cascadeId: String,
        title: String = "",
        group: LiveQueueGroup = .unread,
        status: CortexStepStatus = .unspecified,
        updatedAt: Date = Date(timeIntervalSince1970: 0),
        hostName: String = "",
        workspaceName: String = "",
        branchName: String = "",
        currentStepIndex: Int = 0,
        totalSteps: Int = 0,
        pendingApprovalStepIndex: Int? = nil,
        pendingApprovalCommand: String? = nil,
        activeToolAction: String = "",
        isHostOnline: Bool = true,
        isUnread: Bool = false,
        isCloud: Bool = false
    ) {
        self.cascadeId = cascadeId
        self.title = title
        self.group = group
        self.status = status
        self.updatedAt = updatedAt
        self.hostName = hostName
        self.workspaceName = workspaceName
        self.branchName = branchName
        self.currentStepIndex = currentStepIndex
        self.totalSteps = totalSteps
        self.pendingApprovalStepIndex = pendingApprovalStepIndex
        self.pendingApprovalCommand = pendingApprovalCommand
        self.activeToolAction = activeToolAction
        self.isHostOnline = isHostOnline
        self.isUnread = isUnread
        self.isCloud = isCloud
    }

    private enum CodingKeys: String, CodingKey {
        case cascadeId
        case title
        case group
        case status
        case updatedAt
        case hostName
        case workspaceName
        case branchName
        case currentStepIndex
        case totalSteps
        case pendingApprovalStepIndex
        case pendingApprovalCommand
        case activeToolAction
        case isHostOnline
        case isUnread
        case isCloud
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.cascadeId = try c.decode(String.self, forKey: .cascadeId)
        self.title = (try? c.decodeIfPresent(String.self, forKey: .title)) ?? ""
        self.group = (try? c.decodeIfPresent(LiveQueueGroup.self, forKey: .group)) ?? .unread
        self.status = (try? c.decodeIfPresent(CortexStepStatus.self, forKey: .status)) ?? .unspecified
        self.updatedAt = (try? c.decodeIfPresent(Date.self, forKey: .updatedAt)) ?? Date(timeIntervalSince1970: 0)
        self.hostName = (try? c.decodeIfPresent(String.self, forKey: .hostName)) ?? ""
        self.workspaceName = (try? c.decodeIfPresent(String.self, forKey: .workspaceName)) ?? ""
        self.branchName = (try? c.decodeIfPresent(String.self, forKey: .branchName)) ?? ""
        self.currentStepIndex = (try? c.decodeIfPresent(Int.self, forKey: .currentStepIndex)) ?? 0
        self.totalSteps = (try? c.decodeIfPresent(Int.self, forKey: .totalSteps)) ?? 0
        self.pendingApprovalStepIndex = try? c.decodeIfPresent(Int.self, forKey: .pendingApprovalStepIndex)
        self.pendingApprovalCommand = try? c.decodeIfPresent(String.self, forKey: .pendingApprovalCommand)
        self.activeToolAction = (try? c.decodeIfPresent(String.self, forKey: .activeToolAction)) ?? ""
        self.isHostOnline = (try? c.decodeIfPresent(Bool.self, forKey: .isHostOnline)) ?? true
        self.isUnread = (try? c.decodeIfPresent(Bool.self, forKey: .isUnread)) ?? false
        self.isCloud = (try? c.decodeIfPresent(Bool.self, forKey: .isCloud)) ?? false
    }
}

/// What a conversation waits with: a request, a failure or a reply.
public struct LiveQueueWait: Codable, Sendable, Equatable, Hashable {
    public var group: LiveQueueGroup
    public var updatedAt: Date
    /// The step of the request. `nil` until its number has come.
    public var requestStepIndex: Int?

    public init(group: LiveQueueGroup, updatedAt: Date, requestStepIndex: Int? = nil) {
        self.group = group
        self.updatedAt = updatedAt
        self.requestStepIndex = requestStepIndex
    }
}

/// Persisted Live Queue state shared between the main app and Live Activity extension
/// so cold-start taps can advance to the next card directly from disk without waiting on the network.
public struct LiveQueueState: Codable, Sendable, Equatable, Hashable {
    public var items: [LiveQueueItem]
    public var focusCascadeId: String?
    public var lastTapAt: Date?
    public var shownAt: Date?
    public var updatedAt: Date
    /// Goes up by one with every update that brings something new (`LiveQueue.bringsNews`), and never down. The mark in
    /// the Dynamic Island goes round once when it changes.
    public var noticeCount: Int
    /// What is known to wait, by conversation. More than `items`: also what has no place among them, and the requests of a
    /// computer that is away. So nothing is new again when it only comes up or comes back.
    public var waits: [String: LiveQueueWait]

    /// Without `waits` only what `items` shows is known.
    public init(
        items: [LiveQueueItem] = [],
        focusCascadeId: String? = nil,
        lastTapAt: Date? = nil,
        shownAt: Date? = nil,
        updatedAt: Date = Date(timeIntervalSince1970: 0),
        noticeCount: Int = 0,
        waits: [String: LiveQueueWait]? = nil
    ) {
        self.items = items
        self.focusCascadeId = focusCascadeId
        self.lastTapAt = lastTapAt
        self.shownAt = shownAt
        self.updatedAt = updatedAt
        self.noticeCount = noticeCount
        self.waits = waits ?? LiveQueue.waits(after: [:], in: items)
    }

    private enum CodingKeys: String, CodingKey {
        case items
        case focusCascadeId
        case lastTapAt
        case shownAt
        case updatedAt
        case noticeCount
        case waits
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.items = (try? c.decodeIfPresent([LiveQueueItem].self, forKey: .items)) ?? []
        self.focusCascadeId = try? c.decodeIfPresent(String.self, forKey: .focusCascadeId)
        self.lastTapAt = try? c.decodeIfPresent(Date.self, forKey: .lastTapAt)
        self.shownAt = try? c.decodeIfPresent(Date.self, forKey: .shownAt)
        self.updatedAt = (try? c.decodeIfPresent(Date.self, forKey: .updatedAt)) ?? Date(timeIntervalSince1970: 0)
        self.noticeCount = (try? c.decodeIfPresent(Int.self, forKey: .noticeCount)) ?? 0
        self.waits = (try? c.decodeIfPresent([String: LiveQueueWait].self, forKey: .waits))
            ?? LiveQueue.waits(after: [:], in: items)
    }

    /// The highest-priority item at the head of the queue, or nil if empty.
    public var front: LiveQueueItem? {
        items.first
    }

    /// The item currently displayed on the card, falling back to `front` if absent.
    public var focus: LiveQueueItem? {
        if let focusCascadeId, let match = items.first(where: { $0.cascadeId == focusCascadeId }) {
            return match
        }
        return front
    }

    /// Zero-based index of `focus` inside `items`, or nil if the queue is empty.
    public var focusIndex: Int? {
        guard let current = focus else { return nil }
        return items.firstIndex(where: { $0.cascadeId == current.cascadeId })
    }

    public var isEmpty: Bool { items.isEmpty }
    public var count: Int { items.count }
}

/// Pure state machine building and advancing the unified Live Queue (`needsYou -> running -> failed -> unread`).
public enum LiveQueue {
    /// Maximum number of conversations retained in the live queue.
    public static let maxItems: Int = 9

    /// Maximum age (24 hours) for finished `failed` and `unread` conversations to enter the queue.
    public static let maxFinishedAge: TimeInterval = 86_400

    /// Elapsed time (10 seconds) after the last `next()` tap before a queue update resets focus to `front`.
    public static let tapTimeout: TimeInterval = 10

    /// Classifies a `CascadeSummary` into its `LiveQueueGroup`, or returns `nil` if it does not qualify.
    public static func classifyGroup(
        summary: CascadeSummary,
        isHostOnline: Bool,
        now: Date
    ) -> LiveQueueGroup? {
        if summary.isArchived { return nil }

        let isWaiting = summary.status == .waiting || summary.status == .blocked
        if isWaiting {
            return isHostOnline ? .needsYou : nil
        }

        if summary.isEffectivelyRunning {
            return isHostOnline ? .running : nil
        }

        guard summary.isUnread else { return nil }

        guard isWithinFinishedWindow(updatedAt: summary.updatedAt, now: now) else {
            return nil
        }

        return summary.status == .error ? .failed : .unread
    }

    /// Builds the canonically ordered, capped list of `LiveQueueItem`s from conversation summaries.
    /// Groups are ordered `needsYou -> running -> failed -> unread`, newest first within each group,
    /// capped at `maxItems` (default 9).
    public static func buildItems(
        summaries: [CascadeSummary],
        isHostOnline: (CascadeSummary) -> Bool,
        now: Date,
        maxItems: Int = LiveQueue.maxItems
    ) -> [LiveQueueItem] {
        guard !summaries.isEmpty, maxItems > 0 else { return [] }
        var seenIds = Set<String>()
        var candidates: [LiveQueueItem] = []
        candidates.reserveCapacity(summaries.count)

        for summary in summaries {
            guard !summary.cascadeId.isEmpty, seenIds.insert(summary.cascadeId).inserted else { continue }
            let online = isHostOnline(summary)
            guard let group = classifyGroup(summary: summary, isHostOnline: online, now: now) else { continue }
            // The card shows the newest request, so its buttons must be checked against that one.
            let shownWaitingStep = summary.pendingWaitingSteps.last(where: \.isWaitingForUser)
                ?? summary.pendingWaitingSteps.last
            candidates.append(
                LiveQueueItem(
                    cascadeId: summary.cascadeId,
                    title: summary.title,
                    group: group,
                    status: summary.status,
                    updatedAt: summary.updatedAt,
                    hostName: summary.originHostName ?? "",
                    workspaceName: summary.projectSlug,
                    branchName: summary.branchName,
                    currentStepIndex: summary.currentStepIndex,
                    totalSteps: summary.totalSteps,
                    pendingApprovalStepIndex: shownWaitingStep?.stepIndex,
                    pendingApprovalCommand: summary.pendingInteractionTitle
                        ?? shownWaitingStep.flatMap { WaitingInteractionPreviewFormatter.formatPreview(step: $0) },
                    activeToolAction: summary.statusSubtitle,
                    isHostOnline: online,
                    isUnread: summary.isUnread,
                    isCloud: summary.isCloud
                )
            )
        }
        return sortAndCap(candidates, maxItems: maxItems)
    }

    /// Reconciles a new set of conversation summaries against `previous` while preserving
    /// focus stability, new-ask preemption, removal takeover, and the 10-second tap timeout.
    public static func update(
        previous: LiveQueueState,
        summaries: [CascadeSummary],
        isHostOnline: (CascadeSummary) -> Bool,
        now: Date,
        maxItems: Int = LiveQueue.maxItems
    ) -> LiveQueueState {
        // All of them, not only those with a place: what has none is known too.
        let candidates = buildItems(
            summaries: summaries,
            isHostOnline: isHostOnline,
            now: now,
            maxItems: .max
        )
        // A request also waits while its computer is away. What was read or answered is forgotten.
        let listed = Set(summaries.map(\.cascadeId))
        let waiting = Set(summaries.lazy.filter {
            ![nil, .running].contains(classifyGroup(summary: $0, isHostOnline: true, now: now))
        }.map(\.cascadeId))
        var known = previous
        known.waits = previous.waits.filter { cascadeId, wait in
            waiting.contains(cascadeId)
                || (!listed.contains(cascadeId) && isWithinFinishedWindow(updatedAt: wait.updatedAt, now: now))
        }
        return updateFromItems(
            previous: known,
            candidateItems: candidates,
            now: now,
            maxItems: maxItems
        )
    }

    /// Reconciles already-built `candidateItems` against `previous` using the Live Queue focus state machine.
    public static func updateFromItems(
        previous: LiveQueueState,
        candidateItems: [LiveQueueItem],
        now: Date,
        maxItems: Int = LiveQueue.maxItems
    ) -> LiveQueueState {
        let nextItems = sortAndCap(candidateItems, maxItems: maxItems)
        let noticeCount = previous.noticeCount + (bringsNews(known: previous.waits, next: candidateItems) ? 1 : 0)
        let nextWaits = waits(after: previous.waits, in: candidateItems)
        guard let frontItem = nextItems.first else {
            return LiveQueueState(
                items: [],
                focusCascadeId: nil,
                lastTapAt: nil,
                shownAt: nil,
                updatedAt: now,
                noticeCount: noticeCount,
                waits: nextWaits
            )
        }

        let nextIds = Set(nextItems.map(\.cascadeId))
        let previousNeedsYouIds = Set(
            previous.items
                .filter { $0.group == .needsYou }
                .map(\.cascadeId)
        )

        // 1. A newly arrived `needsYou` item (not already waiting in previous state) takes focus, once.
        let newlyArrivedAsk = nextItems.first {
            $0.group == .needsYou && !previousNeedsYouIds.contains($0.cascadeId)
        }

        let previousFocusId = previous.focusCascadeId
        let tapTimedOut: Bool
        if let lastTapAt = previous.lastTapAt {
            tapTimedOut = now.timeIntervalSince(lastTapAt) >= tapTimeout
        } else {
            tapTimedOut = false
        }

        let nextFocusId: String
        let nextLastTapAt: Date?

        if let newlyArrivedAsk {
            nextFocusId = newlyArrivedAsk.cascadeId
            nextLastTapAt = nil
        } else if tapTimedOut {
            nextFocusId = frontItem.cascadeId
            nextLastTapAt = nil
        } else if let previousFocusId, nextIds.contains(previousFocusId) {
            // Keep the currently viewed card steady while newly arriving non-ask items join their group.
            nextFocusId = previousFocusId
            nextLastTapAt = previous.lastTapAt
        } else if let previousFocusId {
            // Focused conversation left the queue: the item after it takes over; if it was last, wrap to first.
            let successor: LiveQueueItem?
            if let oldIdx = previous.items.firstIndex(where: { $0.cascadeId == previousFocusId }),
               oldIdx + 1 < previous.items.count {
                successor = previous.items[(oldIdx + 1)...].first { nextIds.contains($0.cascadeId) }
            } else {
                successor = nil
            }
            nextFocusId = successor?.cascadeId ?? frontItem.cascadeId
            nextLastTapAt = previous.lastTapAt
        } else {
            nextFocusId = frontItem.cascadeId
            nextLastTapAt = nil
        }

        let nextShownAt: Date
        if nextFocusId != previousFocusId || previous.shownAt == nil {
            nextShownAt = now
        } else {
            nextShownAt = previous.shownAt ?? now
        }

        return LiveQueueState(
            items: nextItems,
            focusCascadeId: nextFocusId,
            lastTapAt: nextLastTapAt,
            shownAt: nextShownAt,
            updatedAt: now,
            noticeCount: noticeCount,
            waits: nextWaits
        )
    }

    /// Whether something waits in `next` that isn't known: a request, a reply or a failure. A step more, a run that starts,
    /// your own answer, and whatever leaves the queue or changes its place in it are no news.
    static func bringsNews(known: [String: LiveQueueWait], next: [LiveQueueItem]) -> Bool {
        next.contains { item in
            guard item.group != .running, !wasEndedByYou(item) else { return false }
            guard let old = known[item.cascadeId], old.group == item.group else { return true }
            guard item.group == .needsYou else { return item.updatedAt > old.updatedAt }
            // The number of a request can come after the request, or be missing for a moment. That is still the same one.
            guard let step = item.pendingApprovalStepIndex, let oldStep = old.requestStepIndex else { return false }
            return step != oldStep
        }
    }

    /// Denied or stopped: the conversation counts as unread, but it has no reply. When a subagent's request is denied, only
    /// the line below the title says so.
    private static func wasEndedByYou(_ item: LiveQueueItem) -> Bool {
        item.status == .cancelled || (item.group == .unread && item.activeToolAction == CascadeSummary.deniedSubtitle)
    }

    /// `known`, brought up to date with `items`. What isn't among them stays as it is.
    static func waits(after known: [String: LiveQueueWait], in items: [LiveQueueItem]) -> [String: LiveQueueWait] {
        items.reduce(into: known) { waits, item in
            guard item.group != .running else {
                waits[item.cascadeId] = nil
                return
            }
            let step = item.pendingApprovalStepIndex ?? waits[item.cascadeId]?.requestStepIndex
            waits[item.cascadeId] = LiveQueueWait(
                group: item.group,
                updatedAt: item.updatedAt,
                requestStepIndex: item.group == .needsYou ? step : nil
            )
        }
    }

    /// Advances focus to the following item in the queue, wrapping around to the first item.
    /// Mutates nothing else — never alters any item's `isUnread` flag.
    public static func next(
        state: LiveQueueState,
        now: Date
    ) -> LiveQueueState {
        guard !state.items.isEmpty else { return state }
        let currentIdx = state.focusIndex ?? 0
        let nextIdx = (currentIdx + 1) % state.items.count
        let nextFocusId = state.items[nextIdx].cascadeId
        let focusChanged = nextFocusId != state.focusCascadeId
        let nextShownAt: Date
        if focusChanged || state.shownAt == nil {
            nextShownAt = now
        } else {
            nextShownAt = state.shownAt ?? now
        }
        return LiveQueueState(
            items: state.items,
            focusCascadeId: nextFocusId,
            lastTapAt: now,
            shownAt: nextShownAt,
            updatedAt: now,
            noticeCount: state.noticeCount,
            waits: state.waits
        )
    }

    private static func isWithinFinishedWindow(updatedAt: Date, now: Date) -> Bool {
        guard updatedAt.timeIntervalSince1970 > 0 else { return false }
        let age = now.timeIntervalSince(updatedAt)
        return age <= maxFinishedAge
    }

    private static func sortAndCap(_ items: [LiveQueueItem], maxItems: Int) -> [LiveQueueItem] {
        guard !items.isEmpty, maxItems > 0 else { return [] }
        let sorted = items.sorted { lhs, rhs in
            if lhs.group.priorityRank != rhs.group.priorityRank {
                return lhs.group.priorityRank < rhs.group.priorityRank
            }
            if lhs.updatedAt != rhs.updatedAt {
                return lhs.updatedAt > rhs.updatedAt
            }
            return lhs.cascadeId < rhs.cascadeId
        }
        if sorted.count <= maxItems {
            return sorted
        }
        return Array(sorted.prefix(maxItems))
    }
}

/// Action kinds dispatched from Live Activity / Live Update surfaces.
public enum LiveQueueActionKind: String, Codable, Sendable, Equatable, Hashable {
    case allow = "ALLOW"
    case deny = "DENY"
    case stop = "STOP"
    case markRead = "MARK_READ"
    case next = "NEXT"

    public init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        let raw = (try? container.decode(String.self)) ?? ""
        self = LiveQueueActionKind(rawValue: raw) ?? .next
    }
}

/// Payload carried by every live card tap so the late-tap guard can validate timing,
/// conversation identity, and waiting step match.
public struct LiveQueueAction: Codable, Sendable, Equatable, Hashable {
    public var kind: LiveQueueActionKind
    public var cascadeId: String
    public var stepIndex: Int?
    public var shownAt: Date

    public init(
        kind: LiveQueueActionKind,
        cascadeId: String,
        stepIndex: Int? = nil,
        shownAt: Date
    ) {
        self.kind = kind
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
        self.shownAt = shownAt
    }
}

/// Reason a `LiveQueueAction` was ignored by `LiveActionGuard`.
public enum LiveActionRejectionReason: String, Sendable, Equatable, Hashable {
    case lateTapTooSoon
    case askNoLongerWaiting
    case stepMismatch
}

/// Result of evaluating a `LiveQueueAction` against `LiveActionGuard`.
public enum LiveActionGuardResult: Sendable, Equatable, Hashable {
    case accepted
    case rejected(LiveActionRejectionReason)

    public var isAccepted: Bool {
        if case .accepted = self { return true }
        return false
    }
}

/// Pure late-tap & stale-ask guard shared across iOS and Android live surfaces.
public enum LiveActionGuard {
    /// Minimum time (0.7 s / 700 ms) a card must be visible before destructive or state-changing taps count.
    public static let minTapDelay: TimeInterval = 0.7

    public static func evaluate(
        action: LiveQueueAction,
        currentItem: LiveQueueItem?,
        now: Date
    ) -> LiveActionGuardResult {
        if action.kind == .next {
            return .accepted
        }

        let elapsed = now.timeIntervalSince(action.shownAt)
        if elapsed < minTapDelay {
            return .rejected(.lateTapTooSoon)
        }

        if action.kind == .allow || action.kind == .deny {
            guard let currentItem,
                  currentItem.cascadeId == action.cascadeId,
                  currentItem.group == .needsYou else {
                return .rejected(.askNoLongerWaiting)
            }
            if let requestedStep = action.stepIndex,
               let currentStep = currentItem.pendingApprovalStepIndex,
               requestedStep != currentStep {
                return .rejected(.stepMismatch)
            }
        }

        return .accepted
    }

    public static func evaluate(
        action: LiveQueueAction,
        currentSummary: CascadeSummary?,
        isHostOnline: Bool = true,
        now: Date
    ) -> LiveActionGuardResult {
        if action.kind == .next {
            return .accepted
        }

        let elapsed = now.timeIntervalSince(action.shownAt)
        if elapsed < minTapDelay {
            return .rejected(.lateTapTooSoon)
        }

        if action.kind == .allow || action.kind == .deny {
            guard let currentSummary,
                  !currentSummary.isArchived,
                  currentSummary.cascadeId == action.cascadeId,
                  isHostOnline,
                  currentSummary.status == .waiting || currentSummary.status == .blocked else {
                return .rejected(.askNoLongerWaiting)
            }
            if let requestedStep = action.stepIndex, !currentSummary.pendingWaitingSteps.isEmpty {
                let matchesWaiting = currentSummary.pendingWaitingSteps.contains { $0.stepIndex == requestedStep }
                if !matchesWaiting {
                    return .rejected(.stepMismatch)
                }
            }
        }

        return .accepted
    }
}

/// Durable offline-sticky mark-read record persisted across syncs and app restarts until
/// either the host confirms the write, the host explicitly refuses it, or a newer reply arrives.
public struct PendingMarkReadRecord: Codable, Sendable, Equatable, Hashable {
    public var cascadeId: String
    public var markedAt: Date
    public var baselineUpdatedAt: Date
    public var baselineStepCount: Int
    public var instanceUuidOverride: String?

    public init(
        cascadeId: String,
        markedAt: Date,
        baselineUpdatedAt: Date = Date(timeIntervalSince1970: 0),
        baselineStepCount: Int = 0,
        instanceUuidOverride: String? = nil
    ) {
        self.cascadeId = cascadeId
        self.markedAt = markedAt
        self.baselineUpdatedAt = baselineUpdatedAt
        self.baselineStepCount = baselineStepCount
        self.instanceUuidOverride = instanceUuidOverride
    }

    /// Returns true when `incoming` reflects a newer reply or step progress after this
    /// mark-read was recorded, meaning the pending read override must be dropped.
    ///
    /// Compares against `baselineUpdatedAt` when available (falling back to `markedAt` only
    /// when no server baseline timestamp was recorded) so device-clock skew ahead of the host
    /// never masks a genuine newer reply.
    public func isSuperseded(by incoming: CascadeSummary) -> Bool {
        let baselineTs = baselineUpdatedAt.timeIntervalSince1970 > 0 ? baselineUpdatedAt : markedAt
        if incoming.updatedAt > baselineTs {
            return true
        }
        if baselineStepCount > 0 && incoming.stepCount > baselineStepCount {
            return true
        }
        return false
    }
}

/// Post-confirmation read guard recorded after a remote mark-read / viewed write succeeds.
///
/// Prevents already-read conversations from bouncing back to unread when:
/// 1. An in-flight or eventually-consistent `ListConversations` / summary poll returns a stale
///    `lastUserViewTime` (`nil` or older than the confirmed write), or
/// 2. The backend bumps `last_modified_time` within a few seconds of `UpsertConversationConfig` /
///    `UpdateConversationAnnotations` without any new steps (`stepCount` unchanged).
///
/// Immediately yields when a genuine new reply arrives (`stepCount` advances, `updatedAt` moves
/// past the write-echo tolerance, or status becomes `.waiting`/`.blocked`), or when another device
/// explicitly marks the conversation unread (`isMarkedAsUnread == true`).
public struct ConfirmedReadGuard: Codable, Sendable, Equatable, Hashable {
    public static let markedUnreadPropagationGraceSeconds: TimeInterval = 15.0
    public static let writeEchoUpdatedAtToleranceSeconds: TimeInterval = 10.0
    public static let maxAgeSeconds: TimeInterval = 7 * 86_400
    public static let maxEntries: Int = 100

    public var cascadeId: String
    public var confirmedViewedAt: Date
    public var confirmedWallClock: Date
    public var baselineUpdatedAt: Date
    public var baselineStepCount: Int
    public var initialServerMarkedAsUnread: Bool

    public init(
        cascadeId: String,
        confirmedViewedAt: Date,
        confirmedWallClock: Date,
        baselineUpdatedAt: Date = Date(timeIntervalSince1970: 0),
        baselineStepCount: Int = 0,
        initialServerMarkedAsUnread: Bool = false
    ) {
        self.cascadeId = cascadeId
        self.confirmedViewedAt = confirmedViewedAt
        self.confirmedWallClock = confirmedWallClock
        self.baselineUpdatedAt = baselineUpdatedAt
        self.baselineStepCount = baselineStepCount
        self.initialServerMarkedAsUnread = initialServerMarkedAsUnread
    }

    public func isSuperseded(by incoming: CascadeSummary, now: Date = Date()) -> Bool {
        if incoming.status == .waiting || incoming.status == .blocked {
            return true
        }
        if baselineStepCount > 0 && incoming.stepCount > baselineStepCount {
            return true
        }
        let effectiveAnchor = max(baselineUpdatedAt, confirmedViewedAt)
        if effectiveAnchor.timeIntervalSince1970 > 0
            && incoming.updatedAt.timeIntervalSince(effectiveAnchor) > Self.writeEchoUpdatedAtToleranceSeconds {
            return true
        }
        if incoming.isMarkedAsUnread {
            let withinPropagationGrace = initialServerMarkedAsUnread
                && confirmedWallClock.timeIntervalSince1970 > 0
                && now.timeIntervalSince(confirmedWallClock) < Self.markedUnreadPropagationGraceSeconds
            if !withinPropagationGrace {
                return true
            }
        }
        return false
    }
}

