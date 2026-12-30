package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.DiffCompareMode
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.TurnChangesSummary
import dev.antigravity.shared.model.TurnDiffReviewScope
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.HostCapability
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Scope-isolated lookup key for a turn's lightweight summary or full turn diff.
 */
public data class TurnChangesKey(
    public val scopeKey: String,
    public val cascadeId: String,
    public val stepIndex: Int,
)

/**
 * Cached outcome of `GetTurnDiff(stats_only = true)` for one ended turn.
 */
public sealed interface TurnChangesEntry {
    /** Successfully loaded summary (may have empty [TurnChangesSummary.files], which is cached too). */
    public data class Loaded(public val summary: TurnChangesSummary) : TurnChangesEntry

    /** Failed once; eligible for a single retry on reconnect or conversation reopen (never loops). */
    public data class Failed(public val retriedOnce: Boolean = false) : TurnChangesEntry
}

/**
 * Isolated full-content diff state for a single turn opened in `TurnDiffReviewScreen`.
 * Never shared with or written into [ReviewAndVcsState.diffs].
 */
public data class ScopedTurnDiffState(
    public val diffs: List<FilePatchDiff> = emptyList(),
    public val isLoading: Boolean = false,
    public val loadedFullTurn: Boolean = false,
    public val failure: DiffLoadFailure? = null,
)

/**
 * Immutable snapshot observed by the chat timeline and turn-scoped review screen.
 */
public data class TurnChangesState(
    public val summaries: Map<TurnChangesKey, TurnChangesEntry> = emptyMap(),
    public val turnDiffs: Map<TurnChangesKey, ScopedTurnDiffState> = emptyMap(),
    /** Turn keys currently expanded in place in the open conversation. */
    public val expandedKeys: Set<TurnChangesKey> = emptySet(),
    /**
     * Inline offline notice shown under a card ONLY after the user tapped Review or a file
     * while the computer was known offline and no diff was cached in memory.
     * Value is the computer display name (e.g., `"MacBook Pro"`).
     */
    public val offlineNoticeComputerByKey: Map<TurnChangesKey, String> = emptyMap(),
    /** Active turn scope when the review page was opened from a turn's Changed Files card. */
    public val activeReviewScope: TurnDiffReviewScope? = null,
) {
    public fun summaryFor(scopeKey: String, cascadeId: String, stepIndex: Int): TurnChangesSummary? =
        (summaries[TurnChangesKey(scopeKey, cascadeId, stepIndex)] as? TurnChangesEntry.Loaded)?.summary

    public fun diffStateFor(scopeKey: String, cascadeId: String, stepIndex: Int): ScopedTurnDiffState =
        turnDiffs[TurnChangesKey(scopeKey, cascadeId, stepIndex)] ?: ScopedTurnDiffState()

    public fun hasCachedFullDiff(scopeKey: String, cascadeId: String, stepIndex: Int): Boolean {
        val state = turnDiffs[TurnChangesKey(scopeKey, cascadeId, stepIndex)] ?: return false
        return state.diffs.isNotEmpty()
    }
}

/**
 * Dedicated, bounded, scope-isolated store for per-turn Changed Files cards and turn-scoped
 * diff review.
 *
 * Hard invariants:
 * - Never writes into [ReviewAndVcsStore] (`diffs` stays strictly conversation-wide).
 * - Never synthesizes guesses from steps (`FilePatchDiff.synthesizeFromSteps`).
 * - Fetches `GetTurnDiff(stats_only = true)` one turn at a time with in-flight deduplication.
 * - Caches empty summaries so turns with only artifacts / zero file diffs are never re-queried.
 * - Retries failed turns at most once on reconnect or conversation reopen (never loops).
 */
public class TurnChangesStore(
    private val language: () -> AppLanguage = { AppLanguage.ENGLISH },
    private val computerName: (cascadeId: String) -> String? = { null },
) {
    private val _state = MutableStateFlow(TurnChangesState())
    public val state: StateFlow<TurnChangesState> = _state.asStateFlow()

    /** Serializes summary fetches so only one turn queries `stats_only = true` at a time. */
    private val summaryFetchMutex = Mutex()
    private val inFlightSummaryKeys = mutableSetOf<TurnChangesKey>()
    private val inFlightMutex = Mutex()

    public fun summaryFor(scopeKey: String, cascadeId: String, stepIndex: Int): TurnChangesSummary? =
        _state.value.summaryFor(scopeKey, cascadeId, stepIndex)

    public fun toggleExpanded(key: TurnChangesKey) {
        _state.update { current ->
            val next = if (key in current.expandedKeys) {
                current.expandedKeys - key
            } else {
                current.expandedKeys + key
            }
            current.copy(expandedKeys = next)
        }
    }

    public fun setExpanded(key: TurnChangesKey, expanded: Boolean) {
        _state.update { current ->
            val next = if (expanded) current.expandedKeys + key else current.expandedKeys - key
            current.copy(expandedKeys = next)
        }
    }

    /** Records an offline notice on [key] after the user tapped Review / a file while offline. */
    public fun showOfflineNotice(key: TurnChangesKey, computerDisplayName: String) {
        _state.update { current ->
            current.copy(
                offlineNoticeComputerByKey = current.offlineNoticeComputerByKey + (key to computerDisplayName),
            )
        }
    }

    /** Clears offline notices when the computer comes back online or when a diff loads. */
    public fun clearOfflineNotices(cascadeId: String? = null) {
        _state.update { current ->
            if (current.offlineNoticeComputerByKey.isEmpty()) return@update current
            val filtered = if (cascadeId == null) {
                emptyMap()
            } else {
                current.offlineNoticeComputerByKey.filterKeys { it.cascadeId != cascadeId }
            }
            current.copy(offlineNoticeComputerByKey = filtered)
        }
    }

    public fun setActiveReviewScope(scope: TurnDiffReviewScope?) {
        _state.update { it.copy(activeReviewScope = scope) }
    }

    /**
     * Allows previously failed summary lookups for [cascadeId] (or all conversations when null)
     * to retry once after the computer reconnects or the conversation is reopened.
     */
    public fun allowRetryAfterReconnectOrReopen(scopeKey: String? = null, cascadeId: String? = null) {
        _state.update { current ->
            val nextSummaries = current.summaries.filterNot { (key, entry) ->
                entry is TurnChangesEntry.Failed &&
                    (scopeKey == null || key.scopeKey == scopeKey) &&
                    (cascadeId == null || key.cascadeId == cascadeId)
            }
            val nextOffline = if (cascadeId == null) {
                emptyMap()
            } else {
                current.offlineNoticeComputerByKey.filterKeys { it.cascadeId != cascadeId }
            }
            current.copy(
                summaries = nextSummaries,
                offlineNoticeComputerByKey = nextOffline,
            )
        }
    }

    /** Clears UI-only expanded state when switching away from a conversation (keeps loaded caches). */
    public fun clearExpandedForConversation(cascadeId: String) {
        _state.update { current ->
            val remaining = current.expandedKeys.filterTo(mutableSetOf()) { it.cascadeId != cascadeId }
            if (remaining.size == current.expandedKeys.size) current else current.copy(expandedKeys = remaining)
        }
    }

    /** Seeds a loaded summary directly (for deterministic UI tests and verification fixtures). */
    public fun seedSummary(
        scopeKey: String,
        summary: TurnChangesSummary,
        diffs: List<FilePatchDiff>? = null,
    ) {
        val key = TurnChangesKey(scopeKey, summary.cascadeId, summary.requestStepIndex)
        _state.update { current ->
            val nextSummaries = putBounded(current.summaries, key, TurnChangesEntry.Loaded(summary), MAX_SUMMARIES)
            val nextDiffs = if (diffs != null) {
                val reviewKey = TurnChangesKey(scopeKey, summary.cascadeId, summary.reviewStepIndex)
                putBounded(
                    current.turnDiffs,
                    reviewKey,
                    ScopedTurnDiffState(diffs = diffs, isLoading = false, loadedFullTurn = true, failure = null),
                    MAX_TURN_DIFFS,
                )
            } else {
                current.turnDiffs
            }
            current.copy(summaries = nextSummaries, turnDiffs = nextDiffs)
        }
    }

    public fun resetAll() {
        _state.value = TurnChangesState()
    }

    /**
     * Fetches lightweight per-turn statistics via `GetTurnDiff(stats_only = true)` if not already
     * cached (including cached empty results) and not already failed in this session.
     *
     * Serialized so at most one summary RPC runs at a time.
     */
    public suspend fun fetchSummaryIfNeeded(
        scopeKey: String,
        cascadeId: String,
        stepIndex: Int,
        client: AntigravityKmpRpcClient?,
        instanceUuidOverride: String? = null,
        isCloudHint: Boolean = false,
        forceRefresh: Boolean = false,
    ): TurnChangesSummary? {
        if (cascadeId.isBlank() || stepIndex < 0 || client == null) return null
        val key = TurnChangesKey(scopeKey, cascadeId, stepIndex)

        if (!forceRefresh) {
            when (val existing = _state.value.summaries[key]) {
                is TurnChangesEntry.Loaded -> return existing.summary
                is TurnChangesEntry.Failed -> return null
                null -> Unit
            }
        }

        val acquired = inFlightMutex.withLock {
            if (key in inFlightSummaryKeys) {
                false
            } else {
                inFlightSummaryKeys.add(key)
                true
            }
        }
        if (!acquired) return null

        return try {
            summaryFetchMutex.withLock {
                if (!forceRefresh) {
                    when (val existing = _state.value.summaries[key]) {
                        is TurnChangesEntry.Loaded -> return@withLock existing.summary
                        is TurnChangesEntry.Failed -> return@withLock null
                        null -> Unit
                    }
                }
                val summary = client.getTurnChanges(
                    cascadeId = cascadeId,
                    stepIndex = stepIndex,
                    instanceUuidOverride = instanceUuidOverride,
                    isCloudHint = isCloudHint,
                )
                _state.update { current ->
                    val nextSummaries = putBounded(
                        current.summaries,
                        key,
                        TurnChangesEntry.Loaded(summary),
                        MAX_SUMMARIES,
                    )
                    current.copy(
                        summaries = nextSummaries,
                        offlineNoticeComputerByKey = current.offlineNoticeComputerByKey - key,
                    )
                }
                summary
            }
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            _state.update { current ->
                val nextSummaries = putBounded(
                    current.summaries,
                    key,
                    TurnChangesEntry.Failed(),
                    MAX_SUMMARIES,
                )
                current.copy(summaries = nextSummaries)
            }
            null
        } finally {
            inFlightMutex.withLock { inFlightSummaryKeys.remove(key) }
        }
    }

    /**
     * Loads full diff contents for a single turn into [TurnChangesState.turnDiffs] (strictly
     * isolated from `ReviewAndVcsStore`).
     *
     * When [focusFileUri] is supplied and the full turn is not yet in memory:
     * 1. Requests `GetTurnDiff(stepIndex, fileUris = [focusFileUri])` first so the tapped file
     *    renders immediately at the top of the review page.
     * 2. Then requests `GetTurnDiff(stepIndex)` for the full turn and merges the remaining files
     *    in host order.
     */
    public suspend fun loadTurnDiffForReview(
        scopeKey: String,
        scope: TurnDiffReviewScope,
        client: AntigravityKmpRpcClient?,
        instanceUuidOverride: String? = null,
        isCloudHint: Boolean = false,
        forceRefresh: Boolean = false,
    ) {
        val key = TurnChangesKey(scopeKey, scope.cascadeId, scope.turnStepIndex)
        val summaryKey = TurnChangesKey(scopeKey, scope.cascadeId, scope.summary.requestStepIndex)
        val existing = _state.value.turnDiffs[key]
        if (!forceRefresh && existing != null && existing.loadedFullTurn && existing.diffs.isNotEmpty()) {
            _state.update { it.copy(offlineNoticeComputerByKey = it.offlineNoticeComputerByKey - summaryKey) }
            return
        }
        if (client == null) {
            return
        }

        _state.update { current ->
            val prev = current.turnDiffs[key] ?: ScopedTurnDiffState()
            current.copy(
                turnDiffs = putBounded(
                    current.turnDiffs,
                    key,
                    prev.copy(isLoading = true, failure = null),
                    MAX_TURN_DIFFS,
                ),
            )
        }

        val focusUri = scope.initialFocusFileUri?.trim()?.takeIf { it.isNotEmpty() }
        try {
            // Stage 1: When the user tapped a specific file, prioritize that file first with `file_uris`.
            if (focusUri != null && (existing == null || !existing.loadedFullTurn)) {
                val focused = runCatching {
                    client.getTurnDiff(
                        cascadeId = scope.cascadeId,
                        turnNumber = null,
                        mode = DiffCompareMode.TURN,
                        instanceUuidOverride = instanceUuidOverride,
                        stepIndex = scope.turnStepIndex,
                        isCloudHint = isCloudHint,
                        fileUris = listOf(focusUri),
                    )
                }.getOrElse { err ->
                    if (err is CancellationException) throw err
                    emptyList()
                }
                if (focused.isNotEmpty()) {
                    _state.update { current ->
                        val prev = current.turnDiffs[key] ?: ScopedTurnDiffState()
                        val merged = mergePrioritizedDiffs(
                            existing = prev.diffs,
                            incoming = focused,
                            orderedSummaryUris = scope.summary.files.map { it.uri },
                        )
                        current.copy(
                            turnDiffs = putBounded(
                                current.turnDiffs,
                                key,
                                prev.copy(diffs = merged, isLoading = true, failure = null),
                                MAX_TURN_DIFFS,
                            ),
                            offlineNoticeComputerByKey = current.offlineNoticeComputerByKey - summaryKey,
                        )
                    }
                }
            }

            // Stage 2: Load the rest of the turn's files.
            val fullTurnDiffs = client.getTurnDiff(
                cascadeId = scope.cascadeId,
                turnNumber = null,
                mode = DiffCompareMode.TURN,
                instanceUuidOverride = instanceUuidOverride,
                stepIndex = scope.turnStepIndex,
                isCloudHint = isCloudHint,
                fileUris = emptyList(),
            )
            _state.update { current ->
                current.copy(
                    turnDiffs = putBounded(
                        current.turnDiffs,
                        key,
                        ScopedTurnDiffState(
                            diffs = fullTurnDiffs,
                            isLoading = false,
                            loadedFullTurn = true,
                            failure = null,
                        ),
                        MAX_TURN_DIFFS,
                    ),
                    offlineNoticeComputerByKey = current.offlineNoticeComputerByKey - summaryKey,
                )
            }
        } catch (c: CancellationException) {
            _state.update { current ->
                val prev = current.turnDiffs[key] ?: return@update current
                current.copy(
                    turnDiffs = putBounded(current.turnDiffs, key, prev.copy(isLoading = false), MAX_TURN_DIFFS),
                )
            }
            throw c
        } catch (e: Throwable) {
            val lang = language()
            val comp = computerName(scope.cascadeId)
            val failure = DiffLoadFailure.from(
                error = e,
                unsupportedMessage = client.capabilityProfile().userFacingUnsupportedMessage(
                    capability = HostCapability.TURN_DIFF,
                    language = lang,
                    computer = comp,
                ),
                channel = client.channel,
                computer = comp,
                language = lang,
            )
            _state.update { current ->
                val prev = current.turnDiffs[key] ?: ScopedTurnDiffState()
                current.copy(
                    turnDiffs = putBounded(
                        current.turnDiffs,
                        key,
                        prev.copy(isLoading = false, failure = failure),
                        MAX_TURN_DIFFS,
                    ),
                )
            }
        }
    }

    private fun mergePrioritizedDiffs(
        existing: List<FilePatchDiff>,
        incoming: List<FilePatchDiff>,
        orderedSummaryUris: List<String>,
    ): List<FilePatchDiff> {
        val byPath = linkedMapOf<String, FilePatchDiff>()
        for (item in existing) {
            byPath[item.filePath] = item
        }
        for (item in incoming) {
            byPath[item.filePath] = item
        }
        if (orderedSummaryUris.isEmpty()) return byPath.values.toList()
        val ordered = mutableListOf<FilePatchDiff>()
        val used = mutableSetOf<String>()
        for (uri in orderedSummaryUris) {
            val matched = byPath.entries.firstOrNull { (k, _) ->
                k !in used && FilePatchDiff.matchesFilePath(k, uri)
            }
            if (matched != null) {
                ordered.add(matched.value)
                used.add(matched.key)
            }
        }
        for ((k, v) in byPath) {
            if (k !in used) ordered.add(v)
        }
        return ordered
    }

    private fun <K, V> putBounded(map: Map<K, V>, key: K, value: V, maxSize: Int): Map<K, V> {
        val next = LinkedHashMap<K, V>(map.size + 1)
        for ((k, v) in map) {
            if (k != key) next[k] = v
        }
        next[key] = value
        while (next.size > maxSize) {
            val oldest = next.keys.firstOrNull() ?: break
            next.remove(oldest)
        }
        return next
    }

    public fun seedSummaryForTests(key: TurnChangesKey, summary: TurnChangesSummary) {
        _state.update { current ->
            current.copy(
                summaries = putBounded(
                    current.summaries,
                    key,
                    TurnChangesEntry.Loaded(summary),
                    MAX_SUMMARIES,
                ),
            )
        }
    }

    public fun seedScopedDiffForTests(key: TurnChangesKey, diffs: List<FilePatchDiff>) {
        _state.update { current ->
            current.copy(
                turnDiffs = putBounded(
                    current.turnDiffs,
                    key,
                    ScopedTurnDiffState(diffs = diffs, isLoading = false, loadedFullTurn = true, failure = null),
                    MAX_TURN_DIFFS,
                ),
            )
        }
    }

    private companion object {
        private const val MAX_SUMMARIES = 128
        private const val MAX_TURN_DIFFS = 16
    }
}
