import Foundation

/// Immutable, precomputed chat timeline projection produced off the main actor.
public struct ChatDisplayItemsProjection: Sendable {
    public let cascadeId: String
    public let epoch: UInt64
    public let revision: UInt64
    public let canonicalSteps: [CascadeStep]
    public let displayItems: [CascadeDisplayItem]
    /// `displayItems` with finished turns folded into one line each (`foldInput`): what the chat timeline draws.
    public let foldedTimeline: FoldedTimeline
    public let harvestedEmbeds: [ResolvedEmbedResource]

    public init(
        cascadeId: String,
        epoch: UInt64,
        revision: UInt64,
        canonicalSteps: [CascadeStep],
        displayItems: [CascadeDisplayItem],
        foldInput: TurnFoldInput = .allFinished,
        harvestedEmbeds: [ResolvedEmbedResource]
    ) {
        self.cascadeId = cascadeId
        self.epoch = epoch
        self.revision = revision
        self.canonicalSteps = canonicalSteps
        self.displayItems = displayItems
        self.foldedTimeline = FoldedTimeline(source: displayItems, input: foldInput, preparesEnd: true)
        self.harvestedEmbeds = harvestedEmbeds
    }

    internal init(
        cascadeId: String,
        epoch: UInt64,
        revision: UInt64,
        canonicalSteps: [CascadeStep],
        displayItems: [CascadeDisplayItem],
        foldedTimeline: FoldedTimeline,
        harvestedEmbeds: [ResolvedEmbedResource]
    ) {
        self.cascadeId = cascadeId
        self.epoch = epoch
        self.revision = revision
        self.canonicalSteps = canonicalSteps
        self.displayItems = displayItems
        self.foldedTimeline = foldedTimeline
        self.harvestedEmbeds = harvestedEmbeds
    }
}

/// Immutable, precomputed conversation search projection produced off the main actor.
public struct ConversationSearchProjection: Sendable {
    public let query: String
    public let epoch: UInt64
    public let matches: [CascadeSummary]

    public init(query: String, epoch: UInt64, matches: [CascadeSummary]) {
        self.query = query
        self.epoch = epoch
        self.matches = matches
    }
}

/// Dedicated background Swift `actor` that owns all CPU-intensive data projection work
/// (`canonicalizeSteps`, `buildDisplayItems`, `TurnFoldPolicy.fold`, embed resource extraction, and search filtering)
/// with monotonic `revision` and per-cascade `epoch` fencing so `@MainActor` only performs
/// O(1) snapshot swaps and UI rendering.
public actor SessionProjectionEngine {
    private var nextRevision: UInt64 = 0
    private var latestEpochByCascadeId: [String: UInt64] = [:]
    private var latestSearchEpoch: UInt64 = 0
    private var lastProjection: ChatDisplayItemsProjection?

    public init() {}

    /// Advances and returns the latest epoch for `cascadeId` (used on switch/refresh to fence stale results).
    public func advanceEpoch(for cascadeId: String) -> UInt64 {
        let next = (latestEpochByCascadeId[cascadeId] ?? 0) &+ 1
        latestEpochByCascadeId[cascadeId] = next
        return next
    }

    /// Computes canonicalized steps, grouped `CascadeDisplayItem`s, and harvested embed resources
    /// entirely off `@MainActor`. Returns `nil` if a newer epoch has already superseded `epoch`.
    public func buildChatProjection(
        cascadeId: String,
        steps: [CascadeStep],
        epoch: UInt64? = nil,
        includeEmbedHarvest: Bool = true,
        foldInput: TurnFoldInput = .allFinished
    ) -> ChatDisplayItemsProjection? {
        let resolvedEpoch: UInt64
        if let epoch {
            if let current = latestEpochByCascadeId[cascadeId], epoch < current {
                return nil
            }
            latestEpochByCascadeId[cascadeId] = max(latestEpochByCascadeId[cascadeId] ?? 0, epoch)
            resolvedEpoch = epoch
        } else {
            resolvedEpoch = advanceEpoch(for: cascadeId)
        }

        if !includeEmbedHarvest,
           let fast = tryIncrementalTrailingReplyProjection(
               cascadeId: cascadeId,
               steps: steps,
               epoch: resolvedEpoch,
               foldInput: foldInput
           ) {
            if let current = latestEpochByCascadeId[cascadeId], resolvedEpoch < current {
                return nil
            }
            lastProjection = fast
            return fast
        }

        let canonical = CascadeStep.canonicalizeSteps(steps)
        let displayItems = CascadeDisplayItem.buildDisplayItems(from: canonical)
        let embeds = includeEmbedHarvest ? Self.extractEmbedResources(from: canonical) : []

        if let current = latestEpochByCascadeId[cascadeId], resolvedEpoch < current {
            return nil
        }

        // Pre-warm thread-safe Markdown AST cache off-main so scrolling upward through long
        // conversations hits warm AST blocks without cold-parsing on the Main Thread.
        // Live streaming updates (`includeEmbedHarvest == false`) only warm the recent tail so
        // older already-warmed steps do not contend on the parser cache lock on every chunk.
        AntigravityMarkdownParser.prewarmCache(for: canonical, maxSteps: includeEmbedHarvest ? 128 : 4)

        if let current = latestEpochByCascadeId[cascadeId], resolvedEpoch < current {
            return nil
        }

        nextRevision &+= 1
        let projection = ChatDisplayItemsProjection(
            cascadeId: cascadeId,
            epoch: resolvedEpoch,
            revision: nextRevision,
            canonicalSteps: canonical,
            displayItems: displayItems,
            foldInput: foldInput,
            harvestedEmbeds: embeds
        )
        lastProjection = projection
        return projection
    }

    /// Incremental fast path for live streaming deltas where only the trailing standalone reply grew
    /// in prose/thinking text. Skips full `canonicalizeSteps`, `buildDisplayItems`, double `TurnFoldPolicy.fold`,
    /// and 128-step Markdown prewarming, keeping projection latency sub-millisecond so chunks settle
    /// without piling up back-to-back UI commits.
    private func tryIncrementalTrailingReplyProjection(
        cascadeId: String,
        steps: [CascadeStep],
        epoch: UInt64,
        foldInput: TurnFoldInput
    ) -> ChatDisplayItemsProjection? {
        guard let previous = lastProjection,
              previous.cascadeId == cascadeId,
              !steps.isEmpty,
              steps.count == previous.canonicalSteps.count,
              let oldLast = previous.canonicalSteps.last,
              let newLast = steps.last,
              (newLast.type == .plannerResponse || newLast.type == .notifyUser),
              oldLast.stepIndex == newLast.stepIndex,
              oldLast.type == newLast.type,
              oldLast.status == newLast.status,
              oldLast.plannerResponse?.thinkingDurationSeconds == newLast.plannerResponse?.thinkingDurationSeconds,
              !(oldLast.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true),
              newLast.onlyAddsText(to: oldLast) else {
            return nil
        }
        if steps.count >= 2, previous.canonicalSteps[steps.count - 2].stepIndex >= newLast.stepIndex {
            return nil
        }
        guard steps.dropLast().elementsEqual(previous.canonicalSteps.dropLast()),
              let updatedFolded = previous.foldedTimeline.updatingTrailingSingleStep(
                  newLast,
                  previousSource: previous.displayItems,
                  input: foldInput
              ) else {
            return nil
        }
        if let prose = newLast.plannerResponse?.response, !prose.isEmpty {
            _ = AntigravityMarkdownParser.parse(prose)
        }
        var updatedCanonical = previous.canonicalSteps
        updatedCanonical[updatedCanonical.count - 1] = newLast
        nextRevision &+= 1
        return ChatDisplayItemsProjection(
            cascadeId: cascadeId,
            epoch: epoch,
            revision: nextRevision,
            canonicalSteps: updatedCanonical,
            displayItems: updatedFolded.source,
            foldedTimeline: updatedFolded,
            harvestedEmbeds: []
        )
    }

    /// `true` when `latest` holds the same steps as `earlier` and none of them changed, except that answers got longer.
    /// Compared here because a long conversation is too much for the main thread.
    public func isOnlyTextAdded(to earlier: [CascadeStep], in latest: [CascadeStep]) -> Bool {
        guard earlier.count == latest.count else { return false }
        return zip(latest, earlier).allSatisfy { $0.onlyAddsText(to: $1) }
    }

    /// Extracts `<agent-embed>` / file-view resources off the main thread.
    public nonisolated static func extractEmbedResources(from steps: [CascadeStep]) -> [ResolvedEmbedResource] {
        guard !steps.isEmpty else { return [] }
        var byPath: [String: ResolvedEmbedResource] = [:]
        var orderedPaths: [String] = []
        for step in steps {
            if let ca = step.codeAction, let content = ca.fileContent, !content.isEmpty {
                let norm = ResolvedEmbedResource.normalizePath(ca.targetFileUri)
                if byPath[norm]?.textContent != content {
                    if byPath[norm] == nil {
                        orderedPaths.append(norm)
                    }
                    byPath[norm] = ResolvedEmbedResource(
                        uri: ca.targetFileUri,
                        normalizedPath: norm,
                        mimeType: ResolvedEmbedResource.inferredMimeType(for: ca.targetFileUri),
                        textContent: content,
                        binaryData: Data(content.utf8),
                        source: .trajectoryStep
                    )
                }
            }
            if let vf = step.viewFile, let content = vf.fileContent, !content.isEmpty {
                let norm = ResolvedEmbedResource.normalizePath(vf.fileUri)
                if byPath[norm]?.textContent != content {
                    if byPath[norm] == nil {
                        orderedPaths.append(norm)
                    }
                    byPath[norm] = ResolvedEmbedResource(
                        uri: vf.fileUri,
                        normalizedPath: norm,
                        mimeType: ResolvedEmbedResource.inferredMimeType(for: vf.fileUri),
                        textContent: content,
                        binaryData: Data(content.utf8),
                        source: .trajectoryStep
                    )
                }
            }
        }
        return orderedPaths.compactMap { byPath[$0] }
    }

    /// Runs case-insensitive conversation search off `@MainActor` with monotonic epoch fencing.
    public func filterConversations(
        summaries: [CascadeSummary],
        displayTitlesById: [String: String],
        query: String,
        limit: Int = 100
    ) -> ConversationSearchProjection {
        latestSearchEpoch &+= 1
        let epoch = latestSearchEpoch
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            return ConversationSearchProjection(
                query: trimmed,
                epoch: epoch,
                matches: Array(summaries.prefix(min(limit, 12)))
            )
        }
        let q = trimmed.lowercased()
        var matches: [CascadeSummary] = []
        matches.reserveCapacity(min(summaries.count, limit))
        for summary in summaries {
            let title = displayTitlesById[summary.cascadeId] ?? summary.title
            if title.lowercased().contains(q)
                || summary.projectSlug.lowercased().contains(q)
                || summary.statusSubtitle.lowercased().contains(q)
                || summary.branchName.lowercased().contains(q)
                || (summary.lastMessagePreview?.lowercased().contains(q) ?? false) {
                matches.append(summary)
                if matches.count >= limit { break }
            }
        }
        return ConversationSearchProjection(query: trimmed, epoch: epoch, matches: matches)
    }

    /// Clears cached epochs (e.g. on sign-out / disconnect).
    public func reset() {
        latestEpochByCascadeId.removeAll()
        lastProjection = nil
        latestSearchEpoch &+= 1
    }
}
