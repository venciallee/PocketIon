package dev.antigravity.android.ui.chat

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.from
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ContextCandidateCategory
import dev.antigravity.shared.model.ContextCandidateItem
import dev.antigravity.shared.model.MentionContextEngine
import dev.antigravity.shared.model.RemoteFolderPathUtils
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.WorkspaceFileSearchItem
import dev.antigravity.shared.model.WorkspaceFileSearchResult
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import kotlinx.coroutines.CancellationException

private const val SEARCH_LIMIT = 50
private const val TYPING_PAUSE_MS = 180L

/** Whose project the sheet browses, and the computer it is on. */
@Immutable
internal data class AddContextPlace(
    val workspaceUri: String,
    val isCloud: Boolean,
    val instanceUuid: String?,
    val computer: String,
    val isComputerOnline: Boolean,
    val project: String,
    val isNewConversation: Boolean = false,
)

/** What the open folder holds, folders first. */
@Immutable
internal data class ContextListing(
    val folders: List<WorkspaceFileSearchItem> = emptyList(),
    val files: List<WorkspaceFileSearchItem> = emptyList(),
    /** The open folder itself, where folders are picked. */
    val here: ContextCandidateItem? = null,
) {
    val isEmpty: Boolean get() = folders.isEmpty() && files.isEmpty()
}

/** @param leavesRoot goes back to the list of projects, which is there when no project was open. */
@Immutable
internal data class ContextCrumb(val label: String, val path: String, val leavesRoot: Boolean)

/** Where we are in the project's folders, what was found there and what is picked. */
@Stable
internal class ContextBrowser(
    private val coordinator: AntigravityCoreCoordinator,
    val category: ContextCandidateCategory,
    private val language: AppLanguage,
) {
    private val asksComputer = !coordinator.isVerificationMode &&
        (category == ContextCandidateCategory.FILES || category == ContextCandidateCategory.FOLDER)

    var query by mutableStateOf("")
        private set

    /** Set when the project's folder isn't known and one of the computer's projects was opened first. */
    var pickedRoot by mutableStateOf("")
        private set

    /** Empty in the project's own folder. */
    var path by mutableStateOf("")
        private set
    var found by mutableStateOf(WorkspaceFileSearchResult.empty)
        private set
    var isLoading by mutableStateOf(asksComputer)
        private set
    var retries by mutableIntStateOf(0)
        private set
    private var answeredRetries = 0

    /** This computer lists folders. Without that there is only the search. */
    private var listsFolders by mutableStateOf(false)
    private var picks by mutableStateOf<Map<String, ContextCandidateItem>>(emptyMap())

    val isBrowsing: Boolean get() = asksComputer && query.isBlank() && listsFolders
    val isUnsupported: Boolean get() = !found.unsupportedMessage.isNullOrBlank()

    fun search(typed: String) {
        val leavesSearch = typed.isBlank() && query.isNotBlank()
        query = typed
        // The folder comes back, and what was found must not pass for what is in it.
        if (leavesSearch) go(path)
    }

    fun retry() {
        retries += 1
    }

    // region Folders

    fun rootOf(place: AddContextPlace): String = pickedRoot.ifBlank {
        coordinator.resolveWorkspaceBrowseRootUri(
            workspaceUri = place.workspaceUri,
            instanceUuidOverride = place.instanceUuid,
        ).orEmpty()
    }

    fun open(folder: WorkspaceFileSearchItem, root: String) {
        if (root.isBlank()) pickedRoot = folder.uri
        go(pathOf(folder.uri))
    }

    fun goTo(crumb: ContextCrumb) {
        if (crumb.leavesRoot) pickedRoot = ""
        go(crumb.path)
    }

    /** @return false in the topmost folder. */
    fun goUp(root: String): Boolean {
        val rootPath = pathOf(root)
        if (!canGoUp(rootPath)) return false
        if (path.isBlank() || path == rootPath) {
            pickedRoot = ""
            go("")
            return true
        }
        val parent = RemoteFolderPathUtils.parentPath(path).orEmpty()
        val isAboveRoot = parent.isBlank() || parent == rootPath || (rootPath.isNotBlank() && !parent.startsWith(rootPath))
        go(if (isAboveRoot) topOf(rootPath) else parent)
        return true
    }

    private fun canGoUp(rootPath: String): Boolean =
        isBrowsing && (pickedRoot.isNotBlank() || (path.isNotBlank() && path != rootPath))

    private fun topOf(rootPath: String): String = if (pickedRoot.isBlank()) "" else rootPath

    private fun go(to: String) {
        path = to
        found = WorkspaceFileSearchResult.empty
        // From now on, not from when the load starts: an empty folder must not flash by.
        isLoading = true
    }

    /** From the list of projects or the project's own folder down to where we are. Nothing in the topmost folder. */
    fun crumbs(root: String, language: AppLanguage): List<ContextCrumb> {
        val rootPath = pathOf(root)
        if (!canGoUp(rootPath)) return emptyList()
        return buildList {
            if (pickedRoot.isNotBlank()) add(ContextCrumb(language.t("Projects", "项目"), path = "", leavesRoot = true))
            if (rootPath.isBlank()) return@buildList
            add(ContextCrumb(RemoteFolderPathUtils.basename(rootPath).ifEmpty { "/" }, topOf(rootPath), leavesRoot = false))
            var running = rootPath.trimEnd('/')
            path.removePrefix(running).takeIf { path.startsWith("$running/") }.orEmpty()
                .split('/')
                .filter { it.isNotEmpty() }
                .forEach { name ->
                    running = "$running/$name"
                    add(ContextCrumb(name, running, leavesRoot = false))
                }
        }
    }

    fun listing(root: String, place: AddContextPlace): ContextListing {
        if (!isBrowsing) return ContextListing()
        val (folders, files) = found.files.partition { it.isDirectory }
        val picksFolders = category == ContextCandidateCategory.FOLDER
        return ContextListing(
            folders = folders,
            files = if (picksFolders) emptyList() else files,
            here = if (picksFolders) currentFolder(root.ifBlank { place.workspaceUri }) else null,
        )
    }

    private fun currentFolder(root: String): ContextCandidateItem? {
        if (path.isBlank()) return null
        val rootPath = pathOf(root)
        val inside = "${rootPath.trimEnd('/')}/"
        val relative = if (rootPath.isNotBlank() && path.startsWith(inside)) {
            path.removePrefix(inside)
        } else {
            RemoteFolderPathUtils.basename(path)
        }
        if (relative.isBlank()) return null
        val folder = WorkspaceFileSearchItem(
            path = "$relative/",
            displayName = "${RemoteFolderPathUtils.basename(path)}/",
            uri = RemoteFolderPathUtils.pathToFileUri(path),
            isDirectory = true,
            isRecent = false,
        )
        return candidateOf(folder, root)
    }

    // endregion

    // region Loading

    suspend fun load(place: AddContextPlace, root: String) {
        if (!asksComputer || place.isCloud) {
            isLoading = false
            return
        }
        isLoading = true
        val isRetry = retries != answeredRetries
        answeredRetries = retries
        if (query.isNotBlank()) {
            found = searchFiles(place, root)
        } else if (!list(place, root, isRetry)) {
            listsFolders = false
            found = searchFiles(place, root)
        }
        isLoading = false
    }

    /** @return false when this computer can't list folders, or no project's folder is known yet. */
    private suspend fun list(place: AddContextPlace, root: String, isRetry: Boolean): Boolean {
        val show: (WorkspaceFileSearchResult) -> Unit = {
            listsFolders = true
            found = it
        }
        val listed = answerOrError(before = found.files) {
            coordinator.browseWorkspaceDirectoryForMentionWithProgress(
                directoryPath = path,
                workspaceRootUri = root.takeIf { it.isNotBlank() },
                isCloudSession = false,
                instanceUuidOverride = place.instanceUuid,
                forceRefresh = isRetry,
                onCachedResult = show,
            )
        } ?: return false
        show(listed)
        return true
    }

    private suspend fun searchFiles(place: AddContextPlace, root: String): WorkspaceFileSearchResult {
        val before = if (query.isBlank()) emptyList() else found.files
        return answerOrError(before) {
            coordinator.searchWorkspaceFilesForMentionWithProgress(
                query = query,
                workspaceUri = root.ifBlank { place.workspaceUri },
                isCloudSession = false,
                instanceUuidOverride = place.instanceUuid,
                limit = SEARCH_LIMIT,
                previousFiles = before,
                typingDebounceMs = if (query.isBlank()) 0L else TYPING_PAUSE_MS,
                onPartialResult = { found = it },
            )
        } ?: WorkspaceFileSearchResult(files = before)
    }

    private suspend fun answerOrError(
        before: List<WorkspaceFileSearchItem>,
        ask: suspend () -> WorkspaceFileSearchResult?,
    ): WorkspaceFileSearchResult? = try {
        ask()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        coordinator.connectionStore.recordDiagnosticEvent("AddContext.failed", error.message.orEmpty())
        WorkspaceFileSearchResult(
            files = before,
            errorMessage = ProtocolCompatibilityEngine.formatUserFacingRpcError(error),
            failure = SheetListFailure.from(error, coordinator.connectionState.value.activeHost?.channel),
        )
    }

    /** Why the list isn't all there is. An expired Google sign-in makes the computer look offline, and nobody is asked then. */
    fun failure(connection: ConnectionState): SheetListFailure? = when {
        !asksComputer -> null
        connection.needsGoogleSignIn -> connection.failureWithoutClient
        else -> found.failure ?: SheetListFailure.from(found.errorMessage)
    }

    // endregion

    // region Picking

    /** @param samples what the demo has instead of a computer. */
    fun candidates(workspaceUri: String, samples: List<ContextCandidateItem>): List<ContextCandidateItem> {
        if (coordinator.isVerificationMode) {
            val typed = query.trim()
            return samples.distinctBy { it.id }.filter { item ->
                item.category == category &&
                    item.targetUri.let { it == null || it.startsWith(workspaceUri) } &&
                    (typed.isEmpty() || item.title.contains(typed, ignoreCase = true) || item.subtitle.contains(typed, ignoreCase = true))
            }
        }
        return coordinator.filteredMentionCandidates(
            query = query,
            isCloudSession = false,
            workspaceUri = workspaceUri,
            hostSearchFiles = found.files,
            maxPerSection = SEARCH_LIMIT,
        ).filter { it.category == category || (category == ContextCandidateCategory.MENTIONS && it.category in MENTIONED) }
    }

    fun candidateOf(item: WorkspaceFileSearchItem, root: String): ContextCandidateItem {
        val itemPath = item.path.trim()
        val title = item.displayName.ifBlank { itemPath.substringAfterLast('/') }
        val folder = itemPath.substringBeforeLast('/', "").ifBlank { itemPath }
        return ContextCandidateItem(
            id = "file:$itemPath",
            category = if (item.isDirectory) ContextCandidateCategory.FOLDER else ContextCandidateCategory.FILES,
            title = title,
            subtitle = if (item.isRecent) language.t("Recently opened · $folder", "最近打开 · $folder") else folder,
            chipLabel = "@$title",
            targetUri = item.uri.ifBlank { uriOf(itemPath, root) },
            isRecent = item.isRecent,
        )
    }

    private fun uriOf(itemPath: String, root: String): String = when {
        itemPath.startsWith("/") -> "file://$itemPath"
        root.isNotBlank() && !root.startsWith("cloud://") -> "file://${root.removePrefix("file://").trimEnd('/')}/$itemPath"
        else -> "antigravity://file/$itemPath"
    }

    fun isPicked(item: ContextCandidateItem): Boolean =
        if (coordinator.isPictureMode) item.isSelected else item.id in picks

    fun toggle(item: ContextCandidateItem) {
        when {
            coordinator.isPictureMode -> coordinator.workspaceStore.toggleContextCandidate(item.id)
            item.id in picks -> picks = picks - item.id
            else -> picks = picks + (item.id to item)
        }
    }

    fun pickedCount(samples: List<ContextCandidateItem>): Int =
        if (coordinator.isPictureMode) samples.count { it.isSelected } else picks.size

    fun addPicked(
        workspaceUri: String,
        isNewConversation: Boolean = false,
        onInsertInlineNames: ((List<dev.antigravity.shared.model.ComposerNameRef>) -> Unit)? = null,
    ) {
        val store = coordinator.workspaceStore
        if (coordinator.isPictureMode) {
            store.applySelectedContextToComposer()
        } else {
            val inlineRefs = mutableListOf<dev.antigravity.shared.model.ComposerNameRef>()
            val known = coordinator.knownCommands()
            picks.values.forEach { candidate ->
                val chip = MentionContextEngine.toAttachmentChip(candidate, workspaceUri = workspaceUri)
                val ref = dev.antigravity.shared.model.ComposerNameRef.fromAttachmentChip(chip, known)
                if (ref != null) {
                    inlineRefs.add(ref)
                } else {
                    store.addComposerChip(chip)
                }
            }
            if (inlineRefs.isNotEmpty()) {
                if (onInsertInlineNames != null) {
                    onInsertInlineNames(inlineRefs)
                } else {
                    val base = if (isNewConversation) {
                        coordinator.chatState.value.homeDraft
                    } else {
                        coordinator.chatState.value.draft
                    }
                    var snap = base.toInlineTextSnapshot()
                    for (ref in inlineRefs) {
                        snap = dev.antigravity.shared.model.ComposerDraft
                            .insertingFromSheetInInlineText(snap, null, false, ref)
                            .snapshot
                    }
                    val next = dev.antigravity.shared.model.ComposerDraft.fromInlineTextSnapshot(snap)
                    if (isNewConversation) {
                        coordinator.chatStore.setHomeDraft(next)
                    } else {
                        coordinator.chatStore.setDraft(next)
                    }
                }
            }
        }
    }

    // endregion
}

private fun pathOf(uri: String): String =
    if (uri.isBlank()) "" else RemoteFolderPathUtils.fileUriToPath(uri).trimEnd('/').ifEmpty { "/" }

private val MENTIONED = setOf(ContextCandidateCategory.RULES, ContextCandidateCategory.PLUGINS)
