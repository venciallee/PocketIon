package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationMentions
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.finalReplyText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update

/**
 * An automation that the agent has just made is known only to its computer, and nobody has opened the Automations page
 * since. So when a finished reply speaks of one, that computer is asked for its list, once for each reply.
 *
 * Swift twin: `AntigravitySessionStore+NamedAutomations.swift`.
 */
internal class NamedAutomationsReader(
    private val known: () -> List<AutomationItem>,
    /** When the list of a computer was last asked for. */
    private val readAtMs: (computer: String) -> Long?,
    /** `false` when nobody could be asked. */
    private val ask: suspend (computer: String) -> Boolean,
    /**
     * The replies that were looked at, by computer. Whoever keeps the list forgets them when it loses the automations of
     * that computer, so that it is asked again.
     */
    private val lookedAt: MutableStateFlow<Map<String, Set<String>>>,
) {
    /**
     * Asks when a finished reply in [steps] names an automation that isn't known, or known only from a list that is older
     * than the reply. After an error the same reply doesn't ask again.
     */
    suspend fun look(steps: List<CascadeStep>, computer: String) {
        val replies = steps
            .filter { it.status == CortexStepStatus.DONE && it.finalReplyText != null }
            .associateBy(::keyOf)
        val before = lookedAt.getAndUpdate { it + (computer to it[computer].orEmpty() + replies.keys) }[computer].orEmpty()
        val unseen = replies - before
        if (unseen.isEmpty()) return
        val readAt = readAtMs(computer)
        val automations = known()
        val namesOne = unseen.values.any { reply ->
            val text = reply.finalReplyText.orEmpty()
            // One that is known on another computer counts, too: this computer may have its own.
            !isListNewer(readAt, reply) &&
                (AutomationMentions.speaksOfOne(text) || automations.any { AutomationMentions.isNamed(it, text) })
        }
        // Nobody was asked, so these replies may ask again once the computer is back.
        if (!namesOne) return
        var asked = true
        try {
            asked = ask(computer)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            asked = false
            throw cancelled
        } finally {
            if (!asked) lookedAt.update { it + (computer to it[computer].orEmpty() - unseen.keys) }
        }
    }

    private fun isListNewer(readAt: Long?, reply: CascadeStep): Boolean {
        val saidAt = reply.completedAtEpochMs.takeIf { it > 0L } ?: reply.createdAtEpochMs
        return readAt != null && saidAt > 0L && readAt - saidAt > CLOCK_TOLERANCE_MS
    }

    /** With what was said: after an undo another reply takes the same number. */
    private fun keyOf(reply: CascadeStep): String = "${reply.id}#${reply.finalReplyText.hashCode()}"

    private companion object {
        /** The clocks of phone and computer differ. A list has to be this much newer to count as newer. */
        const val CLOCK_TOLERANCE_MS = 300_000L
    }
}
