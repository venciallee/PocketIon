package dev.antigravity.shared.domain

import dev.antigravity.shared.protocol.SkillInventory
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Text format of the saved skill lists, the same on iOS and Android. */
public object StoredSkillLists {
    private val json = Json { ignoreUnknownKeys = true }

    public fun write(inventories: List<SkillInventory>): String = json.encodeToString(inventories)

    /**
     * Returns no lists when [raw] is damaged: they are only a copy of what the computer has, so the next open
     * downloads them again.
     */
    public fun read(raw: String?): List<SkillInventory> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            json.decodeFromString<List<SkillInventory>>(raw)
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }
}
