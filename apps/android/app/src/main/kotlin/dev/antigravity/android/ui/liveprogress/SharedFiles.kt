package dev.antigravity.android.ui.liveprogress

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.antigravity.android.ui.chat.LoadedAttachments
import dev.antigravity.android.ui.chat.rebalanceInlineImageChipsIfNeeded
import dev.antigravity.android.ui.chat.withUniqueLabels
import dev.antigravity.shared.model.ComposerAttachmentChip
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The files on the share page. The shared ones and those picked with `+` are read at the same time and end in any order:
 * each load adds to what is there, and nothing is sent before the last one has ended.
 *
 * Only for the main thread.
 *
 * @param awaitsSharedFiles there are shared files, and [addShared] will read them
 */
@Stable
internal class SharedFiles(awaitsSharedFiles: Boolean) {
    var chips: List<ComposerAttachmentChip> by mutableStateOf(emptyList())
        private set
    var failedNames: List<String> by mutableStateOf(emptyList())
        private set

    // The page is drawn before the first load begins, and Send has to be off by then.
    private var runningLoads by mutableIntStateOf(if (awaitsSharedFiles) 1 else 0)
    val isLoading: Boolean get() = runningLoads > 0

    private val rebalancing = Mutex()

    fun remove(id: String) {
        chips = chips.filterNot { it.id == id }
    }

    /** The load that [isLoading] waits for from the start. */
    suspend fun addShared(load: suspend (existing: List<ComposerAttachmentChip>) -> LoadedAttachments) = finishLoad(load)

    suspend fun addPicked(load: suspend (existing: List<ComposerAttachmentChip>) -> LoadedAttachments) {
        runningLoads += 1
        finishLoad(load)
    }

    private suspend fun finishLoad(load: suspend (existing: List<ComposerAttachmentChip>) -> LoadedAttachments) {
        try {
            add(load(chips))
        } finally {
            runningLoads -= 1
        }
    }

    private suspend fun add(loaded: LoadedAttachments) {
        // Another load may have brought a file of the same name since this one began.
        chips = chips + loaded.chips.withUniqueLabels(taken = chips)
        failedNames = failedNames + loaded.failedNames
        rebalancing.withLock {
            // Meanwhile files can come and go, so only the pictures it made smaller are put in place.
            val balanced = rebalanceInlineImageChipsIfNeeded(chips).associateBy { it.id }
            chips = chips.map { balanced[it.id] ?: it }
        }
    }
}
