import AntigravityData
import SwiftUI

/// Screen `W03_CHAT_STREAM`: a conversation. What you said, what it did, what it answered.
public struct WatchChatStreamView: View {
    private static let freshFor: TimeInterval = 5

    @Bindable public var store: WatchAppStore
    public let cascadeId: String
    public var onBack: () -> Void

    public init(store: WatchAppStore, cascadeId: String, onBack: @escaping () -> Void) {
        self.store = store
        self.cascadeId = cascadeId
        self.onBack = onBack
    }

    private var session: WatchSessionSnapshot? { store.session(for: cascadeId) }

    public var body: some View {
        Group {
            if let session {
                WatchConversationView(store: store, session: session, onBack: onBack)
            } else {
                WatchMissingConversationView(store: store, cascadeId: cascadeId, onBack: onBack)
            }
        }
        .environment(\.watchHoldsStill, store.isVerificationMode && !WatchAppStore.showsSampleMotion)
        .onAppear {
            let isMoving = session.map { [.running, .waitingApproval].contains($0.status) } ?? true
            guard isMoving || Date().timeIntervalSince(store.lastSnapshotAppliedAt) >= Self.freshFor else { return }
            store.requestRefreshFromPhone(userInitiated: false, focusCascadeId: cascadeId)
        }
    }
}

private struct WatchConversationView: View {
    private struct OpeningStep: Equatable {
        var isLoaded: Bool
        var top: CGFloat?
    }

    /// Long enough for a page of messages to be laid out.
    private static let openingSettleTime: Duration = .milliseconds(300)
    private static let filesFailedId = "watch.chat.retryFiles"

    @Bindable var store: WatchAppStore
    let session: WatchSessionSnapshot
    let onBack: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dismiss) private var dismiss
    @Environment(\.watchLanguage) private var language
    /// Starts without an edge: a position tied to one ignores the first move to an offset.
    @State private var scrollPosition = ScrollPosition()
    @State private var place = WatchScrollPlace()
    @State private var lastSeenMessageId: String?
    @State private var isOpening = true
    @State private var openingTop: CGFloat?
    @State private var told: WatchToldCard?

    private var cascadeId: String { session.cascadeId }
    private var messages: [WatchChatBubbleItem] { store.displayedMessages(for: session) }
    private var transcript: WatchTranscript? { store.transcripts[cascadeId] }
    private var isLoading: Bool { store.isLoadingSessionDetail(for: cascadeId) }
    private var hasNewerPage: Bool { transcript?.hasNewerPage == true }

    private func handleBack() {
        let hadPath = !store.navigationPath.isEmpty
        onBack()
        if !hadPath {
            dismiss()
        }
    }

    private func reviewAction(for page: WatchConversationPage) -> (() -> Void)? {
        guard case .review(let approval) = page.control else { return nil }
        return { store.activeApprovalSheet = approval }
    }

    /// Messages that arrived below while the user was reading further up.
    private func unseenCount(in messages: [WatchChatBubbleItem]) -> Int {
        guard !place.isAtEnd, let lastSeenMessageId,
              let seen = messages.lastIndex(where: { $0.id == lastSeenMessageId }) else { return 0 }
        return messages.count - 1 - seen
    }

    /// Your last message, while the conversation has not confirmed it yet.
    private var justSentText: String? {
        guard let last = messages.last, last.isUser, last.stepIndex == nil else { return nil }
        return last.text
    }

    var body: some View {
        let messages = messages
        let page = WatchConversationPage(
            session: session, messages: messages, link: store.linkState(for: session), answer: store.questionAnswers[cascadeId]
        )
        WatchFrame(
            title: session.title.isEmpty ? PocketIonWords.conversation(language) : session.title,
            scrollBehavior: scrollBehavior(page),
            leftControl: {
                WatchGlassCircleButton(
                    systemName: "chevron.left",
                    accessibilityLabel: PocketIonWords.back(language),
                    accessibilityId: "watch.nav.back",
                    action: handleBack
                )
            },
            rightControl: { WatchConversationControl(control: page.control, cascadeId: cascadeId, store: store) },
            bodyContent: { content(page, isEmpty: messages.isEmpty) },
            bottomDock: { EmptyView() }
        )
        .onAppear {
            store.advertiseHandoff(cascadeId: cascadeId, target: .chat)
            store.requestSessionDetailIfNeeded(for: cascadeId)
        }
        .onDisappear { store.isChatScrolling = false }
        .onChange(of: store.isPhoneReachable) { _, reachable in
            if reachable {
                store.requestSessionDetailIfNeeded(for: cascadeId)
                loadEarlier(from: place)
            }
        }
        .onChange(of: transcript) { old, new in
            if hasNewerPage, place.isAtEnd {
                showLatest()
                return
            }
            // A page of tool steps can add nothing to read. Then nothing scrolls either, so go on from here.
            guard place.isNearStart, let old, let new, old.earlierCursor != new.earlierCursor,
                  old.messages.count == new.messages.count else { return }
            store.loadEarlierMessages(for: cascadeId)
        }
        .onChange(of: messages.last?.id, initial: true) { old, last in
            guard place.isAtEnd || isOpening else { return }
            lastSeenMessageId = last
            // Someone at the end stays at the end.
            if old != nil, old != last, !isOpening { moveToEnd() }
        }
        .onChange(of: justSentText) { _, text in
            if text != nil { moveToEnd() }
        }
        .task(id: OpeningStep(isLoaded: transcript != nil, top: openingTop)) {
            guard transcript != nil, (try? await Task.sleep(for: Self.openingSettleTime)) != nil else { return }
            isOpening = false
        }
        .onChange(of: isOpening) {
            showSamplePlace(messages)
            loadEarlier(from: place)
        }
        .task(id: told) {
            guard told != nil, !(store.sampleConversation?.isCardTold ?? false),
                  (try? await Task.sleep(for: WatchToldCard.duration)) != nil else { return }
            told = nil
        }
        .overlay(alignment: .bottom) { newMessagesPill(unseenCount(in: messages)) }
    }

    // MARK: - Page

    @ViewBuilder
    private func content(_ page: WatchConversationPage, isEmpty: Bool) -> some View {
        let onReview = reviewAction(for: page)
        VStack(alignment: .leading, spacing: WatchMetrics.sibling) {
            if isEmpty, page.items.isEmpty {
                nothingHere
            } else {
                if store.hasEarlierMessages(for: cascadeId) {
                    WatchEarlierRow(store: store, cascadeId: cascadeId)
                }
                ForEach(Array(page.items.enumerated()), id: \.element.id) { index, item in
                    if item.id == page.firstWaitingId, let files = page.files { fileCards(files) }
                    WatchChatItemView(
                        content: item.content, store: store, cascadeId: cascadeId, told: told, onReview: onReview, onTap: tapCard
                    )
                        .background { if isOpening, item.id == page.openingId { openingReader } }
                        .padding(.top, page.beginsTurn(at: index) ? WatchChatMetrics.turnGap : 0)
                        .modifier(WatchFadeIn(isNew: !isOpening && transcript?.lastChange == .earlier))
                        .transition(settling)
                }
                if page.firstWaitingId == nil, let files = page.files { fileCards(files) }
                if let live = page.live { WatchLiveLine(live: live, progress: page.progress) }
                if !session.hasHydratedDetails, !isLoading, let failure = store.detailFailureByCascadeId[cascadeId] {
                    retryLine(failure)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, WatchMetrics.wordEdge)
        .padding(.top, WatchChatMetrics.wordsLift)
        // Only what comes at the end moves in. A page above must not push the line being read.
        .animation(isOpening || !place.isAtEnd ? nil : moving, value: page.items.last?.id)
    }

    /// Sent words and new replies come up from a little below.
    private var settling: AnyTransition {
        reduceMotion ? .opacity : .opacity.combined(with: .offset(y: WatchMetrics.padding))
    }

    private var moving: Animation { WatchMotion.adaptive(WatchMotion.move, reduceMotion: reduceMotion) }

    private var openingReader: some View {
        Color.clear.onGeometryChange(for: CGFloat.self) {
            $0.frame(in: .named(WatchScrollBehavior.contentSpace)).minY
        } action: {
            openingTop = $0
        }
    }

    /// Never an empty page that looks like an answer: it says whether there is nothing, or nothing came.
    @ViewBuilder private var nothingHere: some View {
        if isLoading {
            WatchTurningRing()
                .frame(maxWidth: .infinity)
                .accessibilityElement()
                .accessibilityLabel(PocketIonWords.loading(PocketIonWords.conversation(language).lowercased(), language))
                .accessibilityIdentifier("watch.chat.loadingDetail")
        } else if session.hasHydratedDetails {
            quietLine(PocketIonWords.noMessages(language), "watch.chat.empty")
        } else if store.canReachPhone {
            retryLine(store.detailFailureByCascadeId[cascadeId])
        } else {
            quietLine(PocketIonWords.bringIPhoneNearby(language), "watch.chat.needsPhone")
        }
    }

    private func quietLine(_ words: String, _ accessibilityId: String) -> some View {
        Text(words)
            .watchFont(.glance)
            .watchBoardLines(.glance)
            .foregroundStyle(WatchTheme.soft)
            .accessibilityIdentifier(accessibilityId)
    }

    private func retryLine(_ failure: WatchDetailFailure?, _ accessibilityId: String = "watch.chat.retryDetail") -> some View {
        let (reason, canRetry) = store.loadFailureWords(failure, in: cascadeId)
        return WatchRetryLine(reason: reason, canRetry: canRetry, accessibilityId: accessibilityId) {
            store.requestSessionDetailIfNeeded(for: cascadeId, force: true)
        }
        .frame(maxWidth: .infinity)
    }

    // MARK: - Files

    @ViewBuilder
    private func fileCards(_ files: WatchFileList) -> some View {
        VStack(alignment: .leading, spacing: WatchMetrics.sibling) {
            ForEach(files.cards) { card in
                WatchThingCard(
                    systemName: card.systemName, text: card.text(language), told: told?.id == card.id ? told?.words : nil,
                    accessibilityId: card.kind == .changes ? "watch.chat.changesCard" : "watch.chat.fileCard"
                ) {
                    tapCard(card.id, card)
                }
                .padding(.horizontal, WatchChatMetrics.cardOutset)
            }
            if files.moreCount > 0 {
                quietLine(PocketIonWords.moreOnIPhone(files.moreCount, language), "watch.chat.moreFiles")
            }
            // Reading them failed. That is not the same as nothing made.
            if let failure = files.failure { retryLine(failure, Self.filesFailedId) }
        }
        .padding(.top, WatchMetrics.sibling)
    }

    /// A card doesn't open here. It says where for a moment, and the iPhone goes there.
    private func tapCard(_ id: String, _ file: WatchFileCard?) {
        let target: WatchPhoneHandoffTarget
        switch file?.kind {
        case .changes?: target = .changes
        case .some where file?.path.isEmpty == false || file?.role != nil: target = .artifact
        default: target = .chat
        }
        let isSent = store.continueOnPhone(
            cascadeId: cascadeId, target: target, path: target == .artifact ? file?.path : nil
        )
        let words = isSent ? PocketIonWords.onIPhoneOrMac(language) : PocketIonWords.noIPhone(language)
        withAnimation(WatchMotion.fade) { told = WatchToldCard(id: id, words: words) }
        AccessibilityNotification.Announcement(words).post()
    }

    // MARK: - Place

    private func scrollBehavior(_ page: WatchConversationPage) -> WatchScrollBehavior {
        WatchScrollBehavior(
            position: $scrollPosition,
            isOpening: $isOpening,
            openingTop: page.openingId == nil ? nil : openingTop.map { $0 - WatchChatMetrics.wordsLift },
            pageAbove: transcript?.lastChange == .earlier ? transcript?.earlierCursor ?? 0 : nil,
            onPlaceChange: { newPlace in
                if newPlace != place {
                    place = newPlace
                    if newPlace.isAtEnd {
                        lastSeenMessageId = messages.last?.id
                        if hasNewerPage { showLatest() }
                    }
                }
                loadEarlier(from: newPlace)
            },
            onScrollingChange: { store.isChatScrolling = $0 }
        )
    }

    /// Takes the place as an argument: `place` can still hold the previous one right after it is set.
    private func loadEarlier(from place: WatchScrollPlace) {
        guard !isOpening, place.isNearStart else { return }
        store.loadEarlierMessages(for: cascadeId)
    }

    private func moveToEnd() {
        withAnimation(moving) {
            scrollPosition.scrollTo(edge: .bottom)
        }
    }

    private func showLatest() {
        store.showLatestMessages(for: cascadeId)
        moveToEnd()
    }

    /// The boards show a conversation at places it doesn't open at by itself.
    private func showSamplePlace(_ messages: [WatchChatBubbleItem]) {
        guard let sample = store.sampleConversation, !isOpening else { return }
        switch sample.place {
        case .latest: break
        case .start: scrollPosition.scrollTo(y: 0)
        case .end: scrollPosition.scrollTo(edge: .bottom)
        }
        if sample.isCardTold, let last = messages.last {
            told = WatchToldCard(id: "\(last.id)-full", words: PocketIonWords.onIPhoneOrMac(language))
        }
    }

    @ViewBuilder
    private func newMessagesPill(_ count: Int) -> some View {
        let isShown = count > 0 || hasNewerPage
        ZStack {
            if isShown {
                WatchNewMessagesPill(count: count, action: showLatest)
                    .transition(.opacity)
            }
        }
        .ignoresSafeArea(edges: .bottom)
        .animation(WatchMotion.fade, value: isShown)
    }
}

// MARK: - The control beside Back

private struct WatchConversationControl: View {
    let control: WatchConversationPage.Control
    let cascadeId: String
    let store: WatchAppStore

    @Environment(\.watchLanguage) private var language

    var body: some View {
        ZStack(alignment: .trailing) {
            pill.transition(.opacity)
        }
        .animation(WatchMotion.fade, value: control)
    }

    @ViewBuilder private var pill: some View {
        switch control {
        case .reply:
            WatchVoicePill(.reply(cascadeId: cascadeId), accessibilityId: "watch.chat.voiceFab")
        case .answer(let requestId):
            WatchAnswerPill(target: .answer(cascadeId: cascadeId, requestId: requestId))
        case .review(let approval):
            WatchPill(
                PocketIonWords.review(language), systemName: "chevron.right", isPrimary: true,
                accessibilityId: "watch.chat.reviewButton"
            ) {
                store.activeApprovalSheet = approval
            }
        case .onIPhone:
            WatchPill(
                PocketIonWords.onIPhone(language), shortTitle: PocketIonWords.onIPhoneShort(language),
                systemName: "iphone", isPrimary: true, accessibilityId: "watch.chat.onIPhone"
            ) {
                store.openOnPhone(cascadeId: cascadeId, target: .chat)
            }
        case .cut:
            let link = store.linkState(for: store.session(for: cascadeId))
            let words = link.blockedAnswerWords(language) ?? PocketIonWords.noIPhone(language)
            WatchGlassCircleButton(
                systemName: link.approvalBlockedSymbolName,
                foreground: WatchTheme.coral,
                iconSize: WatchPillMetrics.glyph,
                accessibilityLabel: words,
                accessibilityId: "watch.chat.cut"
            ) {
                store.showToast(words)
            }
        }
    }
}

// MARK: - Over and under the messages

/// Earlier messages come out of the dark in their place.
private struct WatchFadeIn: ViewModifier {
    @State private var isShown: Bool

    init(isNew: Bool) { _isShown = State(initialValue: !isNew) }

    func body(content: Content) -> some View {
        content
            .opacity(isShown ? 1 : 0)
            .onAppear {
                guard !isShown else { return }
                withAnimation(WatchMotion.fade) { isShown = true }
            }
    }
}

/// Earlier messages load by themselves. The row is as high in every state, so the messages below never move.
private struct WatchEarlierRow: View {
    private static let gapBelow = WatchMetrics.sibling * 2

    let store: WatchAppStore
    let cascadeId: String

    @Environment(\.watchLanguage) private var language

    var body: some View {
        let load = store.earlierLoads[cascadeId]
        ZStack {
            if case .failed(let failure) = load {
                let (reason, canRetry) = store.loadFailureWords(failure, in: cascadeId)
                WatchRetryLine(reason: reason, canRetry: canRetry, accessibilityId: "watch.chat.retryEarlier") {
                    store.loadEarlierMessages(for: cascadeId, isRetry: true)
                }
            } else if !store.canReachPhone {
                Text(PocketIonWords.earlierNeedIPhone(language))
                    .watchFont(.glance, weight: .semibold)
                    .watchBoardLines(.glance)
                    .foregroundStyle(WatchTheme.soft)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                    .accessibilityIdentifier("watch.chat.earlierNeedsPhone")
            } else if load == .loading {
                WatchTurningRing()
                    .accessibilityElement()
                    .accessibilityLabel(PocketIonWords.gettingEarlier(language))
                    .accessibilityIdentifier("watch.chat.loadingEarlier")
                    .transition(.opacity)
            }
        }
        // Words are higher than the ring and must not shrink to its size.
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: .infinity)
        .frame(height: WatchChatMetrics.ring)
        .animation(WatchMotion.fade, value: load)
        .padding(.bottom, Self.gapBelow)
    }
}

/// Something came while you read further up.
private struct WatchNewMessagesPill: View {
    private static let height: CGFloat = 32
    private static let edge: CGFloat = 14
    private static let arrow: CGFloat = 12
    private static let gap: CGFloat = 6
    private static let fill = Color(red: 44 / 255, green: 45 / 255, blue: 50 / 255).opacity(0.96)

    let count: Int
    let action: () -> Void

    @Environment(\.watchLanguage) private var language

    var body: some View {
        Button(action: action) {
            HStack(spacing: Self.gap) {
                Text(words)
                    .watchFont(.glance, weight: .semibold)
                    .lineLimit(1)
                Image(systemName: "arrow.down")
                    .font(.system(size: Self.arrow, weight: .semibold))
                    .accessibilityHidden(true)
            }
            .foregroundStyle(WatchTheme.ink)
            .padding(.horizontal, Self.edge)
            .frame(height: Self.height)
            .background(Self.fill, in: .capsule)
            .overlay { Capsule().strokeBorder(Color.white.opacity(0.14), lineWidth: 1) }
            .watchTouchHeight(Self.height)
        }
        .buttonStyle(WatchTactileButtonStyle())
        .padding(.bottom, Self.edge)
        .accessibilityLabel(words)
        .accessibilityIdentifier("watch.chat.newMessages")
    }

    /// Nobody counts what the Watch let go of, but something is there.
    private var words: String {
        count > 0 ? PocketIonWords.newMessages(count, language) : PocketIonConversationState.unread.word(language) ?? ""
    }
}
