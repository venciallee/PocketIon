import Foundation

/// Category of a deliverable card under a finished turn (`v2-ds-turn-cards`).
public enum TurnDeliverableKind: String, Hashable, Sendable {
    case document
    case page
    case link
}

/// Glyph shown in the leading 24x24 slot of a turn deliverable card (`v2-ds-turn-cards`).
public enum TurnDeliverableGlyph: String, Hashable, Sendable {
    case document
    case globe
    case prOpen
    case prMerged
    case prDraft
    case prClosed
    case prUnknown
}

/// Plan-specific action state for a turn deliverable card (`v2-ds-turn-cards`).
public enum TurnPlanActionState: String, Hashable, Sendable {
    case none
    case waitingProceed
    case proceeding
    case proceeded
    case offlineOpen
}

/// One resolved deliverable card rendered between a completed turn's answer and its footer actions
/// (above any Changed Files card). 1:1 parity with Kotlin `TurnDeliverableCard`.
public struct TurnDeliverableCard: Equatable, Sendable, Identifiable {
    public let id: String
    public let kind: TurnDeliverableKind
    public let glyph: TurnDeliverableGlyph
    public let title: String
    public let secondLine: SheetRowLine
    public let isPathSecondLine: Bool
    public let artifactPath: String?
    public let url: String?
    public let artifactKind: ArtifactKind?
    public let planState: TurnPlanActionState
    public let opensPlanReview: Bool
    public let actionLabel: String
    public let showsTitleChevron: Bool
    public let accessibilityLabel: String
    public let proceedAccessibilityLabel: String?
    public let pullRequest: GitHubPullRequestInfo?

    public var isWaitingPlan: Bool {
        planState == .waitingProceed || planState == .proceeding || planState == .offlineOpen
    }

    public var hasSolidProceedButton: Bool {
        planState == .waitingProceed || planState == .proceeding
    }

    public var isProceeding: Bool {
        planState == .proceeding
    }

    public init(
        id: String,
        kind: TurnDeliverableKind,
        glyph: TurnDeliverableGlyph,
        title: String,
        secondLine: SheetRowLine,
        isPathSecondLine: Bool,
        artifactPath: String?,
        url: String?,
        artifactKind: ArtifactKind?,
        planState: TurnPlanActionState,
        opensPlanReview: Bool,
        actionLabel: String,
        showsTitleChevron: Bool,
        accessibilityLabel: String,
        proceedAccessibilityLabel: String?,
        pullRequest: GitHubPullRequestInfo? = nil
    ) {
        self.id = id
        self.kind = kind
        self.glyph = glyph
        self.title = title
        self.secondLine = secondLine
        self.isPathSecondLine = isPathSecondLine
        self.artifactPath = artifactPath
        self.url = url
        self.artifactKind = artifactKind
        self.planState = planState
        self.opensPlanReview = opensPlanReview
        self.actionLabel = actionLabel
        self.showsTitleChevron = showsTitleChevron
        self.accessibilityLabel = accessibilityLabel
        self.proceedAccessibilityLabel = proceedAccessibilityLabel
        self.pullRequest = pullRequest
    }
}

/// All deliverable cards anchored under a single assistant reply step.
public struct TurnDeliverablesSlot: Equatable, Sendable {
    public let anchorStepId: String
    public let anchorStepIndex: Int
    public let visibleCards: [TurnDeliverableCard]
    public let overflowCount: Int
    public let allCards: [TurnDeliverableCard]

    public var isEmpty: Bool { visibleCards.isEmpty && overflowCount <= 0 }

    public init(
        anchorStepId: String,
        anchorStepIndex: Int,
        visibleCards: [TurnDeliverableCard],
        overflowCount: Int,
        allCards: [TurnDeliverableCard]
    ) {
        self.anchorStepId = anchorStepId
        self.anchorStepIndex = anchorStepIndex
        self.visibleCards = visibleCards
        self.overflowCount = overflowCount
        self.allCards = allCards
    }
}

/// Pure, zero-network resolver computing which deliverable cards stand under each completed turn
/// (`prompts/turn-cards.md`, `v2-ds-turn-cards`). 1:1 parity with Kotlin `TurnDeliverableResolver`.
public enum TurnDeliverableResolver {
    private struct WaitingPlanTarget {
        let pathKey: String
        let turnIdx: Int
        let anchorStepIndex: Int
    }

    private struct UrlBookmarkData {
        let url: String
        let title: String
    }

    private static let agentEmbedSrcRegex = try? NSRegularExpression(
        pattern: #"<agent-embed\b[^>]*\bsrc\s*=\s*(?:"([^"]+)"|'([^']+)'|([^\s>]+))"#,
        options: [.caseInsensitive]
    )

    private static let githubPrUrlRegex = try? NSRegularExpression(
        pattern: #"https?://(?:www\.)?github\.com/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)/pull/(\d+)(?:[/?#][^\s)\]>\"']*)?"#,
        options: [.caseInsensitive]
    )

    private static let markdownLinkRegex = try? NSRegularExpression(
        pattern: #"\[([^\]\n]+)\]\((https?://(?:www\.)?github\.com/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)/pull/(\d+)(?:[/?#][^\s)\]>\"']*)?)\)"#,
        options: [.caseInsensitive]
    )

    public static func resolve(
        steps: [CascadeStep],
        remoteArtifacts: [ArtifactSnapshot],
        overviewPullRequests: [GitHubPullRequestInfo] = [],
        projectRoot: String? = nil,
        isConversationRunning: Bool = false,
        isReadOnly: Bool = false,
        planCommentCount: Int = 0,
        proceedingPlanPaths: Set<String> = [],
        proceededPlanPaths: Set<String> = [],
        offlineComputerName: String? = nil,
        language: AppLanguage = .english
    ) -> [String: TurnDeliverablesSlot] {
        guard !isReadOnly, !steps.isEmpty else { return [:] }

        let mergedArtifacts = ArtifactSnapshot.mergeUserVisible(remote: remoteArtifacts, steps: steps)
        var mergedByKey: [String: ArtifactSnapshot] = [:]
        mergedByKey.reserveCapacity(mergedArtifacts.count)
        for snap in mergedArtifacts {
            let key = normalizePathKey(snap.artifactPath)
            if !key.isEmpty { mergedByKey[key] = snap }
        }
        // Remote snapshot metadata (human title, summary) takes precedence over step-synthesized filename defaults.
        for remoteSnap in remoteArtifacts where remoteSnap.isUserVisibleArtifact {
            let key = normalizePathKey(remoteSnap.artifactPath)
            guard var existing = mergedByKey[key] else { continue }
            let remoteTitle = remoteSnap.title.trimmingCharacters(in: .whitespacesAndNewlines)
            let remoteTitleIsRawUrlFilename = remoteSnap.kind == .urlBookmark
                && remoteTitle.lowercased().hasSuffix(".url.json")
            if !remoteTitle.isEmpty {
                let existingHasParsedTitle = !existing.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    && !existing.title.lowercased().hasSuffix(".url.json")
                if !(remoteTitleIsRawUrlFilename && existingHasParsedTitle) {
                    existing.title = remoteTitle
                }
            }
            if !remoteSnap.summary.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                existing.summary = remoteSnap.summary
            }
            mergedByKey[key] = existing
        }
        var explicitlyHiddenKeys: Set<String> = []
        for snap in remoteArtifacts where !snap.userFacing {
            let key = normalizePathKey(snap.artifactPath)
            if !key.isEmpty, mergedByKey[key] == nil {
                explicitlyHiddenKeys.insert(key)
            }
        }
        for snap in ArtifactSnapshot.synthesizeFromSteps(steps) where !snap.userFacing {
            let key = normalizePathKey(snap.artifactPath)
            if !key.isEmpty, mergedByKey[key] == nil {
                explicitlyHiddenKeys.insert(key)
            }
        }
        var overviewPrByKey: [String: GitHubPullRequestInfo] = [:]
        for pr in overviewPullRequests {
            if let existing = overviewPrByKey[pr.canonicalKey] {
                overviewPrByKey[pr.canonicalKey] = mergePullRequestInfo(existing, pr)
            } else {
                overviewPrByKey[pr.canonicalKey] = pr
            }
        }
        let normalizedProceeding = Set(proceedingPlanPaths.map(normalizePathKey))
        let normalizedProceeded = Set(proceededPlanPaths.map(normalizePathKey))

        let turns = partitionTurns(steps)
        guard !turns.isEmpty else { return [:] }

        let newestWaitingPlan = findNewestEligibleWaitingPlan(
            turns: turns,
            mergedByKey: mergedByKey,
            explicitlyHiddenKeys: explicitlyHiddenKeys,
            normalizedProceeded: normalizedProceeded
        )

        var result: [String: TurnDeliverablesSlot] = [:]
        let lastTurnIdx = turns.count - 1

        for (turnIdx, turnSteps) in turns.enumerated() {
            let isLatestTurn = turnIdx == lastTurnIdx
            let agentSteps = turnSteps.filter { $0.type != .userInput }
            guard !agentSteps.isEmpty else { continue }

            let hasNonWaitingActive = agentSteps.contains {
                $0.type != .taskBoundary && ($0.status == .inProgress || $0.status == .pending)
            }
            let hasWaitingPause = agentSteps.contains {
                $0.status == .waiting || $0.isWaitingForUser || $0.asksOnlyForReview
            }
            let isEndedOrPaused = isLatestTurn
                ? ((!isConversationRunning && !hasNonWaitingActive) || (hasWaitingPause && !hasNonWaitingActive))
                : true
            guard isEndedOrPaused else { continue }

            let phases = splitTurnPhases(agentSteps, mergedByKey: mergedByKey)
            for (phaseIdx, phaseSteps) in phases.enumerated() {
                let isEarlierPhaseOfSameTurn = phaseIdx < phases.count - 1
                guard let anchorStep = resolvePhaseAnchor(phaseSteps) else { continue }

                let embeddedTargets = extractEmbeddedTargets(phaseSteps)
                let rawCards = collectPhaseDeliverables(
                    phaseSteps: phaseSteps,
                    mergedByKey: mergedByKey,
                    explicitlyHiddenKeys: explicitlyHiddenKeys,
                    overviewPrByKey: overviewPrByKey,
                    embeddedTargets: embeddedTargets,
                    projectRoot: projectRoot,
                    planCommentCount: planCommentCount,
                    newestWaitingPlan: newestWaitingPlan,
                    turnIdx: turnIdx,
                    phaseAnchorStepIndex: anchorStep.stepIndex,
                    isEarlierPhaseOfSameTurn: isEarlierPhaseOfSameTurn,
                    normalizedProceeding: normalizedProceeding,
                    normalizedProceeded: normalizedProceeded,
                    offlineComputerName: offlineComputerName,
                    language: language
                )
                guard !rawCards.isEmpty else { continue }

                let ordered = orderDeliverables(rawCards)
                let maxVisible = PocketIonSpec.Limit.cards
                let waitingCount = ordered.filter(\.isWaitingPlan).count
                let keepCount = max(maxVisible, waitingCount)
                let visible = Array(ordered.prefix(keepCount))
                let overflow = max(0, ordered.count - visible.count)

                result[anchorStep.id] = TurnDeliverablesSlot(
                    anchorStepId: anchorStep.id,
                    anchorStepIndex: anchorStep.stepIndex,
                    visibleCards: visible,
                    overflowCount: overflow,
                    allCards: ordered
                )
            }
        }
        return result
    }

    private static func partitionTurns(_ steps: [CascadeStep]) -> [[CascadeStep]] {
        var turns: [[CascadeStep]] = []
        var current: [CascadeStep] = []
        for step in steps where !step.isQueuedInOutbox {
            if step.type == .userInput {
                if !current.isEmpty { turns.append(current) }
                current = [step]
            } else {
                current.append(step)
            }
        }
        if !current.isEmpty { turns.append(current) }
        return turns
    }

    private static func splitTurnPhases(
        _ agentSteps: [CascadeStep],
        mergedByKey: [String: ArtifactSnapshot]
    ) -> [[CascadeStep]] {
        guard agentSteps.count > 1 else { return [agentSteps] }
        var splitIndices: [Int] = []
        for i in 0..<(agentSteps.count - 1) {
            let step = agentSteps[i]
            guard step.type == .plannerResponse || step.type == .notifyUser else { continue }
            let refs = step.plannerResponse?.referencedFiles ?? []
            let referencesPlan = refs.contains { path in
                if let snap = mergedByKey[normalizePathKey(path)],
                   snap.kind == .implementationPlan,
                   snap.isUserVisibleArtifact {
                    return true
                }
                return isKnownArtifactPath(path) && ArtifactSnapshot.inferKind(rawKindStr: nil, path: path).kind == .implementationPlan
            }
            guard referencesPlan else { continue }
            let trailing = agentSteps[(i + 1)...]
            let hasLaterWork = trailing.contains {
                $0.type == .codeAction || $0.type == .runCommand || $0.type == .plannerResponse || $0.type == .notifyUser
            }
            if hasLaterWork && !trailing.allSatisfy(\.isWaitingForUser) {
                splitIndices.append(i)
            }
        }
        guard !splitIndices.isEmpty else { return [agentSteps] }
        var phases: [[CascadeStep]] = []
        var start = 0
        for endIdx in splitIndices {
            phases.append(Array(agentSteps[start...endIdx]))
            start = endIdx + 1
        }
        if start < agentSteps.count {
            phases.append(Array(agentSteps[start..<agentSteps.count]))
        }
        return phases
    }

    private static func resolvePhaseAnchor(_ phaseSteps: [CascadeStep]) -> CascadeStep? {
        let lastProse = phaseSteps.last { step in
            (step.type == .plannerResponse || step.type == .notifyUser)
                && !(step.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        }
        return lastProse ?? phaseSteps.last(where: { $0.hasRenderableChatContent })
    }

    private static func findNewestEligibleWaitingPlan(
        turns: [[CascadeStep]],
        mergedByKey: [String: ArtifactSnapshot],
        explicitlyHiddenKeys: Set<String>,
        normalizedProceeded: Set<String>
    ) -> WaitingPlanTarget? {
        let lastTurnIdx = turns.count - 1
        let lastTurnAgentSteps = turns[lastTurnIdx].filter { $0.type != .userInput }
        guard !lastTurnAgentSteps.isEmpty else { return nil }
        let phases = splitTurnPhases(lastTurnAgentSteps, mergedByKey: mergedByKey)
        guard let lastPhase = phases.last,
              let lastPhaseAnchor = resolvePhaseAnchor(lastPhase) else { return nil }
        let hasReviewWaitStep = lastPhase.contains(where: \.asksOnlyForReview)

        let candidateKeys = collectArtifactKeysInSteps(
            lastPhase,
            mergedByKey: mergedByKey,
            explicitlyHiddenKeys: explicitlyHiddenKeys
        )
        for key in candidateKeys.reversed() {
            guard let snap = mergedByKey[key],
                  snap.isUserVisibleArtifact,
                  snap.kind == .implementationPlan,
                  !normalizedProceeded.contains(key) else { continue }
            let isWaiting = snap.requestFeedback || (hasReviewWaitStep && isPlanFilename(snap.artifactPath))
            if isWaiting {
                return WaitingPlanTarget(
                    pathKey: key,
                    turnIdx: lastTurnIdx,
                    anchorStepIndex: lastPhaseAnchor.stepIndex
                )
            }
        }
        return nil
    }

    private static func collectArtifactKeysInSteps(
        _ phaseSteps: [CascadeStep],
        mergedByKey: [String: ArtifactSnapshot],
        explicitlyHiddenKeys: Set<String>
    ) -> [String] {
        var ordered: [String] = []
        var seen: Set<String> = []
        func addIfEligible(_ rawPath: String, fromCodeAction: Bool) {
            let key = normalizePathKey(rawPath)
            guard !key.isEmpty,
                  !explicitlyHiddenKeys.contains(key),
                  !ArtifactSnapshot.isInternalOrUploadedPath(rawPath) else { return }
            let snap = mergedByKey[key]
            let isArtifact = fromCodeAction || snap != nil || isKnownArtifactPath(rawPath)
            guard isArtifact else { return }
            if let snap, !snap.isUserVisibleArtifact { return }
            if seen.insert(key).inserted {
                ordered.append(key)
            }
        }
        for step in phaseSteps {
            if let ca = step.codeAction, (ca.isArtifactFile || ca.isUrlArtifact), ca.hasResolvedFilePath {
                addIfEligible(ca.targetFileUri, fromCodeAction: true)
            }
            for ref in step.plannerResponse?.referencedFiles ?? [] {
                addIfEligible(ref, fromCodeAction: false)
            }
        }
        return ordered
    }

    private static func collectPhaseDeliverables(
        phaseSteps: [CascadeStep],
        mergedByKey: [String: ArtifactSnapshot],
        explicitlyHiddenKeys: Set<String>,
        overviewPrByKey: [String: GitHubPullRequestInfo],
        embeddedTargets: Set<String>,
        projectRoot: String?,
        planCommentCount: Int,
        newestWaitingPlan: WaitingPlanTarget?,
        turnIdx: Int,
        phaseAnchorStepIndex: Int,
        isEarlierPhaseOfSameTurn: Bool,
        normalizedProceeding: Set<String>,
        normalizedProceeded: Set<String>,
        offlineComputerName: String?,
        language: AppLanguage
    ) -> [TurnDeliverableCard] {
        var cards: [TurnDeliverableCard] = []
        var seenPrKeys: Set<String> = []
        var seenUrls: Set<String> = []

        let artifactKeys = collectArtifactKeysInSteps(
            phaseSteps,
            mergedByKey: mergedByKey,
            explicitlyHiddenKeys: explicitlyHiddenKeys
        )
        for key in artifactKeys {
            guard !embeddedTargets.contains(key) else { continue }
            guard let snap = mergedByKey[key] ?? synthesizeFallbackArtifact(key: key, phaseSteps: phaseSteps),
                  snap.isUserVisibleArtifact,
                  !isExcludedArtifact(snap) else { continue }

            switch snap.kind {
            case .urlBookmark:
                let bookmark = parseUrlBookmark(snap)
                let targetUrl = bookmark.url
                if !targetUrl.isEmpty, embeddedTargets.contains(normalizeUrlKey(targetUrl)) { continue }
                if !targetUrl.isEmpty, let prInfo = extractSinglePr(url: targetUrl, title: bookmark.title) {
                    guard seenPrKeys.insert(prInfo.canonicalKey).inserted else { continue }
                    let mergedPr = overviewPrByKey[prInfo.canonicalKey].map { mergePullRequestInfo(prInfo, $0) } ?? prInfo
                    let knownTitle: String?
                    if !isGenericPrFallbackTitle(bookmark.title, pr: mergedPr) {
                        knownTitle = bookmark.title.trimmingCharacters(in: .whitespacesAndNewlines)
                    } else if !isGenericPrFallbackTitle(mergedPr.title, pr: mergedPr) {
                        knownTitle = mergedPr.title.trimmingCharacters(in: .whitespacesAndNewlines)
                    } else if !isGenericPrFallbackTitle(prInfo.title, pr: mergedPr) {
                        knownTitle = prInfo.title.trimmingCharacters(in: .whitespacesAndNewlines)
                    } else {
                        knownTitle = nil
                    }
                    let resolvedTitle = knownTitle ?? PocketIonWords.pullRequest("#\(mergedPr.number)", language)
                    cards.append(
                        buildPullRequestCard(
                            id: "pr:\(mergedPr.canonicalKey)",
                            pr: mergedPr,
                            title: resolvedTitle,
                            hasKnownTitle: knownTitle != nil,
                            host: extractUrlHost(targetUrl).isEmpty ? "github.com" : extractUrlHost(targetUrl),
                            url: targetUrl,
                            artifactPath: snap.artifactPath,
                            language: language
                        )
                    )
                } else if !targetUrl.isEmpty {
                    let urlKey = normalizeUrlKey(targetUrl)
                    guard seenUrls.insert(urlKey).inserted else { continue }
                    let host = extractUrlHost(targetUrl).isEmpty ? targetUrl : extractUrlHost(targetUrl)
                    let title = bookmark.title.isEmpty ? host : bookmark.title
                    cards.append(
                        buildGenericLinkCard(
                            id: "link:\(urlKey)",
                            title: title,
                            host: host,
                            url: targetUrl,
                            artifactPath: snap.artifactPath,
                            language: language
                        )
                    )
                }

            case .generativeUIHTML:
                cards.append(buildPageCard(snap: snap, projectRoot: projectRoot, language: language))

            default:
                let isNewestWaiting = newestWaitingPlan != nil
                    && newestWaitingPlan?.pathKey == key
                    && newestWaitingPlan?.turnIdx == turnIdx
                    && newestWaitingPlan?.anchorStepIndex == phaseAnchorStepIndex
                let isProceeding = isNewestWaiting && normalizedProceeding.contains(key)
                let isProceededHere = normalizedProceeded.contains(key)
                    || (isEarlierPhaseOfSameTurn && snap.kind == .implementationPlan && snap.requestFeedback)
                let hasOfflineComputer = !(offlineComputerName?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                let planState: TurnPlanActionState
                if isProceeding {
                    planState = .proceeding
                } else if isNewestWaiting && hasOfflineComputer {
                    planState = .offlineOpen
                } else if isNewestWaiting {
                    planState = .waitingProceed
                } else if isProceededHere && snap.kind == .implementationPlan {
                    planState = .proceeded
                } else {
                    planState = .none
                }
                cards.append(
                    buildDocumentCard(
                        snap: snap,
                        planState: planState,
                        planCommentCount: planCommentCount,
                        offlineComputerName: offlineComputerName,
                        language: language
                    )
                )
            }
        }

        for pr in extractPullRequestsInSteps(phaseSteps) {
            guard seenPrKeys.insert(pr.canonicalKey).inserted else { continue }
            let urlKey = normalizeUrlKey(pr.url)
            guard !embeddedTargets.contains(urlKey), seenUrls.insert(urlKey).inserted else { continue }
            let mergedPr = overviewPrByKey[pr.canonicalKey].map { mergePullRequestInfo(pr, $0) } ?? pr
            let knownTitle: String?
            if !isGenericPrFallbackTitle(mergedPr.title, pr: mergedPr) {
                knownTitle = mergedPr.title.trimmingCharacters(in: .whitespacesAndNewlines)
            } else if !isGenericPrFallbackTitle(pr.title, pr: mergedPr) {
                knownTitle = pr.title.trimmingCharacters(in: .whitespacesAndNewlines)
            } else {
                knownTitle = nil
            }
            let resolvedTitle = knownTitle ?? PocketIonWords.pullRequest("#\(mergedPr.number)", language)
            let host = extractUrlHost(mergedPr.url).isEmpty ? "github.com" : extractUrlHost(mergedPr.url)
            cards.append(
                buildPullRequestCard(
                    id: "pr:\(mergedPr.canonicalKey)",
                    pr: mergedPr,
                    title: resolvedTitle,
                    hasKnownTitle: knownTitle != nil,
                    host: host,
                    url: mergedPr.url,
                    artifactPath: nil,
                    language: language
                )
            )
        }

        return cards
    }

    private static func orderDeliverables(_ cards: [TurnDeliverableCard]) -> [TurnDeliverableCard] {
        cards.enumerated().sorted { lhs, rhs in
            let lb = bucketOrder(lhs.element)
            let rb = bucketOrder(rhs.element)
            if lb != rb { return lb < rb }
            return lhs.offset < rhs.offset
        }.map(\.element)
    }

    private static func bucketOrder(_ card: TurnDeliverableCard) -> Int {
        if card.isWaitingPlan { return 0 }
        switch card.kind {
        case .document: return 1
        case .page: return 2
        case .link: return 3
        }
    }

    private static func buildDocumentCard(
        snap: ArtifactSnapshot,
        planState: TurnPlanActionState,
        planCommentCount: Int,
        offlineComputerName: String?,
        language: AppLanguage
    ) -> TurnDeliverableCard {
        let displayTitle = resolveDocumentTitle(snap, language: language)
        let opensPlanReview = snap.kind == .implementationPlan && isPlanArtifact(snap)
        let secondLine: SheetRowLine
        switch planState {
        case .offlineOpen:
            let computer = (offlineComputerName?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false)
                ? offlineComputerName!
                : PocketIonWords.thisComputer(language)
            secondLine = SheetRowLine(PocketIonWords.isOffline(computer, language))
        case .waitingProceed, .proceeding:
            secondLine = SheetRowLine([
                SheetRowLine.Part(PocketIonWords.draft(language)),
                SheetRowLine.Part(PocketIonWords.needsReview(language), tone: .needsYou),
            ])
        case .proceeded:
            secondLine = SheetRowLine([
                SheetRowLine.Part("v\(max(1, snap.version))"),
                SheetRowLine.Part(PocketIonWords.proceeded(language)),
            ])
        case .none:
            var settled = snap
            settled.requestFeedback = false
            secondLine = settled.rowLine(commentCount: opensPlanReview ? planCommentCount : 0, language)
        }
        let hasSolidProceed = planState == .waitingProceed || planState == .proceeding
        let actionLabel = hasSolidProceed ? PocketIonWords.proceed(language) : PocketIonWords.open(language)
        let secondText = secondLine.text
        let a11y = secondText.isEmpty ? displayTitle : "\(displayTitle), \(secondText)"
        return TurnDeliverableCard(
            id: "doc:\(normalizePathKey(snap.artifactPath))",
            kind: .document,
            glyph: .document,
            title: displayTitle,
            secondLine: secondLine,
            isPathSecondLine: false,
            artifactPath: snap.artifactPath,
            url: nil,
            artifactKind: snap.kind,
            planState: planState,
            opensPlanReview: opensPlanReview,
            actionLabel: actionLabel,
            showsTitleChevron: hasSolidProceed,
            accessibilityLabel: a11y,
            proceedAccessibilityLabel: hasSolidProceed ? PocketIonWords.proceed(language) : nil
        )
    }

    private static func buildPageCard(
        snap: ArtifactSnapshot,
        projectRoot: String?,
        language: AppLanguage
    ) -> TurnDeliverableCard {
        let clean = FilePatchDiff.cleanDisplayFilePath(snap.artifactPath)
        let fileName = clean.split(separator: "/").last.map(String.init) ?? clean
        let rawTitle = snap.title.trimmingCharacters(in: .whitespacesAndNewlines)
        let hasDistinctTitle = !rawTitle.isEmpty && rawTitle.lowercased() != fileName.lowercased()
        let title = hasDistinctTitle ? rawTitle : (fileName.isEmpty ? PocketIonWords.htmlPage(language) : fileName)
        let relativePath = TurnChangeFileSummary.relativeTurnChangePath(
            TurnChangeFileSummary.normalizeTurnChangeUri(snap.artifactPath),
            projectRoot: projectRoot
        ).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let isPath = hasDistinctTitle && !relativePath.isEmpty
        let secondText = isPath ? relativePath : PocketIonWords.htmlPage(language)
        return TurnDeliverableCard(
            id: "page:\(normalizePathKey(snap.artifactPath))",
            kind: .page,
            glyph: .globe,
            title: title,
            secondLine: SheetRowLine(secondText),
            isPathSecondLine: isPath,
            artifactPath: snap.artifactPath,
            url: nil,
            artifactKind: snap.kind,
            planState: .none,
            opensPlanReview: false,
            actionLabel: PocketIonWords.open(language),
            showsTitleChevron: false,
            accessibilityLabel: "\(title), \(secondText)",
            proceedAccessibilityLabel: nil
        )
    }

    private static func buildPullRequestCard(
        id: String,
        pr: GitHubPullRequestInfo,
        title: String,
        hasKnownTitle: Bool,
        host: String,
        url: String,
        artifactPath: String?,
        language: AppLanguage
    ) -> TurnDeliverableCard {
        let glyph: TurnDeliverableGlyph
        let statePart: SheetRowLine.Part?
        switch pr.state {
        case .open:
            glyph = .prOpen
            statePart = SheetRowLine.Part(PocketIonWords.prOpen(language), tone: .open)
        case .merged:
            glyph = .prMerged
            statePart = SheetRowLine.Part(PocketIonWords.prMerged(language), tone: .merged)
        case .draft:
            glyph = .prDraft
            statePart = SheetRowLine.Part(PocketIonWords.draft(language), tone: .secondary)
        case .closed:
            glyph = .prClosed
            statePart = SheetRowLine.Part(PocketIonWords.prClosed(language), tone: .failed)
        case .unknown:
            glyph = .prUnknown
            statePart = nil
        }
        let repoOrHost = pr.ownerRepo.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? host
            : pr.ownerRepo.trimmingCharacters(in: .whitespacesAndNewlines)
        let locationText = hasKnownTitle ? "\(repoOrHost) #\(pr.number)" : repoOrHost
        var parts: [SheetRowLine.Part] = []
        if let statePart {
            parts.append(statePart)
        }
        parts.append(SheetRowLine.Part(locationText, tone: .quiet))
        let secondLine = SheetRowLine(parts)

        let spokenState: String? = statePart.map { part in
            language == .english ? part.text.lowercased() : part.text
        }
        let a11yParts: [String]
        if hasKnownTitle {
            a11yParts = [
                title,
                language.t("pull request \(pr.number)", "拉取请求 \(pr.number)"),
                spokenState,
                repoOrHost,
            ].compactMap { $0 }
        } else {
            a11yParts = [
                language.t("Pull request \(pr.number)", "拉取请求 \(pr.number)"),
                spokenState,
                repoOrHost,
            ].compactMap { $0 }
        }
        return TurnDeliverableCard(
            id: id,
            kind: .link,
            glyph: glyph,
            title: title,
            secondLine: secondLine,
            isPathSecondLine: false,
            artifactPath: artifactPath,
            url: url,
            artifactKind: artifactPath != nil ? .urlBookmark : nil,
            planState: .none,
            opensPlanReview: false,
            actionLabel: PocketIonWords.open(language),
            showsTitleChevron: false,
            accessibilityLabel: a11yParts.joined(separator: ", "),
            proceedAccessibilityLabel: nil,
            pullRequest: pr
        )
    }

    private static func mergePullRequestInfo(
        _ base: GitHubPullRequestInfo,
        _ incoming: GitHubPullRequestInfo
    ) -> GitHubPullRequestInfo {
        let chosenState: GitHubPullRequestInfo.PRState
        if incoming.state != .unknown {
            chosenState = incoming.state
        } else if base.state != .unknown {
            chosenState = base.state
        } else {
            chosenState = .unknown
        }
        let chosenTitle: String
        if !isGenericPrFallbackTitle(incoming.title, pr: incoming) {
            chosenTitle = incoming.title
        } else if !isGenericPrFallbackTitle(base.title, pr: base) {
            chosenTitle = base.title
        } else {
            chosenTitle = incoming.title.isEmpty ? base.title : incoming.title
        }
        return GitHubPullRequestInfo(
            ownerRepo: incoming.ownerRepo.isEmpty ? base.ownerRepo : incoming.ownerRepo,
            number: base.number,
            title: chosenTitle,
            state: chosenState,
            checksSummary: incoming.checksSummary.isEmpty ? base.checksSummary : incoming.checksSummary,
            url: base.url,
            additions: incoming.additions > 0 ? incoming.additions : base.additions,
            deletions: incoming.deletions > 0 ? incoming.deletions : base.deletions
        )
    }

    private static func buildGenericLinkCard(
        id: String,
        title: String,
        host: String,
        url: String,
        artifactPath: String?,
        language: AppLanguage
    ) -> TurnDeliverableCard {
        TurnDeliverableCard(
            id: id,
            kind: .link,
            glyph: .globe,
            title: title,
            secondLine: SheetRowLine(host),
            isPathSecondLine: false,
            artifactPath: artifactPath,
            url: url,
            artifactKind: artifactPath != nil ? .urlBookmark : nil,
            planState: .none,
            opensPlanReview: false,
            actionLabel: PocketIonWords.open(language),
            showsTitleChevron: false,
            accessibilityLabel: "\(title), \(host)",
            proceedAccessibilityLabel: nil
        )
    }

    private static func resolveDocumentTitle(_ snap: ArtifactSnapshot, language: AppLanguage) -> String {
        let clean = FilePatchDiff.cleanDisplayFilePath(snap.artifactPath)
        let base = clean.split(separator: "/").last.map(String.init) ?? clean
        let baseLower = base.lowercased()
        let rawTitle = snap.title.trimmingCharacters(in: .whitespacesAndNewlines)
        let isJustFileName = rawTitle.isEmpty || rawTitle.lowercased() == baseLower
        if isJustFileName && baseLower == "implementation_plan.md" {
            return PocketIonWords.implementationPlan(language)
        }
        if isJustFileName && baseLower == "walkthrough.md" {
            return PocketIonWords.walkthroughFile(language)
        }
        if rawTitle.lowercased() == "implementation plan" && baseLower == "implementation_plan.md" {
            return PocketIonWords.implementationPlan(language)
        }
        return rawTitle.isEmpty ? (base.isEmpty ? snap.artifactPath : base) : rawTitle
    }

    private static func isExcludedArtifact(_ snap: ArtifactSnapshot) -> Bool {
        if snap.kind == .imageAsset || snap.kind == .videoAsset || snap.kind == .taskList {
            return true
        }
        let category = ResolvedEmbedResource.fileCategory(for: snap.artifactPath)
        return category == .image || category == .video || category == .audio
    }

    private static func isPlanFilename(_ path: String) -> Bool {
        let normalized = ResolvedEmbedResource.normalizePath(path)
        let base = normalized.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            .split(separator: "/").last.map(String.init)?.lowercased() ?? ""
        return base == "implementation_plan.md"
            || (base.contains("plan") && (base.hasSuffix(".md") || base.hasSuffix(".markdown")))
    }

    private static func isPlanArtifact(_ snap: ArtifactSnapshot) -> Bool {
        snap.requestFeedback || isPlanFilename(snap.artifactPath)
    }

    private static func isKnownArtifactPath(_ path: String) -> Bool {
        let normalized = normalizePathKey(path)
        guard !normalized.isEmpty else { return false }
        return normalized.contains("/brain/")
            || normalized.contains("/.gemini/antigravity/brain/")
            || normalized.contains("/artifacts/")
            || normalized.hasSuffix(".url.json")
    }

    private static func synthesizeFallbackArtifact(key: String, phaseSteps: [CascadeStep]) -> ArtifactSnapshot? {
        var rawPath: String?
        for step in phaseSteps {
            if let ref = step.plannerResponse?.referencedFiles.first(where: { normalizePathKey($0) == key }) {
                rawPath = ref
                break
            }
            if let uri = step.codeAction?.targetFileUri, normalizePathKey(uri) == key {
                rawPath = uri
                break
            }
        }
        guard let rawPath, !ArtifactSnapshot.isInternalOrUploadedPath(rawPath) else { return nil }
        let inferred = ArtifactSnapshot.inferKind(rawKindStr: nil, path: rawPath)
        let base = ResolvedEmbedResource.normalizePath(rawPath)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            .split(separator: "/").last.map(String.init) ?? rawPath
        return ArtifactSnapshot(
            artifactPath: rawPath,
            title: base.isEmpty ? rawPath : base,
            summary: "",
            kind: inferred.kind,
            content: "",
            requestFeedback: false,
            userFacing: true,
            version: 1,
            rawKindName: inferred.rawKindName
        )
    }

    private static func parseUrlBookmark(_ snap: ArtifactSnapshot) -> UrlBookmarkData {
        let cleanTitle = snap.title.hasSuffix(".url.json")
            ? String(snap.title.dropLast(".url.json".count)).trimmingCharacters(in: .whitespacesAndNewlines)
            : snap.title.trimmingCharacters(in: .whitespacesAndNewlines)
        if let parsed = UrlArtifactBookmark.parse(
            content: snap.content,
            artifactPath: snap.artifactPath,
            fallbackTitleOverride: cleanTitle
        ) {
            return UrlBookmarkData(url: parsed.url, title: parsed.title.isEmpty ? cleanTitle : parsed.title)
        }
        let summaryTrimmed = snap.summary.trimmingCharacters(in: .whitespacesAndNewlines)
        let fallbackUrl = (summaryTrimmed.hasPrefix("http://") || summaryTrimmed.hasPrefix("https://")) ? summaryTrimmed : ""
        return UrlBookmarkData(url: fallbackUrl, title: cleanTitle)
    }

    private static func extractEmbeddedTargets(_ phaseSteps: [CascadeStep]) -> Set<String> {
        var targets: Set<String> = []
        guard let regex = agentEmbedSrcRegex else { return targets }
        for step in phaseSteps {
            let text = step.plannerResponse?.response ?? ""
            guard text.localizedCaseInsensitiveContains("agent-embed") else { continue }
            let ns = text as NSString
            let matches = regex.matches(in: text, range: NSRange(location: 0, length: ns.length))
            for m in matches {
                var src = ""
                for groupIdx in 1...3 {
                    let r = m.range(at: groupIdx)
                    if r.location != NSNotFound, r.length > 0 {
                        src = ns.substring(with: r).trimmingCharacters(in: .whitespacesAndNewlines)
                        break
                    }
                }
                guard !src.isEmpty else { continue }
                let lower = src.lowercased()
                if lower.hasPrefix("http://") || lower.hasPrefix("https://") {
                    targets.insert(normalizeUrlKey(src))
                } else {
                    targets.insert(normalizePathKey(src))
                }
            }
        }
        return targets
    }

    private static func extractPullRequestsInSteps(_ phaseSteps: [CascadeStep]) -> [GitHubPullRequestInfo] {
        var out: [GitHubPullRequestInfo] = []
        var seen: Set<String> = []
        for step in phaseSteps {
            var sources: [String] = []
            if let prose = step.plannerResponse?.response, prose.localizedCaseInsensitiveContains("github.com") {
                sources.append(prose)
            }
            if let preview = step.runCommand?.outputPreview, preview.localizedCaseInsensitiveContains("github.com") {
                sources.append(preview)
            }
            for text in sources {
                let ns = text as NSString
                let fullRange = NSRange(location: 0, length: ns.length)
                if let mdRegex = markdownLinkRegex {
                    for m in mdRegex.matches(in: text, range: fullRange) {
                        let label = ns.substring(with: m.range(at: 1)).trimmingCharacters(in: .whitespacesAndNewlines)
                        let url = cleanTrailingUrlPunctuation(ns.substring(with: m.range(at: 2)))
                        let owner = ns.substring(with: m.range(at: 3))
                        let repo = ns.substring(with: m.range(at: 4))
                        guard let number = Int(ns.substring(with: m.range(at: 5))) else { continue }
                        let info = GitHubPullRequestInfo(
                            ownerRepo: "\(owner)/\(repo)",
                            number: number,
                            title: label,
                            state: .unknown,
                            checksSummary: "",
                            url: url,
                            additions: 0,
                            deletions: 0
                        )
                        if seen.insert(info.canonicalKey).inserted { out.append(info) }
                    }
                }
                if let urlRegex = githubPrUrlRegex {
                    for m in urlRegex.matches(in: text, range: fullRange) {
                        let url = cleanTrailingUrlPunctuation(ns.substring(with: m.range))
                        let owner = ns.substring(with: m.range(at: 1))
                        let repo = ns.substring(with: m.range(at: 2))
                        guard let number = Int(ns.substring(with: m.range(at: 3))) else { continue }
                        let info = GitHubPullRequestInfo(
                            ownerRepo: "\(owner)/\(repo)",
                            number: number,
                            title: "",
                            state: .unknown,
                            checksSummary: "",
                            url: url,
                            additions: 0,
                            deletions: 0
                        )
                        if seen.insert(info.canonicalKey).inserted { out.append(info) }
                    }
                }
            }
        }
        return out
    }

    private static func extractSinglePr(url: String, title: String) -> GitHubPullRequestInfo? {
        let trimmed = url.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let regex = githubPrUrlRegex else { return nil }
        let ns = trimmed as NSString
        guard let m = regex.firstMatch(in: trimmed, range: NSRange(location: 0, length: ns.length)),
              m.range.location == 0,
              m.range.length == ns.length,
              let number = Int(ns.substring(with: m.range(at: 3))) else { return nil }
        let owner = ns.substring(with: m.range(at: 1))
        let repo = ns.substring(with: m.range(at: 2))
        return GitHubPullRequestInfo(
            ownerRepo: "\(owner)/\(repo)",
            number: number,
            title: title,
            state: .unknown,
            checksSummary: "",
            url: trimmed,
            additions: 0,
            deletions: 0
        )
    }

    private static func isGenericPrFallbackTitle(_ title: String, pr: GitHubPullRequestInfo) -> Bool {
        let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return true }
        let lower = trimmed.lowercased()
        if lower.hasPrefix("http://") || lower.hasPrefix("https://") { return true }
        if lower == "#\(pr.number)" || lower == "pr #\(pr.number)" { return true }
        if lower == "pull request #\(pr.number)" || trimmed == "拉取请求 #\(pr.number)" { return true }
        if !pr.ownerRepo.isEmpty && (lower == "\(pr.ownerRepo.lowercased())#\(pr.number)" || lower == "\(pr.ownerRepo.lowercased()) #\(pr.number)") { return true }
        return false
    }

    private static func cleanTrailingUrlPunctuation(_ url: String) -> String {
        url.trimmingCharacters(in: .whitespacesAndNewlines)
            .trimmingCharacters(in: CharacterSet(charactersIn: ".,;:!?)]>"))
    }

    private static func extractUrlHost(_ url: String) -> String {
        if let host = URL(string: url.trimmingCharacters(in: .whitespacesAndNewlines))?.host?.lowercased() {
            return host.hasPrefix("www.") ? String(host.dropFirst(4)) : host
        }
        return ""
    }

    public static func normalizePathKey(_ path: String) -> String {
        let normalized = path.localizedCaseInsensitiveContains(".url.json")
            ? UrlArtifactBookmark.canonicalPath(path)
            : ResolvedEmbedResource.normalizePath(path)
        return normalized
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
    }

    private static func normalizeUrlKey(_ url: String) -> String {
        cleanTrailingUrlPunctuation(url)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            .lowercased()
    }
}
