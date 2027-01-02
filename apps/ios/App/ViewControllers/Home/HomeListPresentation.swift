import SwiftUI
import AntigravityData

/// Timing of Home's lists (`v2-ios-home-actions-motion`).
enum HomeListMotion {
    /// Marks, digits and labels change over.
    static func change(reduceMotion: Bool) -> Animation {
        AntigravityMotion.fade(0.16, reduceMotion: reduceMotion)
    }
    /// A list that leaves fades first…
    static let leaveDuration: Double = 0.18
    /// …then its room closes and the list below moves up.
    static let foldDuration: Double = 0.32
    static let dotDuration: Double = 0.22
    static let dotDelay: Double = 0.15
    static let dotStagger: Double = 0.10
    static let readHold: Double = 0.33
    static let throughHold: Double = 0.5

    /// `afterLeave`: a batch is done and its rows leave together, so the room closes after they faded.
    static func fold(afterLeave: Bool) -> Animation {
        let curve = Animation.timingCurve(0.3, 0.9, 0.3, 1, duration: foldDuration)
        return afterLeave ? curve.delay(leaveDuration) : curve
    }

    static func dotOut(index: Int, reduceMotion: Bool) -> Animation {
        guard !reduceMotion else { return .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration) }
        return .timingCurve(0.3, 0.9, 0.3, 1, duration: dotDuration)
            .delay(dotDelay + dotStagger * Double(index))
    }

    /// From the tap on Mark all read until the list leaves, for `marks` dots on screen.
    static func readDuration(marks: Int, reduceMotion: Bool) -> Double {
        guard !reduceMotion else { return throughHold }
        return dotDelay + dotStagger * Double(max(0, marks - 1)) + dotDuration + readHold
    }

    /// Lists and rows only fade; their room is closed by `fold`. `isStill`: screenshots. Before Home is settled they are
    /// there at once: the launch opens it one frame after they came.
    static func transition(reduceMotion: Bool, isStill: Bool, isSettled: Bool) -> AnyTransition {
        if isStill { return .identity }
        let coming: Animation
        let leaving: Animation
        if reduceMotion {
            coming = .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            leaving = coming
        } else {
            coming = .easeOut(duration: 0.2).delay(0.12)
            leaving = .easeOut(duration: leaveDuration)
        }
        return .asymmetric(
            insertion: isSettled ? .opacity.animation(coming) : .identity,
            removal: .opacity.animation(leaving)
        )
    }
}

/// How far the running batch is. Only the button reads it.
@MainActor
@Observable
final class HomeApproveProgress {
    enum Phase: Equatable {
        case busy
        case through
    }

    fileprivate(set) var phase: Phase = .busy
    fileprivate(set) var done = 0
    fileprivate(set) var total = 0
}

/// A waiting row as it was at the tap: the store takes an approved ask out of the list at once.
struct HomeApprovalPicture {
    let summary: CascadeSummary
    let symbolName: String
    let subtitle: TimedText
    let spokenSubtitle: String?
    let isRisky: Bool

    init(
        summary: CascadeSummary,
        symbolName: String,
        subtitle: TimedText,
        spokenSubtitle: String? = nil,
        isRisky: Bool
    ) {
        self.summary = summary
        self.symbolName = symbolName
        self.subtitle = subtitle
        self.spokenSubtitle = spokenSubtitle
        self.isRisky = isRisky
    }
}

/// One ask that is being approved. Only its own row reads `mark`, so an answer redraws one row.
@MainActor
@Observable
final class HomeApprovalRow {
    enum Mark: Equatable {
        case busy
        case through
    }

    let picture: HomeApprovalPicture
    fileprivate let batch: Int
    fileprivate(set) var mark: Mark = .busy

    init(picture: HomeApprovalPicture, batch: Int) {
        self.picture = picture
        self.batch = batch
    }
}

/// What Home's lists show while Approve all or Mark all read is at work.
///
/// The store writes at once, as always. This only keeps the picture of the tapped rows until they
/// leave together. It starts no request and holds nothing once the rows are gone.
@MainActor
@Observable
final class HomeListPresentation {
    /// Asks on their way, by conversation. Changes at the tap, when one fails and when the rows leave.
    private(set) var approvals: [String: HomeApprovalRow] = [:]
    /// Order of the list at the tap.
    private(set) var approvalOrder: [String] = []
    /// The button shows the batch instead of its label.
    private(set) var isBatchOnScreen = false
    /// Requests of a batch are still out. A second batch has to wait for them.
    private(set) var isBatchInFlight = false
    private(set) var failureReasons: [String: String] = [:]
    /// Rows that were just marked read, until their list leaves.
    private(set) var heldUnread: [CascadeSummary] = []
    /// True while a finger is touching the waiting card so rows never reorder under touch.
    private(set) var isWaitingTouchHeld = false

    let progress = HomeApproveProgress()

    /// Rows that finished are leaving: the lists below wait until they faded. Read while `body` runs
    /// for the change itself, so it must not cause a pass of its own.
    @ObservationIgnored private(set) var isLeaving = false
    /// Home has been on screen for a moment. Before that it takes its size without a motion.
    @ObservationIgnored private(set) var isSettled = false
    /// Throttles repeat toasts when tapping an Off Approve button (`Wait.hintAgain`, 30 s).
    @ObservationIgnored var offApproveThrottle = HomeOffApproveThrottle()

    @ObservationIgnored private var touchHeldOrder: [String] = []
    @ObservationIgnored private var batchGate = HomeApproveBatchGate()
    @ObservationIgnored private var batchTask: Task<Void, Never>?
    @ObservationIgnored private var readTask: Task<Void, Never>?
    @ObservationIgnored private var leaveTask: Task<Void, Never>?

    // MARK: Lists

    /// Freezes the current waiting row order while a finger is down.
    func beginWaitingTouchHold(order: [String]) {
        guard !isWaitingTouchHeld else { return }
        touchHeldOrder = order
        isWaitingTouchHeld = true
    }

    /// Releases the touch-frozen waiting row order once the finger lifts.
    func endWaitingTouchHold() {
        guard isWaitingTouchHeld else { return }
        touchHeldOrder = []
        isWaitingTouchHeld = false
    }

    /// The asks to show: online first then offline, with rows that are on their way or under a finger kept in place.
    func displayedWaiting(_ live: [CascadeSummary], offlineIds: Set<String> = []) -> [CascadeSummary] {
        let held = !approvals.isEmpty ? approvalOrder : (isWaitingTouchHeld ? touchHeldOrder : [])
        let kept = Set(approvals.keys)
        let orderedIds = HomeListActionLabel.orderedWaitingIds(
            liveIds: live.map(\.cascadeId),
            offlineIds: offlineIds,
            heldOrder: held,
            keptIds: kept,
            freezeOrder: isWaitingTouchHeld
        )
        let liveById = Dictionary(live.map { ($0.cascadeId, $0) }, uniquingKeysWith: { first, _ in first })
        return orderedIds.compactMap { liveById[$0] ?? approvals[$0]?.picture.summary }
    }

    /// An approved ask runs on at once. Its row comes to Running when it has left Needs you.
    func displayedRunning(_ live: [CascadeSummary]) -> [CascadeSummary] {
        guard !approvals.isEmpty else { return live }
        return live.filter { approvals[$0.cascadeId] == nil }
    }

    // MARK: Approvals

    /// Starts the picture of a batch and returns its number.
    func beginBatch(_ pictures: [HomeApprovalPicture], total: Int, order: [String]) -> Int {
        let number = batchGate.beginBatch()
        recordRows(pictures, batch: number, order: order)
        progress.phase = .busy
        progress.done = 0
        progress.total = total
        syncBatchFlags()
        return number
    }

    /// `Retry` on one failed row.
    func beginRetry(_ picture: HomeApprovalPicture, order: [String]) -> Int {
        let number = batchGate.beginRetry()
        recordRows([picture], batch: number, order: order)
        return number
    }

    private func recordRows(_ pictures: [HomeApprovalPicture], batch number: Int, order: [String]) {
        if approvals.isEmpty { approvalOrder = order }
        var next = approvals
        for picture in pictures {
            let id = picture.summary.cascadeId
            next[id] = HomeApprovalRow(picture: picture, batch: number)
            if failureReasons[id] != nil { failureReasons[id] = nil }
        }
        approvals = next
    }

    /// The task that sends the batch. It ends with the view or host switch, and always releases the button.
    func runBatch(batch number: Int, _ operation: @escaping @MainActor () async -> Void) {
        batchTask?.cancel()
        batchTask = Task { @MainActor [weak self] in
            defer { self?.finishBatchIfStuck(batch: number) }
            await operation()
        }
    }

    func isCurrentBatch(_ number: Int) -> Bool {
        batchGate.isCurrent(number)
    }

    /// One ask has its answer. `failure` is nil when it went through; `isOpen` when it needs a look instead.
    func settle(_ cascadeId: String, batch number: Int, failure: String?, isOpen: Bool, countsInBatch: Bool) {
        guard batchGate.isCurrent(number) else { return }
        if countsInBatch, batchGate.isCurrentButtonBatch(number), isBatchOnScreen {
            progress.done = min(progress.done + 1, progress.total)
        }
        if failure == nil, !isOpen {
            if failureReasons[cascadeId] != nil { failureReasons[cascadeId] = nil }
            if let row = approvals[cascadeId], row.batch == number {
                row.mark = .through
            }
            return
        }
        if let failure {
            failureReasons[cascadeId] = failure
        } else if failureReasons[cascadeId] != nil {
            failureReasons[cascadeId] = nil
        }
        // Back to a normal row of the list, with Retry when it failed (or Later without Retry when offline).
        if approvals[cascadeId]?.batch == number {
            approvals[cascadeId] = nil
            if approvals.isEmpty { approvalOrder = [] }
        }
    }

    /// All answers are in. `Approved` is said only when every ask went through.
    @discardableResult
    func endRequests(batch number: Int, allApproved: Bool) -> Bool {
        guard batchGate.endRequests(batch: number) else { return false }
        syncBatchFlags()
        if isBatchOnScreen, allApproved { progress.phase = .through }
        return true
    }

    /// Shows the result for half a second, then the approved rows leave together.
    func leave(batch number: Int, isButtonBatch: Bool) async {
        guard batchGate.isCurrent(number) else { return }
        if approvals.values.contains(where: { $0.batch == number }) {
            try? await Task.sleep(for: .seconds(HomeListMotion.throughHold))
            guard !Task.isCancelled, batchGate.isCurrent(number) else { return }
        }
        let rest = approvals.filter { $0.value.batch != number }
        let hasRows = rest.count != approvals.count
        let shouldClearButton = isButtonBatch && batchGate.isCurrentButtonBatch(number) && isBatchOnScreen
        guard hasRows || shouldClearButton else { return }
        if hasRows {
            markLeaving()
            approvals = rest
            if rest.isEmpty { approvalOrder = [] }
        }
        if batchGate.finishLeaving(batch: number, isButtonBatch: isButtonBatch) {
            syncBatchFlags()
        }
    }

    private func finishBatchIfStuck(batch number: Int) {
        guard batchGate.isCurrentButtonBatch(number) else { return }
        batchGate.finishIfStuck(batch: number)
        syncBatchFlags()
    }

    private func syncBatchFlags() {
        if isBatchInFlight != batchGate.isBatchInFlight {
            isBatchInFlight = batchGate.isBatchInFlight
        }
        if isBatchOnScreen != batchGate.isBatchOnScreen {
            isBatchOnScreen = batchGate.isBatchOnScreen
        }
    }

    // MARK: Mark all read

    /// Keeps the rows for the moment their dots go out. The store has its own write.
    func beginRead(_ rows: [CascadeSummary], marks: Int, reduceMotion: Bool) {
        readTask?.cancel()
        heldUnread = rows
        let duration = HomeListMotion.readDuration(marks: marks, reduceMotion: reduceMotion)
        readTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .seconds(duration))
            guard !Task.isCancelled, let self else { return }
            self.markLeaving()
            self.heldUnread = []
        }
    }

    /// Undo or a new reply: the real list is back, so the old picture goes at once.
    func endReadEarly() {
        guard !heldUnread.isEmpty else { return }
        readTask?.cancel()
        readTask = nil
        heldUnread = []
    }

    // MARK: Life of the view

    /// Runs with the view. Changes in its first moment (launch, coming back) show without a motion. At launch that
    /// moment ends when the launch picture goes: until then nobody sees them.
    func becomeSettled(after launch: LaunchMotion?) async {
        if await launch?.untilGo() != true {
            try? await Task.sleep(for: .milliseconds(700))
        }
        guard !Task.isCancelled else { return }
        isSettled = true
    }

    /// Another computer: its lists have nothing to do with rows that are on their way here.
    func hostChanged() {
        batchTask?.cancel()
        batchTask = nil
        batchGate.resetForScopeOrViewChange()
        syncBatchFlags()
        clearPicture()
        offApproveThrottle.reset()
        if !failureReasons.isEmpty { failureReasons = [:] }
    }

    func viewDisappeared() {
        isSettled = false
        batchTask?.cancel()
        batchTask = nil
        batchGate.resetForScopeOrViewChange()
        syncBatchFlags()
        clearPicture()
    }

    private func clearPicture() {
        endReadEarly()
        endWaitingTouchHold()
        if !approvals.isEmpty { approvals = [:] }
        if !approvalOrder.isEmpty { approvalOrder = [] }
        if isBatchOnScreen { isBatchOnScreen = false }
        leaveTask?.cancel()
        isLeaving = false
    }

    private func markLeaving() {
        isLeaving = true
        leaveTask?.cancel()
        leaveTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .seconds(HomeListMotion.leaveDuration + HomeListMotion.foldDuration))
            guard !Task.isCancelled else { return }
            self?.isLeaving = false
        }
    }
}
