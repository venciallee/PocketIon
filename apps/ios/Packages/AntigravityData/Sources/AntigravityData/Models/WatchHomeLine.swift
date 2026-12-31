import Foundation

/// The second line of a row on the Watch's Home: what a conversation does, or what it waits for.
public struct WatchHomeLine: Equatable, Sendable {
    public enum Tone: Equatable, Sendable {
        case soft, amber, coral
    }

    /// The first words, in their colour.
    public var words: String
    public var tone: Tone
    /// Queued, Not sent
    public var isStrong: Bool
    /// The rest is always soft.
    public var rest: String?
    /// Last on the line: how long ago.
    public var since: Date?
    public var timeStyle: PocketIonTime.Style
    /// It waits for you, and the Watch can't reach it.
    public var isLocked: Bool

    public init(
        _ words: String,
        tone: Tone = .soft,
        isStrong: Bool = false,
        rest: String? = nil,
        since: Date? = nil,
        timeStyle: PocketIonTime.Style = .row,
        isLocked: Bool = false
    ) {
        self.words = words
        self.tone = tone
        self.isStrong = isStrong
        self.rest = rest
        self.since = since
        self.timeStyle = timeStyle
        self.isLocked = isLocked
    }
}

public extension WatchHomeLine {
    static func of(_ message: WatchLocalQueuedMessage, _ language: AppLanguage) -> WatchHomeLine {
        switch message.stage {
        case .transcribing: return WatchHomeLine(PocketIonWords.transcribing(language))
        case .starting: return WatchHomeLine(PocketIonWords.starting(language))
        case .notUnderstood: return WatchHomeLine(PocketIonWords.didntCatchThat(language))
        case .queued: return .queued(message.rowReason, language)
        case .notSent: return .notSent(language)
        }
    }

    /// In All computers a row also says where it runs.
    static func of(
        _ session: WatchSessionSnapshot,
        in snapshot: WatchCompanionSnapshot,
        link: WatchLinkState,
        _ language: AppLanguage
    ) -> WatchHomeLine {
        if let waiting = session.latestQueuedBubble {
            let reason = waiting.queuedReason ?? link.queuedReason(language)
            return waiting.deliveryState == .failed ? .notSent(language) : .queued(reason, language)
        }
        // How it ended stays true without a connection.
        let isOver = session.status == .done || (session.status == .error && session.hasUnread)
        if !link.isOk, !isOver { return .cut(off: session, in: snapshot, link: link, language) }
        let isElsewhere = snapshot.isShowingAllHosts || !session.belongsToActiveHost(in: snapshot)
        let host = isElsewhere && !session.hostName.isEmpty ? session.hostName : nil
        return .live(session, on: host, language)
    }

    private static func queued(_ reason: String, _ language: AppLanguage) -> WatchHomeLine {
        WatchHomeLine(PocketIonWords.queued(language), tone: .amber, isStrong: true, rest: reason.isEmpty ? nil : reason)
    }

    private static func notSent(_ language: AppLanguage) -> WatchHomeLine {
        WatchHomeLine(
            PocketIonWords.notSent(language), tone: .coral, isStrong: true, rest: PocketIonWords.sendAgain(language)
        )
    }

    private static func cut(
        off session: WatchSessionSnapshot,
        in snapshot: WatchCompanionSnapshot,
        link: WatchLinkState,
        _ language: AppLanguage
    ) -> WatchHomeLine {
        let needsYou = session.status == .waitingApproval
        if case .hostOffline(let name) = link {
            return WatchHomeLine(PocketIonWords.whatOffline(name, language), isLocked: needsYou)
        }
        // Nothing gets there before somebody signs in, so that comes before what it asks.
        if link == .signInNeeded {
            return WatchHomeLine(PocketIonWords.signInNeeded(language), tone: .coral, isLocked: needsYou)
        }
        if needsYou {
            return WatchHomeLine(session.waitsFor.words(language), isLocked: true)
        }
        return WatchHomeLine(PocketIonWords.cached(language), since: snapshot.generatedAt, timeStyle: .line)
    }

    private static func live(_ session: WatchSessionSnapshot, on host: String?, _ language: AppLanguage) -> WatchHomeLine {
        switch session.status {
        case .waitingApproval:
            let need = session.waitsFor
            guard let host else { return WatchHomeLine(need.words(language), tone: .amber, since: need.since) }
            // The name of the computer needs the room.
            let words = need.kind == .approval ? PocketIonWords.approve(language) : need.words(language)
            return WatchHomeLine(words, tone: .amber, rest: host)
        case .running:
            guard let host else {
                return WatchHomeLine(session.plan?.words(language) ?? PocketIonWords.agentWorking(language))
            }
            let part = session.plan.map { "\($0.done)" + PocketIonWords.outOf("\($0.total)", language) }
            return WatchHomeLine(host, rest: part ?? PocketIonWords.agentWorking(language))
        case .done:
            return ended(PocketIonWords.done(language), session, host, tone: .soft)
        case .idle:
            // Nobody knows how it ended, so only when.
            return WatchHomeLine(host ?? "", since: session.updatedAt, timeStyle: .line)
        case .error:
            let failed = PocketIonConversationState.failed.word(language) ?? ""
            return ended(failed, session, host, tone: session.hasUnread ? .coral : .soft)
        }
    }

    private static func ended(_ words: String, _ session: WatchSessionSnapshot, _ host: String?, tone: Tone) -> WatchHomeLine {
        guard let host else { return WatchHomeLine(words, tone: tone, since: session.updatedAt) }
        return tone == .soft ? WatchHomeLine(host, rest: words) : WatchHomeLine(words, tone: tone, rest: host)
    }
}

extension WatchSessionSnapshot {
    /// An older iPhone doesn't say what for.
    var waitsFor: WatchNeed { need ?? WatchNeed(kind: pendingApproval == nil ? .unnamed : .approval) }
}

public extension WatchPlanProgress {
    /// The plan of the last turn. `nil` when it has none.
    static func ofLastTurn(in steps: [CascadeStep]) -> WatchPlanProgress? {
        for step in steps.reversed() {
            if let plan = step.stepPlan, !plan.steps.isEmpty {
                return WatchPlanProgress(done: plan.completedCount, total: plan.totalCount)
            }
            if step.type == .userInput, !step.isQueuedInOutbox { return nil }
        }
        return nil
    }
}

/// The mark of a row on the Watch's Home (`W01_SESSIONS`), matching `v2-watch-home`,
/// `v2-watch-home-no-iphone`, `v2-watch-home-no-network`, and `v2-watch-home-host-offline`:
/// - Live link (`isGrey == false`): blue-and-gold ring, spinning while running.
/// - Broken link or queued message (`isGrey == true`): static grey ring.
/// - Only the gap dot (`dot`) carries semantic status color (`amber` needs you, `coral` failed / not sent,
///   `emerald` unread), and stays visible on a grey ring when disconnected.
public struct WatchHomeMark: Equatable, Sendable {
    public var isGrey: Bool
    public var isSpinning: Bool
    public var dot: PocketIonConversationState.Accent?

    public init(
        isGrey: Bool = false,
        isSpinning: Bool = false,
        dot: PocketIonConversationState.Accent? = nil
    ) {
        self.isGrey = isGrey
        self.isSpinning = isSpinning
        self.dot = dot
    }
}

public extension WatchHomeMark {
    static func of(
        _ session: WatchSessionSnapshot,
        waiting: WatchLocalQueuedMessage? = nil,
        link: WatchLinkState
    ) -> WatchHomeMark {
        if let waiting {
            switch waiting.stage {
            case .transcribing, .starting:
                return WatchHomeMark(isGrey: false, isSpinning: true)
            case .queued, .notUnderstood:
                if waiting.isNewTask {
                    return WatchHomeMark(isGrey: true)
                }
            case .notSent:
                if waiting.isNewTask {
                    return WatchHomeMark(isGrey: !link.isOk, dot: .coral)
                }
            }
        }

        let hasFailedDelivery = waiting?.stage == .notSent || session.latestQueuedBubble?.deliveryState == .failed
        if hasFailedDelivery {
            return WatchHomeMark(isGrey: !link.isOk, isSpinning: false, dot: .coral)
        }

        let state = session.conversationState(isConnected: true)
        let hasWaiting = waiting != nil || session.latestQueuedBubble != nil
        if !link.isOk || hasWaiting {
            return WatchHomeMark(isGrey: true, isSpinning: false, dot: state.accent)
        }
        return WatchHomeMark(isGrey: false, isSpinning: state == .running, dot: state.accent)
    }
}

