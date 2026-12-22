package dev.antigravity.android.core.platform

import android.content.Context
import dev.antigravity.shared.model.LiveQueue
import dev.antigravity.shared.model.LiveQueueState
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Credential-free, atomic JSON file helper persisting [LiveQueueState] on Android so
 * cold-start Notification / Live Update taps can advance to the next card directly from disk
 * without waiting on the network.
 */
public class AndroidLiveQueueStore(
    private val storageDirectory: File,
    private val fileName: String = DEFAULT_FILE_NAME,
) {
    public constructor(context: Context) : this(
        storageDirectory = File(context.noBackupFilesDir ?: context.filesDir, DEFAULT_SUBDIR),
    )

    private val lock = Any()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    private fun targetFile(): File = File(storageDirectory, fileName)

    public fun load(): LiveQueueState? = synchronized(lock) {
        val file = targetFile()
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) null else json.decodeFromString<LiveQueueState>(raw)
        }.getOrNull()
    }

    public fun save(state: LiveQueueState): Boolean = synchronized(lock) {
        return runCatching {
            if (!storageDirectory.exists()) {
                storageDirectory.mkdirs()
            }
            val file = targetFile()
            val tmpFile = File(storageDirectory, "$fileName.tmp")
            val encoded = json.encodeToString(state)
            tmpFile.writeText(encoded, Charsets.UTF_8)
            if (!tmpFile.renameTo(file)) {
                file.writeText(encoded, Charsets.UTF_8)
                tmpFile.delete()
            }
            true
        }.getOrDefault(false)
    }

    public fun clear(): Unit = synchronized(lock) {
        runCatching {
            val file = targetFile()
            if (file.exists()) {
                file.delete()
            }
        }
    }

    /**
     * Loads the persisted queue from disk, advances focus to the next card via [LiveQueue.next],
     * persists the updated state, and returns it — all offline without touching the network.
     */
    public fun advanceNext(nowEpochMs: Long = System.currentTimeMillis()): LiveQueueState? = synchronized(lock) {
        val current = load() ?: return null
        val advanced = LiveQueue.next(state = current, nowEpochMs = nowEpochMs)
        save(advanced)
        return advanced
    }

    public companion object {
        public const val DEFAULT_SUBDIR: String = "pocketion_live_queue"
        public const val DEFAULT_FILE_NAME: String = "live_queue_state.v1.json"
    }
}
