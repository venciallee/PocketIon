package dev.antigravity.shared.domain

import dev.antigravity.shared.model.UeSpec

/** What the app knows about a computer. It changes every few seconds while a conversation runs. */
public enum class HostFact { ONLINE, BEHIND, LATE, TRYING, OFFLINE }

/** What is drawn. CATCHING_UP has the halo and no word yet. */
public enum class HostShown { ONLINE, CATCHING_UP, SYNCING, DELAYED, TRYING, OFFLINE }

/**
 * Decides what of a computer's state is shown, so that the capsule doesn't follow every background check.
 * Pure: [next] takes a fact and the time and gives the new state. [wakeAtMs] is when to ask again without a new fact, or null.
 * Keep one per computer. Swift twin: `HostStatusSettler.swift`, same cases.
 */
public data class HostStatusSettler(
    public val shown: HostShown? = null,
    public val wakeAtMs: Long? = null,
    private val behindSince: Long? = null,
    private val onlineSince: Long? = null,
    private val lostSince: Long? = null,
    private val ringSince: Long? = null,
) {
    public fun next(fact: HostFact, now: Long): HostStatusSettler {
        // A ring that shows stays for a moment, whatever comes next.
        val ringEnd = ringSince?.plus(HOLD_MS)
        if (shown == HostShown.TRYING && fact != HostFact.TRYING && ringEnd != null && now < ringEnd) return copy(wakeAtMs = ringEnd)

        return when (fact) {
            HostFact.OFFLINE, HostFact.TRYING -> {
                val target = if (fact == HostFact.OFFLINE) HostShown.OFFLINE else HostShown.TRYING
                val since = lostSince ?: now
                val atOnce = shown == null || shown == HostShown.OFFLINE || shown == HostShown.TRYING
                if (atOnce || now - since >= SHOW_MS) {
                    HostStatusSettler(target, lostSince = since, ringSince = if (target == HostShown.TRYING) ringSince ?: now else null)
                } else {
                    copy(wakeAtMs = since + SHOW_MS, lostSince = since, onlineSince = null)
                }
            }
            HostFact.ONLINE -> {
                val since = onlineSince ?: now
                val hasWord = shown == HostShown.SYNCING || shown == HostShown.DELAYED
                if (hasWord && now - since < SAY_MS) {
                    copy(wakeAtMs = since + SAY_MS, onlineSince = since, lostSince = null)
                } else {
                    HostStatusSettler(HostShown.ONLINE)
                }
            }
            HostFact.BEHIND, HostFact.LATE -> {
                val since = behindSince ?: now
                val waited = now - since
                val state = when {
                    shown == HostShown.DELAYED -> HostShown.DELAYED
                    fact == HostFact.LATE && waited >= LATE_MS -> HostShown.DELAYED
                    shown == HostShown.SYNCING || waited >= SAY_MS -> HostShown.SYNCING
                    shown == HostShown.ONLINE -> HostShown.ONLINE
                    else -> HostShown.CATCHING_UP
                }
                val wake = when {
                    state == HostShown.DELAYED -> null
                    state != HostShown.SYNCING -> since + SAY_MS
                    fact == HostFact.LATE -> since + LATE_MS
                    else -> null
                }
                HostStatusSettler(state, wakeAtMs = wake, behindSince = since)
            }
        }
    }

    public companion object {
        public const val SHOW_MS: Long = UeSpec.Wait.SHOW
        public const val SAY_MS: Long = UeSpec.Wait.SAY
        public const val LATE_MS: Long = UeSpec.Wait.WAY_OUT
        public const val HOLD_MS: Long = UeSpec.Wait.HOLD
    }
}
