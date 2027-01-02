package dev.antigravity.shared.model

/**
 * State of Home's Approve button derived from the three per-item counts:
 * - `now`: approvable asks whose computer can be reached right now
 * - `later`: approvable asks whose computer cannot be reached right now
 * - `other`: questions or asks waiting for a status check (`approvalNeedsCheck`)
 *
 * Kept in step with the Swift copy (`AntigravityData` `HomeApproveButtonState`).
 */
public sealed interface HomeApproveButtonState {
    /** Nothing can be batch-approved (only questions or status checks, or empty). */
    public data object Hidden : HomeApproveButtonState

    /** At least one ask can go now. */
    public data class Solid(public val label: String) : HomeApproveButtonState

    /** Approvable asks exist, but none of their computers can be reached right now. */
    public data class Off(public val label: String) : HomeApproveButtonState

    public val isVisible: Boolean
        get() = this != Hidden

    public val isOff: Boolean
        get() = this is Off

    public val labelOrNull: String?
        get() = when (this) {
            Hidden -> null
            is Solid -> label
            is Off -> label
        }
}

/**
 * Prioritized reason why offline asks cannot be approved right now.
 *
 * Priority order: no internet -> sign-in needed -> single computer offline -> multiple computers offline.
 */
public sealed interface HomeApproveOfflineReason {
    public data object NoInternet : HomeApproveOfflineReason
    public data object SignInNeeded : HomeApproveOfflineReason
    public data class ComputerOffline(public val name: String?) : HomeApproveOfflineReason
    public data class ComputersOffline(public val count: Int) : HomeApproveOfflineReason

    public val needsSignIn: Boolean
        get() = this is SignInNeeded

    /** Short reason phrase used in sheet notes and accessibility values. */
    public fun shortText(language: AppLanguage = AppLanguage.ENGLISH): String = when (this) {
        NoInternet -> UeWords.noInternet(language)
        SignInNeeded -> UeWords.signInNeeded(language)
        is ComputerOffline -> ComputerWords.isOffline(name, language)
        is ComputersOffline -> UeWords.computersOffline(count, language)
    }

    /** Full two-sentence toast / VoiceOver / TalkBack explanation (`approveLater`). */
    public fun toastText(language: AppLanguage = AppLanguage.ENGLISH): String =
        UeWords.approveLater(shortText(language), language)

    /** Note shown above the full-width button inside the Waiting sheet. */
    public fun sheetNote(
        laterCount: Int,
        hasNow: Boolean,
        language: AppLanguage = AppLanguage.ENGLISH,
    ): String {
        val reason = shortText(language)
        if (!hasNow || laterCount <= 0) return reason
        return "$reason · ${UeWords.moreLater(laterCount, language)}"
    }
}

/** Copy and dot state for the folded `N more …` row under Needs you. */
public data class HomeWaitingOverflow(
    public val primary: String,
    public val offlineSuffix: String?,
    public val isAllOffline: Boolean,
) {
    public val fullText: String
        get() = if (offlineSuffix != null) "$primary · $offlineSuffix" else primary
}

/**
 * Throttles repeat toasts when tapping an Off Approve button to once per [cooldownMs] (`Wait.hintAgain`, 30 s),
 * unless the reason changes.
 */
public class HomeOffApproveThrottle(
    private val cooldownMs: Long = UeSpec.Wait.HINT_AGAIN,
) {
    private var lastReason: HomeApproveOfflineReason? = null
    private var lastShownAtMs: Long? = null

    /** Returns `true` when the visual toast should be shown now. */
    public fun shouldShowToast(reason: HomeApproveOfflineReason, nowMs: Long): Boolean {
        val prevReason = lastReason
        val prevAt = lastShownAtMs
        if (prevReason == reason && prevAt != null && (nowMs - prevAt) < cooldownMs) {
            return false
        }
        lastReason = reason
        lastShownAtMs = nowMs
        return true
    }

    public fun reset() {
        lastReason = null
        lastShownAtMs = null
    }
}

/**
 * The words on Home's two list buttons (`Approve all`, `Mark all read`) in every state.
 *
 * The label is true: it says "all" only when every conversation of the list can be approved, and
 * how many when some of them need an answer instead. Kept in step with the Swift copy.
 */
public object HomeListActionLabel {
    /**
     * Pure button state & label from the three per-item counts (`now`, `later`, `other`):
     * - `now > 0`: solid (`Approve all` / `Approve` / `Approve n`)
     * - `now == 0 && later > 0`: off (`Approve all` / `Approve` / `Approve n`)
     * - `now == 0 && later == 0`: hidden
     */
    public fun approveButton(
        now: Int,
        later: Int,
        other: Int,
        language: AppLanguage = AppLanguage.ENGLISH,
    ): HomeApproveButtonState {
        val n = now.coerceAtLeast(0)
        val l = later.coerceAtLeast(0)
        val o = other.coerceAtLeast(0)
        val total = n + l + o
        return when {
            n > 0 -> HomeApproveButtonState.Solid(approve(approvable = n, total = total, language = language))
            l > 0 -> HomeApproveButtonState.Off(approve(approvable = l, total = total, language = language))
            else -> HomeApproveButtonState.Hidden
        }
    }

    /** [approvable] of the [total] conversations that wait can be approved with one tap. */
    public fun approve(
        approvable: Int,
        total: Int,
        language: AppLanguage = AppLanguage.ENGLISH,
    ): String = when {
        total == 1 -> language.t("Approve", "批准")
        approvable == total -> UeWords.approveAll(language)
        else -> language.t("Approve $approvable", "批准 $approvable 项")
    }

    /** First true reason why offline asks cannot go now. */
    public fun offlineReason(
        isNetworkReachable: Boolean,
        needsSignIn: Boolean,
        offlineComputerNames: List<String?>,
    ): HomeApproveOfflineReason = when {
        !isNetworkReachable -> HomeApproveOfflineReason.NoInternet
        needsSignIn -> HomeApproveOfflineReason.SignInNeeded
        offlineComputerNames.size >= 2 -> HomeApproveOfflineReason.ComputersOffline(offlineComputerNames.size)
        else -> HomeApproveOfflineReason.ComputerOffline(offlineComputerNames.firstOrNull())
    }

    /** Overflow row copy & dot state for folded rows under Needs you. */
    public fun waitingOverflow(
        total: Int,
        offline: Int,
        language: AppLanguage = AppLanguage.ENGLISH,
    ): HomeWaitingOverflow {
        val clampedTotal = total.coerceAtLeast(0)
        val clampedOffline = offline.coerceIn(0, clampedTotal)
        return when {
            clampedTotal > 0 && clampedOffline == clampedTotal -> HomeWaitingOverflow(
                primary = UeWords.moreOffline(clampedTotal, language),
                offlineSuffix = null,
                isAllOffline = true,
            )
            clampedOffline > 0 -> HomeWaitingOverflow(
                primary = UeWords.moreWaiting(clampedTotal, language),
                offlineSuffix = UeWords.waitingOffline(clampedOffline, language),
                isAllOffline = false,
            )
            else -> HomeWaitingOverflow(
                primary = UeWords.moreWaiting(clampedTotal, language),
                offlineSuffix = null,
                isAllOffline = false,
            )
        }
    }

    /** Multi-computer offline row prefix (`Mac Studio offline` / `Mac Studio 离线`). */
    public fun whatOffline(rawComputer: String?, language: AppLanguage = AppLanguage.ENGLISH): String =
        ComputerWords.fill(UeWords.whatOffline(ComputerWords.PLACE, language), rawComputer, language)

    /**
     * Orders waiting rows: what can be answered now first, then offline rows, preserving relative order
     * in each group. When [freezeOrder] is true (finger down) or [keptIds] is non-empty (approvals running),
     * existing rows keep their [heldOrder] positions while newly arrived rows append at the end.
     */
    public fun orderedWaitingIds(
        liveIds: List<String>,
        offlineIds: Set<String>,
        heldOrder: List<String> = emptyList(),
        keptIds: Set<String> = emptySet(),
        freezeOrder: Boolean = false,
    ): List<String> {
        val partitioned = buildList(liveIds.size) {
            for (id in liveIds) if (id !in offlineIds) add(id)
            for (id in liveIds) if (id in offlineIds) add(id)
        }
        if (heldOrder.isEmpty() || (!freezeOrder && keptIds.isEmpty())) {
            return partitioned
        }
        val liveSet = liveIds.toHashSet()
        val seen = HashSet<String>(maxOf(heldOrder.size, partitioned.size))
        return buildList(maxOf(heldOrder.size, partitioned.size)) {
            for (id in heldOrder) {
                if ((id in liveSet || id in keptIds) && seen.add(id)) {
                    add(id)
                }
            }
            for (id in partitioned) {
                if (seen.add(id)) {
                    add(id)
                }
            }
        }
    }

    /** Spoken summary after a partial batch when some rows still wait. */
    public fun batchPartialAnnouncement(
        approved: Int,
        remaining: Int,
        language: AppLanguage = AppLanguage.ENGLISH,
    ): String = language.t(
        "$approved approved. $remaining still wait.",
        "已批准 $approved 项，还有 $remaining 项等待。",
    )

    /** While the approvals go through: [done] of [of] have an answer. */
    public fun busy(
        done: Int,
        of: Int,
        language: AppLanguage = AppLanguage.ENGLISH,
    ): String = language.t("$done of $of", "$done / $of")

    /** All of them went through. */
    public fun through(language: AppLanguage = AppLanguage.ENGLISH): String =
        language.t("Approved", "已批准")

    public fun markAllRead(language: AppLanguage = AppLanguage.ENGLISH): String =
        language.t("Mark all read", "全部标为已读")

    /** After Mark all read, while the dots go out. */
    public fun read(language: AppLanguage = AppLanguage.ENGLISH): String =
        language.t("Read", "已读")
}
