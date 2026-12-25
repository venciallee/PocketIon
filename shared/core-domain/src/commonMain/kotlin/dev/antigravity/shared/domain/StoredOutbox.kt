package dev.antigravity.shared.domain

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray

/**
 * Reads stored messages one by one when the whole list cannot be read, so that a single unreadable message never
 * takes the others with it. The next write replaces the file, so `onDamaged` has to keep a copy of the text.
 */
public object StoredOutbox {
    /** Where to keep the copy of a damaged [fileName]. */
    public fun damagedCopyName(fileName: String): String = "$fileName.damaged"

    public fun readMessages(raw: String, onDamaged: (String) -> Unit): List<DurableOutboxEntry> =
        read(DurableOutboxEntry.serializer(), raw, onDamaged)

    public fun readFailedSends(raw: String, onDamaged: (String) -> Unit): List<FailedSendRequest> =
        read(FailedSendRequest.serializer(), raw, onDamaged)

    private fun <T> read(serializer: KSerializer<T>, raw: String, onDamaged: (String) -> Unit): List<T> {
        if (raw.isBlank()) return emptyList()
        decodeOrNull { json.decodeFromString(ListSerializer(serializer), raw) }?.let { return it }
        onDamaged(raw)
        val items = decodeOrNull { json.parseToJsonElement(raw) } as? JsonArray ?: return emptyList()
        return items.mapNotNull { item -> decodeOrNull { json.decodeFromJsonElement(serializer, item) } }
    }

    private inline fun <T> decodeOrNull(decode: () -> T): T? = try {
        decode()
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
}
