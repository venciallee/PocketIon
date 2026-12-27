import AntigravityData
import SwiftUI

/// Screen `W01_SESSIONS`: Home. What needs you, what runs, and Hold to speak for a new task.
public struct WatchSessionsListView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.watchLanguage) private var language
    public let store: WatchAppStore

    public init(store: WatchAppStore) {
        self.store = store
    }

    public var body: some View {
        WatchFrame(
            title: "PocketIon",
            titleAccessibilityId: "watch.home.title",
            controlRow: {
                if store.canStartVoiceTask {
                    WatchHomeControlRow(store: store)
                } else {
                    stateBeforeSync
                }
            },
            bodyContent: {
                VStack(spacing: WatchMetrics.sibling) {
                    if store.canStartVoiceTask { rows } else { cardBeforeSync }
                }
                .padding(.horizontal, WatchMetrics.shapeEdge)
                .animation(WatchMotion.adaptive(WatchMotion.move, reduceMotion: reduceMotion), value: store.canStartVoiceTask)
            }
        )
    }

    // MARK: - Rows

    @ViewBuilder
    private var rows: some View {
        let sessions = store.displayedSessions
        if sessions.isEmpty {
            nothingHere
                .transition(.opacity)
        }
        LazyVStack(spacing: WatchMetrics.sibling) {
            ForEach(sessions) { session in
                row(session)
                    .transition(reduceMotion ? .opacity : .asymmetric(
                        insertion: .offset(y: WatchMetrics.padding).combined(with: .opacity),
                        removal: .opacity
                    ))
            }
        }
        .animation(WatchMotion.adaptive(WatchMotion.move, reduceMotion: reduceMotion), value: sessions.map(\.id))
    }

    /// A computer that refuses the sign-in says nothing about its agents, so that must not look like a quiet day.
    @ViewBuilder
    private var nothingHere: some View {
        if store.homeLinkState == .signInNeeded {
            WatchBeforeSyncCard(store: store, accessibilityId: "watch.home.syncNow")
        } else {
            WatchMessageCard(heading: PocketIonWords.noActiveAgents(language), message: PocketIonWords.startOneByVoice(language))
        }
    }

    private func row(_ session: WatchSessionSnapshot) -> some View {
        let waiting = store.localQueuedMessages(for: session.cascadeId).last
        let line = waiting.map { WatchHomeLine.of($0, language) }
            ?? WatchHomeLine.of(session, in: store.snapshot, link: store.linkState(for: session), language)
        return WatchRow(
            title: session.title,
            action: { tap(session, waiting) },
            lead: { WatchMark.ring(mark(for: session, waiting), size: 24) },
            subtitle: { WatchHomeLineText(line: line) }
        )
        .accessibilityIdentifier("watch.home.session.\(session.cascadeId)")
    }

    private func tap(_ session: WatchSessionSnapshot, _ waiting: WatchLocalQueuedMessage?) {
        guard let waiting, waiting.isNewTask else {
            store.navigationPath.append(.chat(cascadeId: session.cascadeId))
            return
        }
        switch waiting.stage {
        case .notSent: store.retryQueuedMessage(commandId: waiting.commandId)
        case .queued: store.navigationPath.append(.chat(cascadeId: session.cascadeId))
        // There is nothing to open yet.
        case .transcribing, .starting, .notUnderstood: break
        }
    }

    private func mark(for session: WatchSessionSnapshot, _ waiting: WatchLocalQueuedMessage?) -> WatchMarkVariant {
        let runs = WatchMarkVariant.running(isAnimated: !store.isVerificationMode)
        if let waiting, waiting.isNewTask {
            switch waiting.stage {
            case .transcribing, .starting: return runs
            case .queued, .notUnderstood: return .cached
            case .notSent: return .error
            }
        }
        let hasWaiting = waiting != nil || session.latestQueuedBubble != nil
        // While a message still waits to be sent, what went on here may be out of date.
        let isConnected = store.linkState(for: session).isOk && (session.status == .done || !hasWaiting)
        let state = session.conversationState(isConnected: isConnected)
        if state.hasGreyMark(isConnected: isConnected) { return .cached }
        switch state {
        case .needsYou: return .waitingApproval
        case .running: return runs
        case .failed: return .error
        case .unread: return .done(isUnread: true)
        case .read: return session.status == .idle ? .idle : .done()
        case .notConnected: return .cached
        }
    }

    // MARK: - Before the first computer

    private var isSignInNeeded: Bool { store.hasSyncedFromPhone && store.snapshot.concreteDevices.isEmpty }

    private var stateBeforeSync: some View {
        let isSyncing = !store.hasSyncedFromPhone && store.isInitialSyncRunning
        let words: String
        let dot: Color
        if isSignInNeeded {
            (words, dot) = (PocketIonWords.notPaired(language), WatchTheme.coral)
        } else if isSyncing {
            (words, dot) = (PocketIonWords.syncing(language), WatchTheme.blue)
        } else {
            (words, dot) = (PocketIonWords.notSynced(language), WatchTheme.greyDot)
        }
        return Button { store.navigationPath.append(.devices) } label: {
            HStack(spacing: 6) {
                WatchMark.dot(dot, size: 7)
                Text(words)
                    .watchFont(.act, weight: .semibold)
                    .foregroundStyle(WatchTheme.ink)
                    .lineLimit(1)
                    .contentTransition(.identity)
            }
            .padding(.leading, 7)
            .padding(.trailing, 12)
            .frame(height: WatchMetrics.control)
            .background(WatchGlassCapsuleBackground())
            .contentShape(Rectangle().inset(by: WatchPillMetrics.touchOutset))
        }
        .buttonStyle(WatchTactileButtonStyle())
        .accessibilityLabel(words)
        .accessibilityIdentifier("watch.home.devicesButton")
    }

    private var cardBeforeSync: some View {
        WatchBeforeSyncCard(store: store, accessibilityId: "watch.home.syncNow")
            .transition(.opacity)
    }
}

/// What to do on the iPhone before the Watch has anything to show. The same on Home and on Computers.
struct WatchBeforeSyncCard: View {
    @Environment(\.watchLanguage) private var language
    let store: WatchAppStore
    let accessibilityId: String

    var body: some View {
        let isSignInNeeded = store.hasSyncedFromPhone
        WatchMessageCard(
            heading: isSignInNeeded ? PocketIonWords.signInOnIPhone(language) : PocketIonWords.waitingForIPhone(language),
            message: message(isSignInNeeded: isSignInNeeded),
            buttonTitle: PocketIonWords.syncNow(language),
            buttonEnabled: !store.isInitialSyncRunning,
            buttonAccessibilityId: accessibilityId,
            buttonAction: { store.requestRefreshFromPhone(userInitiated: true) }
        )
    }

    private func message(isSignInNeeded: Bool) -> String {
        if isSignInNeeded { return PocketIonWords.openIPhoneToSignIn(language) }
        if store.phoneNeedsUnlockAfterReboot { return PocketIonWords.unlockIPhoneOnce(language) }
        return PocketIonWords.openIPhoneToSync(language)
    }
}

/// `Needs approval · 3m`, `Queued · for iPhone`, `Mac mini · 1 of 3`
struct WatchHomeLineText: View {
    @Environment(PageNow.self) private var pageNow: PageNow?
    @Environment(\.watchLanguage) private var language
    let line: WatchHomeLine

    var body: some View {
        let page = pageNow ?? PageNow()
        let time = page.ago(line.since, line.timeStyle, language)
        HStack(spacing: WatchMetrics.pair) {
            if line.isLocked {
                Image(systemName: "lock.fill")
                    .watchSign(9)
                    .foregroundStyle(WatchTheme.soft)
                    .frame(width: 11)
            }
            if let time {
                // With large text the time goes first.
                ViewThatFits(in: .horizontal) {
                    words(time)
                    words(nil)
                }
            } else {
                words(nil)
            }
        }
        .watchFont(.glance)
        .contentTransition(.identity)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(
            [line.words, line.rest, page.ago(line.since, .voice, language)].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: ", ")
        )
    }

    /// The time belongs to the words, the rest is less important.
    private func words(_ time: String?) -> Text {
        Text(line.isStrong ? "\(Text(line.words).fontWeight(.semibold))" : "\(line.words)")
            .foregroundStyle(color)
            + Text(following(line.rest, line.words)).foregroundStyle(WatchTheme.soft)
            + Text(following(time, line.words + (line.rest ?? ""))).foregroundStyle(line.rest == nil ? color : WatchTheme.soft)
    }

    private var color: Color {
        switch line.tone {
        case .soft: return WatchTheme.soft
        case .amber: return WatchTheme.amber
        case .coral: return WatchTheme.coral
        }
    }

    private func following(_ text: String?, _ before: String) -> String {
        guard let text else { return "" }
        return before.isEmpty ? text : " · " + text
    }
}
