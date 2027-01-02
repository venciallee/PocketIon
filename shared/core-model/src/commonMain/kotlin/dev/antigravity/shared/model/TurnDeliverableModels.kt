package dev.antigravity.shared.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Category of a deliverable card under a finished turn (`v2-ds-turn-cards`).
 */
public enum class TurnDeliverableKind {
    DOCUMENT,
    PAGE,
    LINK,
}

/**
 * Glyph shown in the leading 24x24 slot of a turn deliverable card (`v2-ds-turn-cards`).
 */
public enum class TurnDeliverableGlyph {
    DOCUMENT,
    GLOBE,
    PR_OPEN,
    PR_MERGED,
    PR_DRAFT,
    PR_CLOSED,
    PR_UNKNOWN,
}

/**
 * Plan-specific action state for a turn deliverable card (`v2-ds-turn-cards`).
 */
public enum class TurnPlanActionState {
    /** Regular document, page, link, or older/settled plan: single-button card showing `Open`. */
    NONE,

    /** Newest plan with `requestFeedback` and nothing said after it (online): solid `Proceed`. */
    WAITING_PROCEED,

    /** `Proceed` tapped and request is in flight: working ring in solid button, double-taps ignored. */
    PROCEEDING,

    /** Plan was proceeded: `v<N> · Proceeded` + `Open`. */
    PROCEEDED,

    /** Waiting plan while computer is known offline: `<Computer> is offline` + `Open`. */
    OFFLINE_OPEN,
}

/**
 * One resolved deliverable card rendered between a completed turn's answer and its footer actions
 * (above any Changed Files card).
 */
public data class TurnDeliverableCard(
    public val id: String,
    public val kind: TurnDeliverableKind,
    public val glyph: TurnDeliverableGlyph,
    public val title: String,
    public val secondLine: SheetRowLine,
    /** True when the second line is a file path that should truncate in the middle. */
    public val isPathSecondLine: Boolean,
    /** Normalized artifact path for DOCUMENT / PAGE / URL_BOOKMARK cards; null for prose-extracted PRs. */
    public val artifactPath: String?,
    /** Destination URL for LINK cards; null for DOCUMENT / PAGE cards. */
    public val url: String?,
    public val artifactKind: ArtifactKind?,
    public val planState: TurnPlanActionState,
    /** True for implementation plan documents that open the Plan Review page. */
    public val opensPlanReview: Boolean,
    /** Button text (`Open` or `Proceed`). */
    public val actionLabel: String,
    /** True only when tapping the card body does something different from tapping the button (waiting plan). */
    public val showsTitleChevron: Boolean,
    /** Full spoken label for the card button (or left card region on a waiting plan). */
    public val accessibilityLabel: String,
    /** Spoken label for the trailing Proceed button (non-null only when `planState` is WAITING_PROCEED or PROCEEDING). */
    public val proceedAccessibilityLabel: String?,
    /** Associated pull request metadata when this card represents a GitHub pull request. */
    public val pullRequest: GitHubPullRequestInfo? = null,
) {
    public val isWaitingPlan: Boolean
        get() = planState == TurnPlanActionState.WAITING_PROCEED ||
            planState == TurnPlanActionState.PROCEEDING ||
            planState == TurnPlanActionState.OFFLINE_OPEN

    public val hasSolidProceedButton: Boolean
        get() = planState == TurnPlanActionState.WAITING_PROCEED || planState == TurnPlanActionState.PROCEEDING

    public val isProceeding: Boolean
        get() = planState == TurnPlanActionState.PROCEEDING
}

/**
 * All deliverable cards anchored under a single assistant reply step.
 */
public data class TurnDeliverablesSlot(
    public val anchorStepId: String,
    public val anchorStepIndex: Int,
    public val visibleCards: List<TurnDeliverableCard>,
    public val overflowCount: Int,
    public val allCards: List<TurnDeliverableCard>,
) {
    public val isEmpty: Boolean get() = visibleCards.isEmpty() && overflowCount <= 0
}

/**
 * Pure, zero-network resolver computing which deliverable cards stand under each completed turn
 * (`prompts/turn-cards.md`, `v2-ds-turn-cards`). 1:1 parity with Swift `TurnDeliverableResolver`.
 */
public object TurnDeliverableResolver {

    private val jsonParser = Json { ignoreUnknownKeys = true; isLenient = true }
    private val agentEmbedSrcRegex = Regex(
        pattern = """<agent-embed\b[^>]*\bsrc\s*=\s*(?:"([^"]+)"|'([^']+)'|([^\s>]+))""",
        option = RegexOption.IGNORE_CASE,
    )
    private val githubPrUrlRegex = Regex(
        pattern = """https?://(?:www\.)?github\.com/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)/pull/(\d+)(?:[/?#][^\s)\]>\"']*)?""",
        option = RegexOption.IGNORE_CASE,
    )
    private val markdownLinkRegex = Regex(
        pattern = """\[([^\]\n]+)\]\((https?://(?:www\.)?github\.com/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)/pull/(\d+)(?:[/?#][^\s)\]>\"']*)?)\)""",
        option = RegexOption.IGNORE_CASE,
    )

    /**
     * Resolves deliverable card slots anchored by assistant step id across [steps].
     *
     * Rules:
     * - Zero network requests: derives solely from `codeAction.isArtifactFile`, `referencedFiles`
     *   (artifact paths only), PR links found in the turn, merged with [remoteArtifacts] via
     *   [ArtifactSnapshot.mergeUserVisible].
     * - Excludes non-user-visible artifacts, pictures, videos, audio, `TASK_LIST`, regular project
     *   files, and anything already rendered in the turn's answer via `<agent-embed>`.
     * - Deduplicates same path / canonical PR within a turn (newest version wins).
     * - Orders: waiting plans -> documents -> pages -> links (preserving creation order within each).
     * - Caps visible cards at [UeSpec.Limit.CARDS] (3) with remaining count in [TurnDeliverablesSlot.overflowCount];
     *   waiting plans are never pushed into overflow.
     */
    public fun resolve(
        steps: List<CascadeStep>,
        remoteArtifacts: List<ArtifactSnapshot>,
        overviewPullRequests: List<GitHubPullRequestInfo> = emptyList(),
        projectRoot: String? = null,
        isConversationRunning: Boolean = false,
        isReadOnly: Boolean = false,
        planCommentCount: Int = 0,
        proceedingPlanPaths: Set<String> = emptySet(),
        proceededPlanPaths: Set<String> = emptySet(),
        offlineComputerName: String? = null,
        language: AppLanguage = AppLanguage.ENGLISH,
    ): Map<String, TurnDeliverablesSlot> {
        if (isReadOnly || steps.isEmpty()) return emptyMap()

        val mergedArtifacts = ArtifactSnapshot.mergeUserVisible(remote = remoteArtifacts, steps = steps)
        val mergedByKey = LinkedHashMap<String, ArtifactSnapshot>(mergedArtifacts.size)
        for (snap in mergedArtifacts) {
            val key = normalizePathKey(snap.artifactPath)
            if (key.isNotEmpty()) mergedByKey[key] = snap
        }
        // Remote snapshot metadata (human title, summary) takes precedence over step-synthesized filename defaults.
        for (remoteSnap in remoteArtifacts) {
            if (!remoteSnap.isUserVisibleArtifact) continue
            val key = normalizePathKey(remoteSnap.artifactPath)
            val existing = mergedByKey[key] ?: continue
            val remoteTitle = remoteSnap.title.trim()
            val remoteTitleIsRawUrlFilename = remoteSnap.kind == ArtifactKind.URL_BOOKMARK &&
                remoteTitle.endsWith(".url.json", ignoreCase = true)
            val chosenTitle = when {
                remoteTitle.isEmpty() -> existing.title
                remoteTitleIsRawUrlFilename &&
                    existing.title.isNotBlank() &&
                    !existing.title.endsWith(".url.json", ignoreCase = true) -> existing.title
                else -> remoteTitle
            }
            mergedByKey[key] = existing.copy(
                title = chosenTitle,
                summary = remoteSnap.summary.ifBlank { existing.summary },
            )
        }
        val explicitlyHiddenKeys = HashSet<String>()
        for (snap in remoteArtifacts) {
            if (!snap.userFacing) {
                val key = normalizePathKey(snap.artifactPath)
                if (key.isNotEmpty() && key !in mergedByKey) explicitlyHiddenKeys.add(key)
            }
        }
        for (snap in ArtifactSnapshot.synthesizeFromSteps(steps)) {
            if (!snap.userFacing) {
                val key = normalizePathKey(snap.artifactPath)
                if (key.isNotEmpty() && key !in mergedByKey) explicitlyHiddenKeys.add(key)
            }
        }
        val overviewPrByKey = LinkedHashMap<String, GitHubPullRequestInfo>(overviewPullRequests.size)
        for (pr in overviewPullRequests) {
            val existing = overviewPrByKey[pr.canonicalKey]
            overviewPrByKey[pr.canonicalKey] = if (existing == null) {
                pr
            } else {
                mergePullRequestInfo(existing, pr)
            }
        }
        val normalizedProceeding = proceedingPlanPaths.map(::normalizePathKey).toSet()
        val normalizedProceeded = proceededPlanPaths.map(::normalizePathKey).toSet()

        // Partition confirmed steps into user-delimited turns.
        val turns = partitionTurns(steps)
        if (turns.isEmpty()) return emptyMap()

        // Find the newest artifact-backed plan across the whole conversation and whether anything
        // was said after its turn (a later user message or a later non-plan turn).
        val newestWaitingPlan = findNewestEligibleWaitingPlan(
            turns = turns,
            mergedByKey = mergedByKey,
            explicitlyHiddenKeys = explicitlyHiddenKeys,
            normalizedProceeded = normalizedProceeded,
        )

        val result = LinkedHashMap<String, TurnDeliverablesSlot>()
        val lastTurnIdx = turns.lastIndex

        for ((turnIdx, turnSteps) in turns.withIndex()) {
            val isLatestTurn = turnIdx == lastTurnIdx
            val agentSteps = turnSteps.filter { it.type != CortexStepType.USER_INPUT }
            if (agentSteps.isEmpty()) continue

            val hasNonWaitingActive = agentSteps.any { step ->
                step.type != CortexStepType.TASK_BOUNDARY &&
                    (step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING)
            }
            val hasWaitingPause = agentSteps.any { step ->
                step.status == CortexStepStatus.WAITING || step.isWaitingForUser || step.asksOnlyForReview
            }
            // A turn shows its cards once ended OR paused for user word (plan review or approval gate).
            val isEndedOrPaused = if (isLatestTurn) {
                (!isConversationRunning && !hasNonWaitingActive) || (hasWaitingPause && !hasNonWaitingActive)
            } else {
                true
            }
            if (!isEndedOrPaused) continue

            // Split a resumed turn at an earlier plan-review reply so the plan's cards stay where
            // they were when the agent goes on and new work appears under them.
            val phases = splitTurnPhases(agentSteps, mergedByKey)
            for ((phaseIdx, phaseSteps) in phases.withIndex()) {
                val isEarlierPhaseOfSameTurn = phaseIdx < phases.lastIndex
                val anchorStep = resolvePhaseAnchor(phaseSteps) ?: continue

                val embeddedTargets = extractEmbeddedTargets(phaseSteps)
                val rawCards = collectPhaseDeliverables(
                    phaseSteps = phaseSteps,
                    mergedByKey = mergedByKey,
                    explicitlyHiddenKeys = explicitlyHiddenKeys,
                    overviewPrByKey = overviewPrByKey,
                    embeddedTargets = embeddedTargets,
                    projectRoot = projectRoot,
                    planCommentCount = planCommentCount,
                    newestWaitingPlan = newestWaitingPlan,
                    turnIdx = turnIdx,
                    phaseAnchorStepIndex = anchorStep.stepIndex,
                    isEarlierPhaseOfSameTurn = isEarlierPhaseOfSameTurn,
                    normalizedProceeding = normalizedProceeding,
                    normalizedProceeded = normalizedProceeded,
                    offlineComputerName = offlineComputerName,
                    language = language,
                )
                if (rawCards.isEmpty()) continue

                val ordered = orderDeliverables(rawCards)
                val maxVisible = UeSpec.Limit.CARDS
                val waitingCount = ordered.count { it.isWaitingPlan }
                val keepCount = maxOf(maxVisible, waitingCount)
                val visible = ordered.take(keepCount)
                val overflow = (ordered.size - visible.size).coerceAtLeast(0)

                result[anchorStep.id] = TurnDeliverablesSlot(
                    anchorStepId = anchorStep.id,
                    anchorStepIndex = anchorStep.stepIndex,
                    visibleCards = visible,
                    overflowCount = overflow,
                    allCards = ordered,
                )
            }
        }
        return result
    }

    private data class WaitingPlanTarget(
        val pathKey: String,
        val turnIdx: Int,
        val anchorStepIndex: Int,
    )

    private fun partitionTurns(steps: List<CascadeStep>): List<List<CascadeStep>> {
        val turns = mutableListOf<List<CascadeStep>>()
        var current = mutableListOf<CascadeStep>()
        for (step in steps) {
            if (step.isQueuedInOutbox) continue
            if (step.type == CortexStepType.USER_INPUT) {
                if (current.isNotEmpty()) turns.add(current)
                current = mutableListOf(step)
            } else {
                current.add(step)
            }
        }
        if (current.isNotEmpty()) turns.add(current)
        return turns
    }

    /**
     * When a turn paused on a plan (`implementation_plan.md`) and later resumed with additional
     * steps after `Proceed`, keep the plan phase anchored at its own reply step so the plan card
     * stays in place while subsequent work appears below it.
     */
    private fun splitTurnPhases(
        agentSteps: List<CascadeStep>,
        mergedByKey: Map<String, ArtifactSnapshot>,
    ): List<List<CascadeStep>> {
        val splitIndices = mutableListOf<Int>()
        for (i in 0 until agentSteps.lastIndex) {
            val step = agentSteps[i]
            val isReplyStep = step.type == CortexStepType.PLANNER_RESPONSE || step.type == CortexStepType.NOTIFY_USER
            if (!isReplyStep) continue
            val refs = step.plannerResponse?.referencedFiles.orEmpty()
            val referencesPlan = refs.any { path ->
                val snap = mergedByKey[normalizePathKey(path)]
                (snap != null && snap.kind == ArtifactKind.IMPLEMENTATION_PLAN && snap.isUserVisibleArtifact) ||
                    isKnownArtifactPath(path) && ArtifactSnapshot.inferKindFromPath(path).first == ArtifactKind.IMPLEMENTATION_PLAN
            }
            if (!referencesPlan) continue
            // Only split if meaningful agent work or another reply follows after this step.
            val hasLaterWork = agentSteps.subList(i + 1, agentSteps.size).any { later ->
                later.type == CortexStepType.CODE_ACTION ||
                    later.type == CortexStepType.RUN_COMMAND ||
                    later.type == CortexStepType.PLANNER_RESPONSE ||
                    later.type == CortexStepType.NOTIFY_USER
            }
            if (hasLaterWork && !agentSteps.subList(i + 1, agentSteps.size).all { it.isWaitingForUser }) {
                splitIndices.add(i)
            }
        }
        if (splitIndices.isEmpty()) return listOf(agentSteps)
        val phases = mutableListOf<List<CascadeStep>>()
        var start = 0
        for (endIdx in splitIndices) {
            phases.add(agentSteps.subList(start, endIdx + 1))
            start = endIdx + 1
        }
        if (start < agentSteps.size) {
            phases.add(agentSteps.subList(start, agentSteps.size))
        }
        return phases
    }

    private fun resolvePhaseAnchor(phaseSteps: List<CascadeStep>): CascadeStep? {
        val lastProse = phaseSteps.lastOrNull { step ->
            (step.type == CortexStepType.PLANNER_RESPONSE || step.type == CortexStepType.NOTIFY_USER) &&
                !step.plannerResponse?.response.isNullOrBlank()
        }
        return lastProse ?: phaseSteps.lastOrNull { it.hasRenderableChatContent }
    }

    private fun findNewestEligibleWaitingPlan(
        turns: List<List<CascadeStep>>,
        mergedByKey: Map<String, ArtifactSnapshot>,
        explicitlyHiddenKeys: Set<String>,
        normalizedProceeded: Set<String>,
    ): WaitingPlanTarget? {
        // Only the latest turn can hold an active waiting plan ("nothing was said after it").
        val lastTurnIdx = turns.lastIndex
        val lastTurnAgentSteps = turns[lastTurnIdx].filter { it.type != CortexStepType.USER_INPUT }
        if (lastTurnAgentSteps.isEmpty()) return null
        val phases = splitTurnPhases(lastTurnAgentSteps, mergedByKey)
        val lastPhase = phases.last()
        val lastPhaseAnchor = resolvePhaseAnchor(lastPhase) ?: return null
        val hasReviewWaitStep = lastPhase.any { it.asksOnlyForReview }

        // Check artifacts touched or referenced in the final phase (latest first).
        val candidateKeys = collectArtifactKeysInSteps(lastPhase, mergedByKey, explicitlyHiddenKeys)
        for (key in candidateKeys.asReversed()) {
            val snap = mergedByKey[key] ?: continue
            if (!snap.isUserVisibleArtifact) continue
            if (snap.kind != ArtifactKind.IMPLEMENTATION_PLAN) continue
            if (key in normalizedProceeded) continue
            val isWaiting = snap.requestFeedback || (hasReviewWaitStep && isPlanFilename(snap.artifactPath))
            if (isWaiting) {
                return WaitingPlanTarget(
                    pathKey = key,
                    turnIdx = lastTurnIdx,
                    anchorStepIndex = lastPhaseAnchor.stepIndex,
                )
            }
        }
        return null
    }

    private fun collectArtifactKeysInSteps(
        phaseSteps: List<CascadeStep>,
        mergedByKey: Map<String, ArtifactSnapshot>,
        explicitlyHiddenKeys: Set<String>,
    ): List<String> {
        val ordered = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        fun addIfEligible(rawPath: String, fromCodeAction: Boolean) {
            val key = normalizePathKey(rawPath)
            if (key.isEmpty() || key in explicitlyHiddenKeys || ArtifactSnapshot.isInternalOrUploadedPath(rawPath)) return
            val snap = mergedByKey[key]
            val isArtifact = fromCodeAction || snap != null || isKnownArtifactPath(rawPath)
            if (!isArtifact) return
            if (snap != null && !snap.isUserVisibleArtifact) return
            if (seen.add(key)) ordered.add(key)
        }
        for (step in phaseSteps) {
            val ca = step.codeAction
            if (ca != null && (ca.isArtifactFile || ca.isUrlArtifact) && ca.hasResolvedFilePath) {
                addIfEligible(ca.targetFileUri, fromCodeAction = true)
            }
            val refs = step.plannerResponse?.referencedFiles.orEmpty()
            for (ref in refs) {
                addIfEligible(ref, fromCodeAction = false)
            }
        }
        return ordered
    }

    private fun collectPhaseDeliverables(
        phaseSteps: List<CascadeStep>,
        mergedByKey: Map<String, ArtifactSnapshot>,
        explicitlyHiddenKeys: Set<String>,
        overviewPrByKey: Map<String, GitHubPullRequestInfo>,
        embeddedTargets: Set<String>,
        projectRoot: String?,
        planCommentCount: Int,
        newestWaitingPlan: WaitingPlanTarget?,
        turnIdx: Int,
        phaseAnchorStepIndex: Int,
        isEarlierPhaseOfSameTurn: Boolean,
        normalizedProceeding: Set<String>,
        normalizedProceeded: Set<String>,
        offlineComputerName: String?,
        language: AppLanguage,
    ): List<TurnDeliverableCard> {
        val cards = mutableListOf<TurnDeliverableCard>()
        val seenPrKeys = mutableSetOf<String>()
        val seenUrls = mutableSetOf<String>()

        // 1. Artifact cards from `codeAction.isArtifactFile` / `.url.json` and artifact `referencedFiles`.
        val artifactKeys = collectArtifactKeysInSteps(phaseSteps, mergedByKey, explicitlyHiddenKeys)
        for (key in artifactKeys) {
            if (key in embeddedTargets) continue
            val snap = mergedByKey[key] ?: synthesizeFallbackArtifact(key, phaseSteps) ?: continue
            if (!snap.isUserVisibleArtifact) continue
            if (isExcludedArtifact(snap)) continue

            when (snap.kind) {
                ArtifactKind.URL_BOOKMARK -> {
                    val bookmark = parseUrlBookmark(snap)
                    val targetUrl = bookmark.url
                    if (targetUrl.isNotBlank() && normalizeUrlKey(targetUrl) in embeddedTargets) continue
                    val prInfo = targetUrl.takeIf { it.isNotBlank() }?.let { extractSinglePr(it, bookmark.title) }
                    if (prInfo != null) {
                        if (!seenPrKeys.add(prInfo.canonicalKey)) continue
                        val mergedPr = overviewPrByKey[prInfo.canonicalKey]?.let { mergePullRequestInfo(prInfo, it) } ?: prInfo
                        val knownTitle = bookmark.title.takeIf { !isGenericPrFallbackTitle(it, mergedPr) }
                            ?: mergedPr.title.takeIf { !isGenericPrFallbackTitle(it, mergedPr) }
                            ?: prInfo.title.takeIf { !isGenericPrFallbackTitle(it, mergedPr) }
                        val resolvedTitle = knownTitle ?: UeWords.pullRequest("#${mergedPr.number}", language)
                        cards.add(
                            buildPullRequestCard(
                                id = "pr:${mergedPr.canonicalKey}",
                                pr = mergedPr,
                                title = resolvedTitle,
                                hasKnownTitle = knownTitle != null,
                                host = extractUrlHost(targetUrl).ifBlank { "github.com" },
                                url = targetUrl,
                                artifactPath = snap.artifactPath,
                                language = language,
                            ),
                        )
                    } else if (targetUrl.isNotBlank()) {
                        val urlKey = normalizeUrlKey(targetUrl)
                        if (!seenUrls.add(urlKey)) continue
                        val host = extractUrlHost(targetUrl).ifBlank { targetUrl }
                        val title = bookmark.title.ifBlank { host }
                        cards.add(
                            buildGenericLinkCard(
                                id = "link:$urlKey",
                                title = title,
                                host = host,
                                url = targetUrl,
                                artifactPath = snap.artifactPath,
                                language = language,
                            ),
                        )
                    }
                }

                ArtifactKind.GENERATIVE_UI_HTML -> {
                    cards.add(
                        buildPageCard(
                            snap = snap,
                            projectRoot = projectRoot,
                            language = language,
                        ),
                    )
                }

                else -> {
                    val isNewestWaiting = newestWaitingPlan != null &&
                        newestWaitingPlan.pathKey == key &&
                        newestWaitingPlan.turnIdx == turnIdx &&
                        newestWaitingPlan.anchorStepIndex == phaseAnchorStepIndex
                    val isProceeding = isNewestWaiting && key in normalizedProceeding
                    val isProceededHere = key in normalizedProceeded ||
                        (isEarlierPhaseOfSameTurn && snap.kind == ArtifactKind.IMPLEMENTATION_PLAN && snap.requestFeedback)
                    val planState = when {
                        isProceeding -> TurnPlanActionState.PROCEEDING
                        isNewestWaiting && !offlineComputerName.isNullOrBlank() -> TurnPlanActionState.OFFLINE_OPEN
                        isNewestWaiting -> TurnPlanActionState.WAITING_PROCEED
                        isProceededHere && snap.kind == ArtifactKind.IMPLEMENTATION_PLAN -> TurnPlanActionState.PROCEEDED
                        else -> TurnPlanActionState.NONE
                    }
                    cards.add(
                        buildDocumentCard(
                            snap = snap,
                            planState = planState,
                            planCommentCount = planCommentCount,
                            offlineComputerName = offlineComputerName,
                            language = language,
                        ),
                    )
                }
            }
        }

        // 2. Pull requests found in this phase's prose or command outputs (deduped against `.url.json`).
        for (pr in extractPullRequestsInSteps(phaseSteps)) {
            if (!seenPrKeys.add(pr.canonicalKey)) continue
            val urlKey = normalizeUrlKey(pr.url)
            if (urlKey in embeddedTargets || !seenUrls.add(urlKey)) continue
            val mergedPr = overviewPrByKey[pr.canonicalKey]?.let { mergePullRequestInfo(pr, it) } ?: pr
            val knownTitle = mergedPr.title.takeIf { !isGenericPrFallbackTitle(it, mergedPr) }
                ?: pr.title.takeIf { !isGenericPrFallbackTitle(it, mergedPr) }
            val resolvedTitle = knownTitle ?: UeWords.pullRequest("#${mergedPr.number}", language)
            cards.add(
                buildPullRequestCard(
                    id = "pr:${mergedPr.canonicalKey}",
                    pr = mergedPr,
                    title = resolvedTitle,
                    hasKnownTitle = knownTitle != null,
                    host = extractUrlHost(mergedPr.url).ifBlank { "github.com" },
                    url = mergedPr.url,
                    artifactPath = null,
                    language = language,
                ),
            )
        }

        return cards
    }

    private fun orderDeliverables(cards: List<TurnDeliverableCard>): List<TurnDeliverableCard> {
        // Stable sort by priority bucket: waiting plans -> documents -> pages -> links.
        return cards.withIndex()
            .sortedWith(
                compareBy<IndexedValue<TurnDeliverableCard>>(
                    { bucketOrder(it.value) },
                    { it.index },
                ),
            )
            .map { it.value }
    }

    private fun bucketOrder(card: TurnDeliverableCard): Int = when {
        card.isWaitingPlan -> 0
        card.kind == TurnDeliverableKind.DOCUMENT -> 1
        card.kind == TurnDeliverableKind.PAGE -> 2
        else -> 3
    }

    private fun buildDocumentCard(
        snap: ArtifactSnapshot,
        planState: TurnPlanActionState,
        planCommentCount: Int,
        offlineComputerName: String?,
        language: AppLanguage,
    ): TurnDeliverableCard {
        val displayTitle = resolveDocumentTitle(snap, language)
        val opensPlanReview = snap.kind == ArtifactKind.IMPLEMENTATION_PLAN && isPlanArtifact(snap)
        val secondLine = when (planState) {
            TurnPlanActionState.OFFLINE_OPEN -> {
                val computer = offlineComputerName?.takeIf { it.isNotBlank() } ?: UeWords.thisComputer(language)
                SheetRowLine(UeWords.isOffline(computer, language))
            }
            TurnPlanActionState.WAITING_PROCEED, TurnPlanActionState.PROCEEDING -> {
                SheetRowLine(
                    listOf(
                        SheetRowLine.Part(UeWords.draft(language)),
                        SheetRowLine.Part(UeWords.needsReview(language), tone = SheetRowLine.Tone.NEEDS_YOU),
                    ),
                )
            }
            TurnPlanActionState.PROCEEDED -> {
                SheetRowLine(
                    listOf(
                        SheetRowLine.Part("v${maxOf(1, snap.version)}"),
                        SheetRowLine.Part(UeWords.proceeded(language)),
                    ),
                )
            }
            TurnPlanActionState.NONE -> {
                snap.copy(requestFeedback = false).rowLine(
                    commentCount = if (opensPlanReview) planCommentCount else 0,
                    language = language,
                )
            }
        }
        val hasSolidProceed = planState == TurnPlanActionState.WAITING_PROCEED || planState == TurnPlanActionState.PROCEEDING
        val actionLabel = if (hasSolidProceed) UeWords.proceed(language) else UeWords.open(language)
        val secondText = secondLine.text
        val a11y = if (secondText.isNotBlank()) "$displayTitle, $secondText" else displayTitle
        return TurnDeliverableCard(
            id = "doc:${normalizePathKey(snap.artifactPath)}",
            kind = TurnDeliverableKind.DOCUMENT,
            glyph = TurnDeliverableGlyph.DOCUMENT,
            title = displayTitle,
            secondLine = secondLine,
            isPathSecondLine = false,
            artifactPath = snap.artifactPath,
            url = null,
            artifactKind = snap.kind,
            planState = planState,
            opensPlanReview = opensPlanReview,
            actionLabel = actionLabel,
            showsTitleChevron = hasSolidProceed,
            accessibilityLabel = a11y,
            proceedAccessibilityLabel = if (hasSolidProceed) UeWords.proceed(language) else null,
        )
    }

    private fun buildPageCard(
        snap: ArtifactSnapshot,
        projectRoot: String?,
        language: AppLanguage,
    ): TurnDeliverableCard {
        val fileName = FilePatchDiff.cleanDisplayFilePath(snap.artifactPath).substringAfterLast('/')
        val rawTitle = snap.title.trim()
        val hasDistinctTitle = rawTitle.isNotEmpty() && !rawTitle.equals(fileName, ignoreCase = true)
        val title = if (hasDistinctTitle) rawTitle else fileName.ifBlank { UeWords.htmlPage(language) }
        val relativePath = TurnChangeFileSummary.relativeTurnChangePath(
            TurnChangeFileSummary.normalizeTurnChangeUri(snap.artifactPath),
            projectRoot,
        ).trimStart('/')
        val secondText = if (hasDistinctTitle && relativePath.isNotBlank()) {
            relativePath
        } else {
            UeWords.htmlPage(language)
        }
        val isPath = hasDistinctTitle && relativePath.isNotBlank()
        return TurnDeliverableCard(
            id = "page:${normalizePathKey(snap.artifactPath)}",
            kind = TurnDeliverableKind.PAGE,
            glyph = TurnDeliverableGlyph.GLOBE,
            title = title,
            secondLine = SheetRowLine(secondText),
            isPathSecondLine = isPath,
            artifactPath = snap.artifactPath,
            url = null,
            artifactKind = snap.kind,
            planState = TurnPlanActionState.NONE,
            opensPlanReview = false,
            actionLabel = UeWords.open(language),
            showsTitleChevron = false,
            accessibilityLabel = "$title, $secondText",
            proceedAccessibilityLabel = null,
        )
    }

    private fun buildPullRequestCard(
        id: String,
        pr: GitHubPullRequestInfo,
        title: String,
        hasKnownTitle: Boolean,
        host: String,
        url: String,
        artifactPath: String?,
        language: AppLanguage,
    ): TurnDeliverableCard {
        val state = pr.normalizedState
        val glyph = when (state) {
            "OPEN" -> TurnDeliverableGlyph.PR_OPEN
            "MERGED" -> TurnDeliverableGlyph.PR_MERGED
            "DRAFT" -> TurnDeliverableGlyph.PR_DRAFT
            "CLOSED" -> TurnDeliverableGlyph.PR_CLOSED
            else -> TurnDeliverableGlyph.PR_UNKNOWN
        }
        val statePart: SheetRowLine.Part? = when (state) {
            "OPEN" -> SheetRowLine.Part(UeWords.prOpen(language), tone = SheetRowLine.Tone.OPEN)
            "MERGED" -> SheetRowLine.Part(UeWords.prMerged(language), tone = SheetRowLine.Tone.MERGED)
            "DRAFT" -> SheetRowLine.Part(UeWords.draft(language), tone = SheetRowLine.Tone.SECONDARY)
            "CLOSED" -> SheetRowLine.Part(UeWords.prClosed(language), tone = SheetRowLine.Tone.FAILED)
            else -> null
        }
        val repoOrHost = pr.resolvedOwnerRepo.ifBlank { host }
        val locationText = if (hasKnownTitle) {
            "$repoOrHost #${pr.number}"
        } else {
            repoOrHost
        }
        val secondLine = SheetRowLine(
            listOfNotNull(
                statePart,
                SheetRowLine.Part(locationText, tone = SheetRowLine.Tone.QUIET),
            ),
        )
        val spokenState = statePart?.text?.let { word ->
            if (language == AppLanguage.ENGLISH) word.lowercase() else word
        }
        val a11yParts = if (hasKnownTitle) {
            listOfNotNull(
                title,
                language.t("pull request ${pr.number}", "拉取请求 ${pr.number}"),
                spokenState,
                repoOrHost,
            )
        } else {
            listOfNotNull(
                language.t("Pull request ${pr.number}", "拉取请求 ${pr.number}"),
                spokenState,
                repoOrHost,
            )
        }
        return TurnDeliverableCard(
            id = id,
            kind = TurnDeliverableKind.LINK,
            glyph = glyph,
            title = title,
            secondLine = secondLine,
            isPathSecondLine = false,
            artifactPath = artifactPath,
            url = url,
            artifactKind = if (artifactPath != null) ArtifactKind.URL_BOOKMARK else null,
            planState = TurnPlanActionState.NONE,
            opensPlanReview = false,
            actionLabel = UeWords.open(language),
            showsTitleChevron = false,
            accessibilityLabel = a11yParts.joinToString(", "),
            proceedAccessibilityLabel = null,
            pullRequest = pr,
        )
    }

    private fun mergePullRequestInfo(
        base: GitHubPullRequestInfo,
        incoming: GitHubPullRequestInfo,
    ): GitHubPullRequestInfo {
        val baseKnown = base.normalizedState != "UNKNOWN"
        val incomingKnown = incoming.normalizedState != "UNKNOWN"
        val chosenState = when {
            incomingKnown -> incoming.state
            baseKnown -> base.state
            else -> "UNKNOWN"
        }
        val chosenTitle = incoming.title.takeIf { !isGenericPrFallbackTitle(it, incoming) }
            ?: base.title.takeIf { !isGenericPrFallbackTitle(it, base) }
            ?: incoming.title.ifBlank { base.title }
        return base.copy(
            title = chosenTitle,
            state = chosenState,
            checksStatus = incoming.checksStatus.ifBlank { base.checksStatus },
            ownerRepo = incoming.ownerRepo.ifBlank { base.ownerRepo },
            additions = if (incoming.additions > 0) incoming.additions else base.additions,
            deletions = if (incoming.deletions > 0) incoming.deletions else base.deletions,
        )
    }

    private fun buildGenericLinkCard(
        id: String,
        title: String,
        host: String,
        url: String,
        artifactPath: String?,
        language: AppLanguage,
    ): TurnDeliverableCard {
        return TurnDeliverableCard(
            id = id,
            kind = TurnDeliverableKind.LINK,
            glyph = TurnDeliverableGlyph.GLOBE,
            title = title,
            secondLine = SheetRowLine(host),
            isPathSecondLine = false,
            artifactPath = artifactPath,
            url = url,
            artifactKind = if (artifactPath != null) ArtifactKind.URL_BOOKMARK else null,
            planState = TurnPlanActionState.NONE,
            opensPlanReview = false,
            actionLabel = UeWords.open(language),
            showsTitleChevron = false,
            accessibilityLabel = "$title, $host",
            proceedAccessibilityLabel = null,
        )
    }

    private fun resolveDocumentTitle(snap: ArtifactSnapshot, language: AppLanguage): String {
        val base = FilePatchDiff.cleanDisplayFilePath(snap.artifactPath).substringAfterLast('/')
        val baseLower = base.lowercase()
        val rawTitle = snap.title.trim()
        val isJustFileName = rawTitle.isEmpty() || rawTitle.equals(base, ignoreCase = true)
        return when {
            isJustFileName && baseLower == "implementation_plan.md" -> UeWords.implementationPlan(language)
            isJustFileName && baseLower == "walkthrough.md" -> UeWords.walkthroughFile(language)
            rawTitle.equals("Implementation Plan", ignoreCase = true) && baseLower == "implementation_plan.md" ->
                UeWords.implementationPlan(language)
            rawTitle.isNotEmpty() -> rawTitle
            else -> base.ifBlank { snap.artifactPath }
        }
    }

    private fun isExcludedArtifact(snap: ArtifactSnapshot): Boolean {
        if (snap.kind == ArtifactKind.IMAGE_ASSET ||
            snap.kind == ArtifactKind.VIDEO_ASSET ||
            snap.kind == ArtifactKind.TASK_LIST
        ) {
            return true
        }
        val category = ResolvedEmbedResource.fileCategory(snap.artifactPath)
        return category == EmbedFileCategory.IMAGE ||
            category == EmbedFileCategory.VIDEO ||
            category == EmbedFileCategory.AUDIO
    }

    private fun isPlanFilename(path: String): Boolean {
        val base = ResolvedEmbedResource.normalizePath(path).trimEnd('/').substringAfterLast('/').lowercase()
        return base == "implementation_plan.md" || (base.contains("plan") && (base.endsWith(".md") || base.endsWith(".markdown")))
    }

    private fun isPlanArtifact(snap: ArtifactSnapshot): Boolean =
        snap.requestFeedback || isPlanFilename(snap.artifactPath)

    private fun isKnownArtifactPath(path: String): Boolean {
        val normalized = normalizePathKey(path)
        if (normalized.isEmpty()) return false
        return normalized.contains("/brain/") ||
            normalized.contains("/.gemini/antigravity/brain/") ||
            normalized.contains("/artifacts/") ||
            normalized.endsWith(".url.json")
    }

    private fun synthesizeFallbackArtifact(pathKey: String, phaseSteps: List<CascadeStep>): ArtifactSnapshot? {
        val rawPath = phaseSteps.firstNotNullOfOrNull { step ->
            step.plannerResponse?.referencedFiles?.firstOrNull { normalizePathKey(it) == pathKey }
                ?: step.codeAction?.targetFileUri?.takeIf { normalizePathKey(it) == pathKey }
        } ?: return null
        if (ArtifactSnapshot.isInternalOrUploadedPath(rawPath)) return null
        val (kind, rawKindName) = ArtifactSnapshot.inferKindFromPath(rawPath)
        val base = ResolvedEmbedResource.normalizePath(rawPath).trimEnd('/').substringAfterLast('/')
        return ArtifactSnapshot(
            artifactPath = rawPath,
            title = base.ifBlank { rawPath },
            summary = "",
            kind = kind,
            content = "",
            requestFeedback = false,
            userFacing = true,
            version = 1,
            rawKindName = rawKindName,
        )
    }

    private data class UrlBookmarkData(val url: String, val title: String)

    private fun parseUrlBookmark(snap: ArtifactSnapshot): UrlBookmarkData {
        val cleanTitle = snap.title.removeSuffix(".url.json").trim()
        val parsed = UrlArtifactBookmark.parse(
            content = snap.content,
            artifactPath = snap.artifactPath,
            fallbackTitleOverride = cleanTitle,
        )
        if (parsed != null) {
            return UrlBookmarkData(url = parsed.url, title = parsed.title.ifBlank { cleanTitle })
        }
        val fallbackUrl = snap.summary.trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }.orEmpty()
        return UrlBookmarkData(url = fallbackUrl, title = cleanTitle)
    }

    private fun extractEmbeddedTargets(phaseSteps: List<CascadeStep>): Set<String> {
        val targets = mutableSetOf<String>()
        for (step in phaseSteps) {
            val text = step.plannerResponse?.response.orEmpty()
            if (!text.contains("agent-embed", ignoreCase = true)) continue
            for (match in agentEmbedSrcRegex.findAll(text)) {
                val src = (match.groupValues[1].ifEmpty { match.groupValues[2].ifEmpty { match.groupValues[3] } }).trim()
                if (src.isEmpty()) continue
                if (src.startsWith("http://", ignoreCase = true) || src.startsWith("https://", ignoreCase = true)) {
                    targets.add(normalizeUrlKey(src))
                } else {
                    targets.add(normalizePathKey(src))
                }
            }
        }
        return targets
    }

    private fun extractPullRequestsInSteps(phaseSteps: List<CascadeStep>): List<GitHubPullRequestInfo> {
        val out = mutableListOf<GitHubPullRequestInfo>()
        val seen = mutableSetOf<String>()
        for (step in phaseSteps) {
            val sources = listOfNotNull(
                step.plannerResponse?.response?.takeIf { it.contains("github.com", ignoreCase = true) },
                step.runCommand?.outputPreview?.takeIf { it.contains("github.com", ignoreCase = true) },
            )
            for (text in sources) {
                for (m in markdownLinkRegex.findAll(text)) {
                    val label = m.groupValues[1].trim()
                    val url = cleanTrailingUrlPunctuation(m.groupValues[2])
                    val owner = m.groupValues[3]
                    val repo = m.groupValues[4]
                    val number = m.groupValues[5].toIntOrNull() ?: continue
                    val info = GitHubPullRequestInfo(
                        number = number,
                        title = label,
                        url = url,
                        state = "UNKNOWN",
                        checksStatus = "",
                        ownerRepo = "$owner/$repo",
                    )
                    if (seen.add(info.canonicalKey)) out.add(info)
                }
                for (m in githubPrUrlRegex.findAll(text)) {
                    val url = cleanTrailingUrlPunctuation(m.value)
                    val owner = m.groupValues[1]
                    val repo = m.groupValues[2]
                    val number = m.groupValues[3].toIntOrNull() ?: continue
                    val info = GitHubPullRequestInfo(
                        number = number,
                        title = "",
                        url = url,
                        state = "UNKNOWN",
                        checksStatus = "",
                        ownerRepo = "$owner/$repo",
                    )
                    if (seen.add(info.canonicalKey)) out.add(info)
                }
            }
        }
        return out
    }

    private fun extractSinglePr(url: String, title: String): GitHubPullRequestInfo? {
        val m = githubPrUrlRegex.matchEntire(url.trim()) ?: return null
        val number = m.groupValues[3].toIntOrNull() ?: return null
        return GitHubPullRequestInfo(
            number = number,
            title = title,
            url = url.trim(),
            state = "UNKNOWN",
            checksStatus = "",
            ownerRepo = "${m.groupValues[1]}/${m.groupValues[2]}",
        )
    }

    private fun isGenericPrFallbackTitle(title: String, pr: GitHubPullRequestInfo): Boolean {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return true
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) return true
        if (trimmed.equals("#${pr.number}", ignoreCase = true)) return true
        if (trimmed.equals("PR #${pr.number}", ignoreCase = true)) return true
        if (trimmed.equals("Pull request #${pr.number}", ignoreCase = true)) return true
        if (trimmed.equals("拉取请求 #${pr.number}", ignoreCase = true)) return true
        if (pr.resolvedOwnerRepo.isNotEmpty() && trimmed.equals("${pr.resolvedOwnerRepo}#${pr.number}", ignoreCase = true)) return true
        if (pr.resolvedOwnerRepo.isNotEmpty() && trimmed.equals("${pr.resolvedOwnerRepo} #${pr.number}", ignoreCase = true)) return true
        return false
    }

    private fun cleanTrailingUrlPunctuation(url: String): String =
        url.trim().trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '>')

    private fun extractUrlHost(url: String): String {
        val withoutScheme = url.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("HTTPS://")
            .removePrefix("HTTP://")
        val authority = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val hostPort = authority.substringAfterLast('@')
        return hostPort.substringBefore(':').removePrefix("www.").lowercase()
    }

    internal fun normalizePathKey(path: String): String {
        val normalized = if (path.contains(".url.json", ignoreCase = true)) {
            UrlArtifactBookmark.canonicalPath(path)
        } else {
            ResolvedEmbedResource.normalizePath(path)
        }
        return normalized.trim().lowercase()
    }

    private fun normalizeUrlKey(url: String): String =
        cleanTrailingUrlPunctuation(url).trim().trimEnd('/').lowercase()
}
