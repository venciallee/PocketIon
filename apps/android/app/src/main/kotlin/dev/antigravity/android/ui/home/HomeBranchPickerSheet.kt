package dev.antigravity.android.ui.home

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetAction
import dev.antigravity.android.core.ui.components.SheetFailedLine
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.SheetSkeleton
import dev.antigravity.android.core.ui.components.SheetTags
import dev.antigravity.android.core.ui.components.toContentState
import dev.antigravity.android.core.ui.components.toLastRow
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.googleSignInFor
import dev.antigravity.android.ui.time.LocalPageNow
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.BranchSheet
import dev.antigravity.shared.model.DeviceGroupingHelper
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RepoBranchesSnapshot
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.UeTime
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.protocol.HostBusinessSyncState

/**
 * The branch a new conversation starts on (`v2-ds-branch`, `v2-and-branch-picker`). Stored branches show at once and are
 * refreshed quietly; New worktree works whether there are any or not.
 *
 * @param onSelect a branch was tapped. The caller keeps it and closes the sheet.
 */
@Composable
fun HomeBranchPickerSheet(
    coordinator: AntigravityCoreCoordinator,
    project: ProjectWorkspace,
    initialSelectedBranch: String,
    initialCreateNewWorktree: Boolean,
    onSelect: (branchName: String, createNewWorktree: Boolean) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lang = LocalAppLanguage.current
    val workspace by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val connection by coordinator.connectionState.collectAsStateWithLifecycle()
    val health by coordinator.hostSyncHealthFlow.collectAsStateWithLifecycle()

    val instanceUuid = connection.computerOf(project)
    val cacheKey = remember(project.workspaceUri, instanceUuid) { RepoBranchesSnapshot.cacheKey(project.workspaceUri, instanceUuid) }
    val snapshot = workspace.repoBranchesByKey[cacheKey]
        ?: workspace.repoBranchesByKey[RepoBranchesSnapshot.cacheKey(project.workspaceUri, null)]
    val needsNoComputer = project.isOnCloud || coordinator.isVerificationMode
    val load = remember(coordinator, project.workspaceUri, instanceUuid, needsNoComputer) {
        BranchLoad(coordinator, project.workspaceUri, instanceUuid, needsNoComputer)
    }
    val failure = workspace.repoBranchFailureByKey[cacheKey] ?: load.thrown
    val computer = connection.nameOf(project, instanceUuid)
    // A computer that asks for a new sign-in is there: say that, not "offline".
    val asksForSignIn = failure?.kind == SheetListFailure.Kind.SIGN_IN && connection.isDeviceNetworkReachable
    val isOffline = !needsNoComputer && !asksForSignIn && remember(connection, health, instanceUuid, project.hostName) {
        val scope = AgentsHostFilterScope.LocalHost(
            id = instanceUuid ?: connection.activeHost?.instanceId.orEmpty(),
            name = if (instanceUuid == null) connection.activeHost?.hostname.orEmpty() else project.hostName,
        )
        connection.displaySyncState(scope, health) == HostBusinessSyncState.UNAVAILABLE
    }

    var typed by rememberSaveable(project.id) { mutableStateOf("") }
    var createNewWorktree by rememberSaveable(project.id) { mutableStateOf(initialCreateNewWorktree) }
    var isSwitchTheChoice by rememberSaveable(project.id) { mutableStateOf(false) }
    val query = typed.trim()
    val pages = rememberSaveable(project.id, query, saver = BranchPages.Saver) { BranchPages() }
    val sheet = remember(
        project, snapshot, needsNoComputer, query, pages.shown, load.firstLoadEnded, load.isRetrying,
        load.isAskingFor(query), isOffline, failure, computer, lang, connection.isDeviceNetworkReachable,
    ) {
        BranchSheet.of(
            project = project,
            snapshot = snapshot,
            needsNoComputer = needsNoComputer,
            query = query,
            shown = pages.shown,
            firstLoadEnded = load.firstLoadEnded,
            isRetrying = load.isRetrying,
            isAskingForQuery = !isOffline && load.isAskingFor(query),
            isOffline = isOffline,
            failure = failure,
            computer = computer,
            language = lang,
            isPhoneOffline = !connection.isDeviceNetworkReachable,
        )
    }
    BranchLoadEffects(
        load = load,
        query = query,
        isOffline = isOffline,
        hasFailed = failure != null,
        hasRows = sheet.total != null,
        fitsSomething = sheet.rows.isNotEmpty(),
    )

    BranchPickerSheet(
        project = project,
        sheet = sheet,
        typed = typed,
        onType = { typed = it },
        pages = pages,
        selectedBranch = initialSelectedBranch,
        createNewWorktree = createNewWorktree,
        onNewWorktree = if (project.isOnCloud) {
            null
        } else {
            { isOn ->
                createNewWorktree = isOn
                // Without a list there is no branch to tap, so the switch is the choice, and stays it when the list comes.
                // The branch it starts on is known.
                if (sheet.total == null) isSwitchTheChoice = true
                if (isSwitchTheChoice) coordinator.setHomeBranchSelection(project.id, initialSelectedBranch, isOn)
            }
        },
        onSelect = { onSelect(it, createNewWorktree) },
        onRetry = { load.loadAgain() },
        onDismiss = onDismiss,
        modifier = modifier,
        fetchedAtEpochMs = snapshot?.fetchedAtEpochMs ?: 0L,
        // Nobody to ask: the last row says so and has a Retry.
        onRefresh = if (needsNoComputer || isOffline) null else load::pull,
        notRefreshed = failure?.takeIf { load.hasPullFailed }?.let {
            "${UeWords.couldntRefresh(lang)} · ${it.why(computer, isOffline, lang)}"
        },
        isRetrying = load.isRetrying,
        signIn = googleSignInFor(failure),
    )
}

/** What the sheet looks like in every state, without knowing where that comes from. */
@Composable
internal fun BranchPickerSheet(
    project: ProjectWorkspace,
    sheet: BranchSheet,
    typed: String,
    onType: (String) -> Unit,
    pages: BranchPages,
    selectedBranch: String,
    createNewWorktree: Boolean,
    /** `null`: the project has no worktrees, a Cloud one for example. */
    onNewWorktree: ((Boolean) -> Unit)?,
    onSelect: (branchName: String) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    fetchedAtEpochMs: Long = 0L,
    onRefresh: (suspend () -> Unit)? = null,
    /** The list was pulled and nothing came: says so over the rows, instead of in the last one. */
    notRefreshed: String? = null,
    isRetrying: Boolean = false,
    /** Only a new Google sign-in helps: it takes the place of Retry. */
    signIn: (() -> Unit)? = null,
) {
    val lang = LocalAppLanguage.current
    val query = typed.trim()
    val listState = rememberLazyListState()
    BranchPagesEffect(pages, listState, total = sheet.rows.size)
    // A list stays at the row it stood at, so a line that comes over the first one would be out of sight.
    LaunchedEffect(notRefreshed != null) { if (notRefreshed != null) listState.scrollToItem(0) }
    val shownRows = remember(sheet.rows, pages.shown) { sheet.rows.take(pages.shown) }

    PocketIonModalSheet(
        kind = SheetKind.List,
        header = SheetHeader.Search(
            query = typed,
            onQueryChange = onType,
            placeholder = sheet.total?.let { UeWords.searchBranches(it, lang) } ?: UeWords.searchBranchNames(lang),
        ),
        onDismiss = onDismiss,
        modifier = modifier.testTag("home-branch-picker-sheet"),
        state = sheet.list.toContentState(
            emptyTitle = UeWords.noMatches(query, lang),
            emptyMessage = null,
            emptyAction = SheetAction(UeWords.clearSearch(lang)) { onType("") },
            onRetry = onRetry,
            signIn = signIn,
        ),
        skeleton = SheetSkeleton(
            titleText = project.name,
            showsIcon = false,
            showsSecondLine = false,
            what = tr("branches", "分支"),
        ),
        lastRow = if (notRefreshed == null) sheet.list.toLastRow(onRetry, signIn) else null,
        tags = BranchPickerTags,
        onRefresh = onRefresh,
        pinned = onNewWorktree?.let { onChange -> { NewWorktreeSwitch(isOn = createNewWorktree, onChange = onChange) } },
        listState = listState,
    ) {
        if (notRefreshed != null) {
            item(key = "not-refreshed") {
                SheetFailedLine(
                    text = notRefreshed,
                    onRetry = onRetry,
                    retryTag = "branch-picker-refresh-retry",
                    modifier = Modifier.testTag("branch-picker-refresh-failed"),
                    isRetrying = isRetrying,
                    signIn = signIn,
                )
            }
        }
        section(title = project.name, key = "branches") {
            items(shownRows, key = { it.name }) { branch ->
                val page = LocalPageNow.current
                // The computer may have answered since the page last read the clock.
                val nowMs = maxOf(page.nowMs, fetchedAtEpochMs)
                fun time(style: UeTime.Style) =
                    BranchSheet.time(branch, fetchedAtEpochMs, nowMs, page.utcOffsetSeconds, lang, style)
                BranchRow(
                    branch = branch,
                    query = query,
                    isChosen = branch.name == selectedBranch,
                    canBeChosen = createNewWorktree || !branch.isCheckedOutInAnotherWorktree,
                    time = time(UeTime.Style.ROW),
                    spokenTime = time(UeTime.Style.VOICE),
                    onClick = { onSelect(branch.name) },
                )
            }
        }
    }
}

private val BranchPickerTags = SheetTags(
    searchField = "branch-picker-search-input",
    list = "branch-picker-list",
    skeleton = "branch-picker-skeleton",
    empty = "branch-picker-empty-state",
    emptyAction = "btn-clear-search",
    failed = "branch-picker-error-row",
    retry = "branch-picker-retry-button",
    lastRow = "branch-picker-last-row",
    lastRowRetry = "branch-picker-retry-button",
)

/** How many branches the list shows. A new query gets a new one, so it starts with the first page again. */
@Stable
internal class BranchPages(shown: Int = RepoBranchesSnapshot.CLIENT_PAGE_SIZE) {
    var shown by mutableIntStateOf(shown)
        private set

    fun reached(lastVisible: Int, total: Int) {
        shown = BranchSheet.nextShown(shown, total, lastVisible)
    }

    companion object {
        /** Turning the phone keeps the place in a long list. */
        val Saver: Saver<BranchPages, Int> = Saver(save = { it.shown }, restore = { BranchPages(it) })
    }
}

/** One page more whenever the end comes near. With a new query the list stands at its top again. */
@Composable
private fun BranchPagesEffect(pages: BranchPages, listState: LazyListState, total: Int) {
    val latestTotal by rememberUpdatedState(total)
    var standsAtTopOf by remember { mutableStateOf(pages) }
    LaunchedEffect(pages, listState) {
        if (standsAtTopOf !== pages) {
            standsAtTopOf = pages
            listState.scrollToItem(0)
        }
        // The section's title is the list's first item.
        snapshotFlow { (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) - 1 to latestTotal }
            .collect { (lastVisible, count) -> pages.reached(lastVisible, count) }
    }
}

private val ProjectWorkspace.isOnCloud: Boolean
    get() = runtime == ProjectRuntimeTarget.CLOUD || AntigravityCloudDetector.isCloudWorkspaceUri(workspaceUri)

private val NO_COMPUTER_IDS = setOf("unpaired", "auto")

/** The computer the project is on. `null`: the connected one, which has no id of its own. */
private fun ConnectionState.computerOf(project: ProjectWorkspace): String? =
    project.originInstanceUuid?.trim()?.takeIf { it.isNotEmpty() }
        ?: (selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id?.trim()?.takeIf { it.isNotEmpty() && it !in NO_COMPUTER_IDS }

private fun ConnectionState.nameOf(project: ProjectWorkspace, instanceUuid: String?): String {
    val known = if (instanceUuid == null) {
        activeHost?.hostname
    } else {
        availableRelayInstances.firstOrNull { it.uuid == instanceUuid }?.name
            ?: knownHosts.firstOrNull { it.instanceId == instanceUuid }?.hostname
    }
    return DeviceGroupingHelper.cleanDeviceLabel(known, fallback = "")
        .ifEmpty { DeviceGroupingHelper.cleanDeviceLabel(project.hostName, fallback = "") }
}
