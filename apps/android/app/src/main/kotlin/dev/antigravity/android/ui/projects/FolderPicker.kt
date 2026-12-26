package dev.antigravity.android.ui.projects

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.RemoteDirectoryEntry
import dev.antigravity.shared.model.RemoteFolderPathUtils
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What the folder list says in its own words; everything else comes from the computer. */
internal data class FolderPickerWords(val cannotBrowse: String, val isAFile: (path: String) -> String)

/** Folders of one computer (`GetLocalUserInfo`, `ReadDir`, `StatUri`, `CreateDirectory`), and which one is open. */
@Stable
internal class FolderPicker(
    private val coordinator: AntigravityCoreCoordinator,
    private val computerId: String?,
    val computerName: String,
    private val scope: CoroutineScope,
    private val words: FolderPickerWords,
    private val onChoose: (String) -> Unit,
) {
    var path by mutableStateOf("")
        private set
    private var entries by mutableStateOf<List<RemoteDirectoryEntry>>(emptyList())
    var isLoading by mutableStateOf(true)
        private set

    /** Why the folder couldn't be read, instead of its list. */
    var readError by mutableStateOf<String?>(null)
        private set

    /** This computer has no way to list folders, so the path has to be typed. */
    var cannotBrowse by mutableStateOf(false)
        private set

    /** What went wrong with a path that was typed or a folder that was to be created. The list stays. */
    var actionError by mutableStateOf<String?>(null)
        private set
    private var isWorking by mutableStateOf(false)

    var showsHidden by mutableStateOf(false)
    var isTypingPath by mutableStateOf(false)
        private set
    var typedPath by mutableStateOf("")
    var isNamingFolder by mutableStateOf(false)

    /** A path that was typed and isn't there. It is only created when someone says so. */
    var missingPath by mutableStateOf<String?>(null)

    val folders: List<RemoteDirectoryEntry> by derivedStateOf {
        if (showsHidden) entries else entries.filterNot { it.isHidden }
    }
    val hiddenCount: Int by derivedStateOf { entries.count { it.isHidden } }

    private val isTypedPathMeant: Boolean get() = isTypingPath && typedPath.isNotBlank()
    val shownPath: String get() = if (isTypedPathMeant) typedPath.trim() else path.ifEmpty { "/" }
    val canUse: Boolean
        get() = (path.isNotEmpty() && !isLoading && readError == null) || (isTypedPathMeant && !isWorking)
    val canGo: Boolean get() = typedPath.isNotBlank() && !isWorking
    val canCreateFolder: Boolean get() = path.isNotEmpty() && !cannotBrowse && !isWorking

    /** The folder that is on its way. The next one takes its place: a slow answer must not come over a newer list. */
    private var opening: Job? = null

    suspend fun start(at: String) {
        val wanted = at.trim()
        val first = if (wanted.isNotEmpty()) RemoteFolderPathUtils.normalizeDisplayPath(wanted) else home()
        // Somebody may have typed a path in the meantime.
        if (opening == null) open(first)
    }

    fun open(path: String) {
        opening?.cancel()
        opening = scope.launch { read(path) }
    }

    fun retry() = open(path.ifEmpty { "/" })

    fun typePath() {
        typedPath = path
        isTypingPath = true
    }

    fun stopTypingPath() {
        isTypingPath = false
    }

    /** Opens what was typed. */
    fun goToTyped() {
        scope.launch { resolveTyped(uses = false) }
    }

    fun use() {
        if (isTypedPathMeant && typedPath.trim() != path) {
            scope.launch { resolveTyped(uses = true) }
        } else if (path.isNotEmpty()) {
            onChoose(path)
        }
    }

    fun nameFolder() {
        actionError = null
        isNamingFolder = true
    }

    fun createFolder(name: String) {
        isNamingFolder = false
        actionError = RemoteFolderPathUtils.validateFolderName(name)
        if (actionError != null) return
        val target = RemoteFolderPathUtils.joinChildPath(parentRawPath = path.ifEmpty { "/" }, childName = name)
        scope.launch { create(target)?.let { open(it) } }
    }

    fun createMissing() {
        val target = missingPath ?: return
        missingPath = null
        scope.launch { create(target)?.let(onChoose) }
    }

    private suspend fun client(): AntigravityKmpRpcClient? =
        if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()

    private suspend fun home(): String = try {
        coordinator.workspaceStore.fetchRemoteHomeDirectory(
            client = client(),
            targetHostId = computerId,
            isVerificationMode = coordinator.isVerificationMode,
        )
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        // Reading "/" next says what is wrong.
        "/"
    }

    private suspend fun read(rawPath: String) {
        val wanted = RemoteFolderPathUtils.normalizeDisplayPath(rawPath)
        path = wanted
        typedPath = wanted
        isLoading = true
        readError = null
        actionError = null
        try {
            entries = coordinator.workspaceStore.readRemoteDirectory(
                client = client(),
                path = wanted,
                targetHostId = computerId,
                isVerificationMode = coordinator.isVerificationMode,
            )
            cannotBrowse = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            entries = emptyList()
            cannotBrowse = ProtocolCompatibilityEngine.isMethodUnimplementedError(e)
            if (cannotBrowse) isTypingPath = true
            readError = if (cannotBrowse) words.cannotBrowse else ProtocolCompatibilityEngine.formatUserFacingRpcError(e)
        }
        isLoading = false
    }

    private suspend fun resolveTyped(uses: Boolean) {
        if (typedPath.isBlank()) return
        val wanted = RemoteFolderPathUtils.normalizeDisplayPath(typedPath.trim())
        if (cannotBrowse) return onChoose(wanted)
        isWorking = true
        actionError = null
        try {
            val found = coordinator.workspaceStore.resolveRemotePathStat(
                client = client(),
                path = wanted,
                targetHostId = computerId,
                isVerificationMode = coordinator.isVerificationMode,
            )
            when {
                !found.exists -> missingPath = wanted
                !found.isDirectory -> actionError = words.isAFile(found.path)
                uses -> onChoose(found.path)
                else -> {
                    isTypingPath = false
                    open(found.path)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (uses) {
                actionError = ProtocolCompatibilityEngine.formatUserFacingRpcError(e)
            } else {
                // The list says what is wrong with it.
                isTypingPath = false
                open(wanted)
            }
        } finally {
            isWorking = false
        }
    }

    /** The folder's path, or null when the computer refused; then [actionError] says why. */
    private suspend fun create(target: String): String? {
        isWorking = true
        actionError = null
        return try {
            coordinator.workspaceStore.createRemoteDirectory(
                client = client(),
                path = target,
                targetHostId = computerId,
                isVerificationMode = coordinator.isVerificationMode,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            actionError = ProtocolCompatibilityEngine.formatUserFacingRpcError(e)
            null
        } finally {
            isWorking = false
        }
    }
}

/** The folders of the computer [form] will run on, from the folder that is chosen already. */
@Composable
internal fun rememberFolderPicker(coordinator: AntigravityCoreCoordinator, form: NewProjectForm): FolderPicker {
    val scope = rememberCoroutineScope()
    val computer = form.computer
    val name = computer?.displayName?.ifBlank { null } ?: tr("Computer", "电脑")
    val isAFile = tr("A file already exists at ", "该路径已存在同名文件：")
    val words = FolderPickerWords(
        cannotBrowse = tr(
            "This computer can’t show its folders yet. Enter a folder path above.",
            "这台电脑暂不支持浏览文件夹，请在上方输入路径。",
        ),
        isAFile = { path -> "$isAFile$path" },
    )
    val picker = remember(coordinator, computer?.instanceId) {
        FolderPicker(coordinator, computer?.instanceId, name, scope, words, form::chooseFolder)
    }
    LaunchedEffect(picker) { picker.start(at = form.localFolderPath) }
    return picker
}
