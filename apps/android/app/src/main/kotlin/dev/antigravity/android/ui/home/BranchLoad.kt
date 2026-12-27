package dev.antigravity.android.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.from
import dev.antigravity.shared.model.BranchSheet
import dev.antigravity.shared.model.RepoBranchesSnapshot
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.UeSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/**
 * Asks a repository's computer for its branches while the Branch sheet is open, and knows how far that is.
 * The branches themselves, and why they didn't come, are in the workspace store.
 */
@Stable
internal class BranchLoad(
    private val coordinator: AntigravityCoreCoordinator,
    private val repoUri: String,
    private val instanceUuid: String?,
    private val needsNoComputer: Boolean,
) {
    /** The load that opening the sheet started has ended, well or not. */
    var firstLoadEnded by mutableStateOf(needsNoComputer)
        private set

    var isRetrying by mutableStateOf(false)
        private set

    /** What broke before the store could note it. */
    var thrown by mutableStateOf<SheetListFailure?>(null)
        private set

    var attempt by mutableIntStateOf(0)
        private set

    /** A Retry is looking for the computer. It loads the branches itself when it has found it. */
    var isReconnecting = false
        private set

    /** The list was pulled and nothing came. Its last row may be far away then, so the top says why. */
    var hasPullFailed by mutableStateOf(false)
        private set

    private val key = RepoBranchesSnapshot.cacheKey(repoUri, instanceUuid)
    private val hasFailed: Boolean
        get() = thrown != null || coordinator.workspaceStore.state.value.repoBranchFailureByKey[key] != null

    private var answeredQuery by mutableStateOf("")

    /** From the first key on until the computer has answered. */
    fun isAskingFor(query: String): Boolean = !needsNoComputer && query.isNotEmpty() && query != answeredQuery

    /** @param isWaitedFor someone looks at grey rows or a ring until it ends. */
    fun loadAgain(isWaitedFor: Boolean = true) {
        isRetrying = isWaitedFor
        attempt += 1
    }

    /** The first load, or the one after [loadAgain]. */
    suspend fun load(hasRows: Boolean, isOffline: Boolean) {
        if (needsNoComputer) return
        val isFirst = attempt == 0
        ask {
            // With stored rows the sheet comes up first and asks the computer once it stands.
            if (isFirst && hasRows) delay(UeSpec.Wait.SETTLE)
            if (!isFirst && isOffline) reconnect()
            coordinator.refreshRepoBranches(repoUri, instanceUuid, forceRefresh = !isFirst || !hasRows)
        }
        firstLoadEnded = true
        isRetrying = false
        refreshEvery(RepoBranchesSnapshot.DEFAULT_SHEET_REFRESH_INTERVAL_MS)
    }

    /** The rows are searched here at once; the computer is asked because it may know newer ones. */
    suspend fun askFor(query: String, fitsSomething: () -> Boolean) {
        if (needsNoComputer) return
        val fetchedAt = coordinator.workspaceStore.state.value.repoBranchesByKey[key]?.fetchedAtEpochMs
        if (BranchSheet.asksForQuery(fitsSomething(), fetchedAt, hasFailed, System.currentTimeMillis())) {
            ask {
                delay(UeSpec.Wait.TYPING)
                coordinator.refreshRepoBranches(repoUri, instanceUuid, forceRefresh = !fitsSomething())
            }
        }
        answeredQuery = query
    }

    /** The list was pulled. It ends when the computer has answered, well or not, and so does the ring. */
    suspend fun pull() {
        ask { coordinator.refreshRepoBranches(repoUri, instanceUuid, forceRefresh = true) }
        hasPullFailed = hasFailed
    }

    /** The branches came, however they were asked for. */
    fun noteAnswer() {
        hasPullFailed = false
    }

    /** Back to the pace Home keeps. */
    fun close() {
        if (!needsNoComputer) refreshEvery(RepoBranchesSnapshot.DEFAULT_PERIODIC_REFRESH_INTERVAL_MS)
    }

    private suspend fun reconnect() {
        isReconnecting = true
        try {
            coordinator.retryConnection()
        } finally {
            isReconnecting = false
        }
    }

    /** Returns when it has ended, also badly. It doesn't return when it was cancelled: then a newer one is on its way. */
    private suspend fun ask(block: suspend () -> Unit) {
        thrown = try {
            block()
            null
        } catch (cancelled: CancellationException) {
            currentCoroutineContext().ensureActive()
            // Somebody else's request that this one waited for was cancelled: that is no answer.
            SheetListFailure(SheetListFailure.Kind.NO_ANSWER)
        } catch (error: Throwable) {
            SheetListFailure.from(error, coordinator.connectionState.value.activeHost?.channel)
        }
    }

    private fun refreshEvery(intervalMs: Long) = coordinator.startPeriodicRepoBranchRefresh(
        repoUri = repoUri,
        instanceUuidOverride = instanceUuid,
        intervalMs = intervalMs,
        immediateIfStale = false,
    )
}

/**
 * Runs [load] while the sheet is open: at once, after Retry, when the computer comes back, and for what is typed.
 *
 * @param hasRows something is stored, so nobody waits.
 */
@Composable
internal fun BranchLoadEffects(
    load: BranchLoad,
    query: String,
    isOffline: Boolean,
    hasFailed: Boolean,
    hasRows: Boolean,
    fitsSomething: Boolean,
) {
    val latestIsOffline by rememberUpdatedState(isOffline)
    val latestHasRows by rememberUpdatedState(hasRows)
    val latestFits by rememberUpdatedState(fitsSomething)

    LaunchedEffect(load, load.attempt) { load.load(latestHasRows, latestIsOffline) }
    LaunchedEffect(load, query, isOffline) {
        if (query.isNotEmpty() && !isOffline) load.askFor(query) { latestFits }
    }
    var wasOffline by remember(load) { mutableStateOf(isOffline) }
    LaunchedEffect(load, isOffline) {
        if (wasOffline && !isOffline && !load.isReconnecting) load.loadAgain(isWaitedFor = !latestHasRows)
        wasOffline = isOffline
    }
    LaunchedEffect(load, hasFailed) { if (!hasFailed) load.noteAnswer() }
    DisposableEffect(load) { onDispose { load.close() } }
}
