package dev.antigravity.android.ui.projects

import android.os.SystemClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.antigravity.android.core.ui.haptics.AntigravityHaptics
import dev.antigravity.android.core.ui.haptics.ended
import dev.antigravity.android.ui.isComputerThere
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.from
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteDirectoryEntry
import dev.antigravity.shared.model.RemoteFolderPathUtils
import dev.antigravity.shared.model.RemotePathBreadcrumb
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.protocol.ComputerFailureWords
import dev.antigravity.shared.protocol.HostCapability
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The button whose tap has the typed path checked. The ring is in that one. */
internal enum class PathCheck { GO, USE_THIS_FOLDER }

/** The folders of a computer (`GetLocalUserInfo`, `ReadDir`, `StatUri`, `CreateDirectory`), and the path that is typed instead. */
@Stable
internal class RemoteFolderBrowser(
    private val coordinator: AntigravityCoreCoordinator,
    private val hostId: String?,
    private val hostName: String,
    private val language: AppLanguage,
    private val haptics: AntigravityHaptics,
) {
    /** The folder whose rows are shown. The next one takes its place when its answer is there. */
    var path by mutableStateOf("")
        private set
    private var wantedPath by mutableStateOf("")
    private var entries by mutableStateOf<List<RemoteDirectoryEntry>>(emptyList())
    var hasRead by mutableStateOf(false)
        private set
    var isLoading by mutableStateOf(true)
        private set

    /** The answer takes longer than it takes to notice. */
    var isSlow by mutableStateOf(false)
        private set
    var failure by mutableStateOf<SheetListFailure?>(null)
        private set

    /** An older Antigravity: a path can only be typed. */
    var isUnsupported by mutableStateOf(false)
        private set

    var showsHidden by mutableStateOf(false)
    var isTyping by mutableStateOf(false)
        private set
    var typedPath by mutableStateOf("")

    /** Which button has the typed path checked, and shows the ring. */
    var pathCheck by mutableStateOf<PathCheck?>(null)
        private set

    /** Something is asked or made on the computer. */
    var isWorking by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set

    /** Typed, but not there. */
    var missingPath by mutableStateOf<String?>(null)
        private set

    val folders: List<RemoteDirectoryEntry> get() = if (showsHidden) entries else entries.filterNot { it.isHidden }
    val hiddenCount: Int get() = entries.count { it.isHidden }
    val parentPath: String? get() = path.takeIf { it.isNotEmpty() }?.let(RemoteFolderPathUtils::parentPath)
    val crumbs: List<RemotePathBreadcrumb> get() = if (path.isEmpty()) emptyList() else RemoteFolderPathUtils.breadcrumbs(path)

    /** What the button at the end would take. */
    val chosenPath: String get() = typedPath.trim().takeIf { isTyping && it.isNotEmpty() } ?: path.ifEmpty { "/" }
    val canChoose: Boolean
        get() = pathCheck == null &&
            ((hasRead && path.isNotEmpty() && !isLoading) || (isTyping && typedPath.isNotBlank() && !isWorking))
    val canMakeFolder: Boolean get() = path.isNotEmpty() && !isUnsupported && !isWorking

    private suspend fun client() = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()

    fun startTyping() {
        // The first folder may not have come: then the one that was asked for is what has to be changed.
        typedPath = path.ifEmpty { wantedPath }
        isTyping = true
    }

    fun stopTyping() {
        if (!isUnsupported) isTyping = false
    }

    fun forgetMissing() {
        missingPath = null
    }

    suspend fun start(initialPath: String) {
        val first = initialPath.trim().ifEmpty { homeFolder() }
        // Somebody may have typed a path in the meantime.
        if (wantedPath.isEmpty()) load(first)
    }

    suspend fun retry() = if (wantedPath.isEmpty()) start("") else load(wantedPath)

    private suspend fun homeFolder(): String = try {
        coordinator.workspaceStore.fetchRemoteHomeDirectory(client(), hostId, coordinator.isVerificationMode)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Reading the top folder says what is wrong, if it still is.
        "/"
    }

    suspend fun load(folder: String) {
        val wanted = RemoteFolderPathUtils.normalizeDisplayPath(folder)
        wantedPath = wanted
        isLoading = true
        failure = null
        problem = null
        try {
            val loaded = showingSlowness(wanted) {
                coordinator.workspaceStore.readRemoteDirectory(client(), wanted, hostId, coordinator.isVerificationMode)
            }
            if (wantedPath == wanted) show(wanted, loaded)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            coordinator.connectionStore.recordDiagnosticEvent("FolderPicker.readFailed", e.message.orEmpty())
            if (wantedPath == wanted) take(e, wanted)
        } finally {
            // A later tap has its own answer coming.
            if (wantedPath == wanted) {
                isLoading = false
                isSlow = false
            }
        }
    }

    private suspend fun <T> showingSlowness(wanted: String, ask: suspend () -> T): T = coroutineScope {
        val slow = launch {
            delay(UeSpec.Wait.SHOW)
            // The folder that was opened after it may be there already.
            if (wantedPath == wanted) isSlow = true
        }
        try {
            ask()
        } finally {
            slow.cancel()
        }
    }

    private fun show(folder: String, loaded: List<RemoteDirectoryEntry>) {
        entries = loaded
        path = folder
        typedPath = folder
        hasRead = true
        isUnsupported = false
    }

    private fun take(error: Exception, wanted: String) {
        val reason = SheetListFailure.from(error, coordinator.connectionState.value.activeHost?.channel)
        if (reason == null) {
            isUnsupported = true
            isTyping = true
            if (typedPath.isEmpty()) typedPath = wanted
        } else {
            failure = reason
        }
    }

    /** Opens the folder that was typed. Where none can be opened, it is returned to be taken as it is. */
    suspend fun openTyped(): String? {
        if (pathCheck != null) return null
        val typed = typedPath.trim().ifEmpty { return null }
        if (isUnsupported) return RemoteFolderPathUtils.normalizeDisplayPath(typed)
        checkTyped(typed, PathCheck.GO, onFolder = { openInstead(it) }, onUnknown = { openInstead(typed) })
        return null
    }

    private suspend fun openInstead(folder: String) {
        isTyping = false
        load(folder)
    }

    /** @return the folder to take, or `null` when something has to be said first. */
    suspend fun choose(): String? {
        if (pathCheck != null) return null
        val typed = typedPath.trim().takeIf { isTyping && it.isNotEmpty() && it != path } ?: return path.takeIf { it.isNotEmpty() }
        val wanted = RemoteFolderPathUtils.normalizeDisplayPath(typed)
        if (isUnsupported) return wanted
        var chosen: String? = null
        checkTyped(wanted, PathCheck.USE_THIS_FOLDER, onFolder = { chosen = it }, onUnknown = { fail(it) })
        return chosen
    }

    private suspend fun checkTyped(
        typed: String,
        by: PathCheck,
        onFolder: suspend (String) -> Unit,
        onUnknown: suspend (Exception) -> Unit,
    ) {
        val wanted = RemoteFolderPathUtils.normalizeDisplayPath(typed)
        working(by) {
            val stat = try {
                coordinator.workspaceStore.resolveRemotePathStat(client(), wanted, hostId, coordinator.isVerificationMode)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onUnknown(e)
                return@working
            }
            when {
                !stat.exists -> missingPath = wanted
                stat.isDirectory -> onFolder(stat.path)
                else -> problem = language.t("A file already exists at ${stat.path}", "该路径已存在同名文件：${stat.path}")
            }
        }
    }

    /** Makes a folder in the one that is shown, and opens it. */
    suspend fun makeFolder(name: String) {
        val invalid = RemoteFolderPathUtils.validateFolderName(name, language)
        if (invalid != null) {
            problem = invalid
            return
        }
        val made = make(RemoteFolderPathUtils.joinChildPath(parentRawPath = path.ifEmpty { "/" }, childName = name)) ?: return
        load(made)
    }

    /** @return the folder that was missing, once it is there. */
    suspend fun makeMissing(): String? {
        val wanted = missingPath ?: return null
        missingPath = null
        return make(wanted)
    }

    private suspend fun make(folder: String): String? {
        var made: String? = null
        val askedAtMs = SystemClock.elapsedRealtime()
        working {
            try {
                made = coordinator.workspaceStore.createRemoteDirectory(client(), folder, hostId, coordinator.isVerificationMode)
                haptics.ended(hasWorked = true, waitedMs = SystemClock.elapsedRealtime() - askedAtMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
        return made
    }

    private suspend fun fail(error: Exception) {
        problem = whyNot(error)
        if (coordinator.isComputerThere) haptics.failed()
    }

    private suspend fun whyNot(error: Exception): String {
        val client = client()
        if (client != null && ProtocolCompatibilityEngine.isMethodUnimplementedError(error)) {
            return client.capabilityProfile(hostId)
                .userFacingUnsupportedMessage(HostCapability.REMOTE_DIRECTORY_BROWSER, language, hostName)
        }
        return ComputerFailureWords.sentence(
            error = error,
            computer = hostName,
            language = language,
            isCloudRelay = coordinator.connectionState.value.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY,
        )
    }

    private suspend fun working(by: PathCheck? = null, block: suspend () -> Unit) {
        isWorking = true
        pathCheck = by
        problem = null
        try {
            block()
        } finally {
            isWorking = false
            pathCheck = null
        }
    }
}
