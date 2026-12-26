package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.SkillSummary
import dev.antigravity.shared.model.SlashCommandCatalog
import dev.antigravity.shared.model.SlashCommandItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/** How old a saved skill list may be before the computer is asked again. */
public enum class SkillRead(internal val maxAgeMs: Long?) {
    /** Uses what is saved and never asks the computer. For everything the user did not ask for: a download is several MB. */
    SAVED_ONLY(null),

    /** The user opened a list that shows skills. */
    OPENED(10 * 60_000L),

    /** The user asked for a refresh. */
    REFRESH(0L),
}

/**
 * What the app shows from the answers of one computer. `/` fills [slashCommands] with the light `GetSlashCommands`
 * list. The plugins page fills everything with `GetAllSkills`, which holds the full text of every skill (several
 * MB); this keeps names, short descriptions, and paths only.
 */
@Serializable
public data class SkillInventory(
    public val hostKey: String,
    public val workspaceUris: List<String> = emptyList(),
    public val skills: List<SkillSummary> = emptyList(),
    public val slashCommands: List<SlashCommandItem> = emptyList(),
    public val fetchedAtMs: Long = 0L,
    /** When the light list last filled [slashCommands]; 0 when it did not, or when that list counts as old. */
    public val slashListedAtMs: Long = 0L,
) {
    /** False when only `/` was opened, so [skills] is not known and must not be shown as "no skills". */
    internal val hasSkillList: Boolean get() = fetchedAtMs > 0L || skills.isNotEmpty()

    /** The part that is also valid in another workspace on the same computer. */
    internal fun withoutWorkspaceSkills(): SkillInventory = copy(
        workspaceUris = emptyList(),
        skills = skills.filterNot { it.scope.equals("Workspace", ignoreCase = true) },
        slashCommands = SlashCommandCatalog.reusableInOtherWorkspace(slashCommands),
    )
}

/** What was true when a download started; [SkillInventoryCache.remember] compares it with the moment it ends. */
public data class SkillDownloadTicket(internal val clearCount: Long, internal val expireCount: Long)

/**
 * The one place where downloaded skill lists live. The `/` list and the plugins page both read from it, it
 * outlives reconnects, and [save] keeps it across app starts.
 */
public class SkillInventoryCache(
    private val load: suspend () -> List<SkillInventory> = { emptyList() },
    private val save: suspend (List<SkillInventory>) -> Unit = {},
    private val nowMs: () -> Long = ::currentTimeMillis,
) {
    private val mutex = Mutex()
    private val downloadLocks = mutableMapOf<String, Mutex>()
    private var entries: List<SkillInventory>? = null
    private var clearCount = 0L
    private val expireCounts = mutableMapOf<String, Long>()

    /** The list for exactly these workspaces. Without workspaces, any list of the computer has the answer. */
    public suspend fun find(hostKey: String, workspaceUris: List<String>): SkillInventory? = mutex.withLock {
        findLocked(hostKey, workspaceUris)
    }

    /** [find], or else the skills that another workspace on the same computer shares with this one. */
    public suspend fun bestKnown(hostKey: String, workspaceUris: List<String>): SkillInventory? = mutex.withLock {
        findLocked(hostKey, workspaceUris) ?: sharedLocked(hostKey)
    }

    public suspend fun isRecent(hostKey: String, workspaceUris: List<String>, read: SkillRead): Boolean {
        val found = find(hostKey, workspaceUris) ?: return false
        return isRecent(found, read)
    }

    internal fun isRecent(inventory: SkillInventory, read: SkillRead): Boolean = isRecent(inventory.fetchedAtMs, read)

    private fun isRecent(savedAtMs: Long, read: SkillRead): Boolean {
        val maxAgeMs = read.maxAgeMs ?: return true
        return nowMs() - savedAtMs in 0 until maxAgeMs
    }

    /** What `/` can show before the computer answers, or null when nothing is saved for this computer. */
    public suspend fun bestKnownSlashCommands(hostKey: String, workspaceUris: List<String>): List<SlashCommandItem>? =
        mutex.withLock {
            val lists = loadedLocked().filter { it.hostKey == hostKey && it.slashCommands.isNotEmpty() }
            val exact = lists.firstOrNull { it.isFor(hostKey, workspaceUris) }
            val newest = lists.maxByOrNull { maxOf(it.fetchedAtMs, it.slashListedAtMs) }
            (exact ?: newest?.withoutWorkspaceSkills())?.slashCommands?.takeIf { it.isNotEmpty() }
        }

    /** The light list for exactly these workspaces, while it is new enough for [read]. */
    internal suspend fun recentSlashCommands(
        hostKey: String,
        workspaceUris: List<String>,
        read: SkillRead,
    ): List<SlashCommandItem>? = mutex.withLock {
        loadedLocked()
            .firstOrNull { it.isFor(hostKey, workspaceUris) && it.slashListedAtMs > 0L }
            ?.takeIf { isRecent(it.slashListedAtMs, read) }
            ?.slashCommands
    }

    /** Take one before a download and give it to [remember]. */
    public suspend fun ticket(hostKey: String): SkillDownloadTicket = mutex.withLock { ticketLocked(hostKey) }

    /**
     * Saves a downloaded list. It is dropped when the user signed out during the download, and counts as old
     * when a plugin changed during it.
     */
    public suspend fun remember(inventory: SkillInventory, ticket: SkillDownloadTicket): Unit = change { current ->
        val now = ticketLocked(inventory.hostKey)
        if (ticket.clearCount != now.clearCount) return@change current
        val saved = if (ticket == now) inventory else inventory.copy(fetchedAtMs = 0L)
        (listOf(saved) + current.filterNot { it.isFor(saved.hostKey, saved.workspaceUris) }).take(MAX_SAVED_LISTS)
    }

    /** Saves the light list of `/`. The skills of the plugins page and their age stay as they are. */
    public suspend fun rememberSlashCommands(
        hostKey: String,
        workspaceUris: List<String>,
        commands: List<SlashCommandItem>,
        ticket: SkillDownloadTicket,
    ): Unit = change { current ->
        val now = ticketLocked(hostKey)
        if (ticket.clearCount != now.clearCount) return@change current
        val known = current.firstOrNull { it.isFor(hostKey, workspaceUris) }
            ?: SkillInventory(hostKey = hostKey, workspaceUris = workspaceUris.sorted())
        val updated = known.copy(slashCommands = commands, slashListedAtMs = if (ticket == now) nowMs() else 0L)
        (listOf(updated) + current.filterNot { it.isFor(hostKey, workspaceUris) }).take(MAX_SAVED_LISTS)
    }

    /** Keeps the lists on screen but makes the next open download again, for example after a plugin changed. */
    public suspend fun expire(hostKey: String): Unit = change { current ->
        expireCounts[hostKey] = (expireCounts[hostKey] ?: 0L) + 1
        current.map { if (it.hostKey == hostKey) it.copy(fetchedAtMs = 0L, slashListedAtMs = 0L) else it }
    }

    public suspend fun forgetHosts(hostKeys: Set<String>): Unit = change { current ->
        current.filterNot { it.hostKey in hostKeys }
    }

    public suspend fun clear() {
        mutex.withLock {
            clearCount += 1
            entries = emptyList()
            save(emptyList())
        }
    }

    internal fun currentTimeMs(): Long = nowMs()

    /** Runs one download per computer at a time, so a second screen can use the answer of the first. */
    internal suspend fun <T> oneDownloadAtATime(hostKey: String, download: suspend () -> T): T {
        val lock = mutex.withLock { downloadLocks.getOrPut(hostKey) { Mutex() } }
        return lock.withLock { download() }
    }

    private suspend fun change(update: (List<SkillInventory>) -> List<SkillInventory>) {
        mutex.withLock {
            val before = loadedLocked()
            val after = update(before)
            if (after == before) return@withLock
            entries = after
            try {
                save(after)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // For example a full disk. The list works from memory; only the next app start downloads it again.
            }
        }
    }

    private fun ticketLocked(hostKey: String) = SkillDownloadTicket(clearCount, expireCounts[hostKey] ?: 0L)

    private suspend fun loadedLocked(): List<SkillInventory> =
        entries ?: load().take(MAX_SAVED_LISTS).also { entries = it }

    private suspend fun findLocked(hostKey: String, workspaceUris: List<String>): SkillInventory? {
        val exact = loadedLocked().firstOrNull { it.hasSkillList && it.isFor(hostKey, workspaceUris) }
        if (workspaceUris.isNotEmpty()) return exact
        return listOfNotNull(exact, sharedLocked(hostKey)).maxByOrNull { it.fetchedAtMs }
    }

    private suspend fun sharedLocked(hostKey: String): SkillInventory? = loadedLocked()
        .filter { it.hostKey == hostKey && it.hasSkillList }
        .maxByOrNull { it.fetchedAtMs }
        ?.withoutWorkspaceSkills()

    private fun SkillInventory.isFor(hostKey: String, workspaceUris: List<String>): Boolean =
        this.hostKey == hostKey && this.workspaceUris == workspaceUris.sorted()

    public companion object {
        public const val MAX_SAVED_LISTS: Int = 6
    }
}
