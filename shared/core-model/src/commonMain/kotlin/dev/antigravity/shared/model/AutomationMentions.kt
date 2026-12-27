package dev.antigravity.shared.model

/**
 * Which automations a reply speaks of. No step says yet which one it made, so its text has to tell.
 *
 * Swift twin: `AutomationMentions.swift`.
 */
public object AutomationMentions {
    /** A shorter id or title is a word like any other. */
    private const val LEAST_ID_LENGTH = 6
    private const val LEAST_TITLE_LENGTH = 4
    private const val FIRST_OF_EAST_ASIA = '\u2E80'

    private val words = Regex(
        listOf(
            """\b(automations?|scheduled?|schedules|cron|hourly|daily|nightly|weekly|monthly)\b""",
            """\bevery (hour|day|night|morning|evening|week|weekday|month|mon|tues|wednes|thurs|fri|satur|sun|\d)""",
            "自动化|定时|每天|每日|每晚|每周|每月|每小时|每个工作日|每隔",
        ).joinToString("|"),
        RegexOption.IGNORE_CASE,
    )

    /**
     * The ones of [automations] that [prose] names by title or id. Two computers can have one with the same name and even
     * the same id, so only those of the computer the reply came from count.
     *
     * @param originInstanceUuid the computer of the conversation. [activeInstanceUuid] stands for it when it is empty, and
     *   for an automation that doesn't say where it runs
     */
    public fun named(
        prose: String,
        automations: List<AutomationItem>,
        originInstanceUuid: String?,
        activeInstanceUuid: String?,
        maxCount: Int = 2,
    ): List<AutomationItem> {
        if (prose.isBlank() || automations.isEmpty()) return emptyList()
        val computer = originInstanceUuid.orActiveComputer(activeInstanceUuid)
        return automations.asSequence()
            .filter { it.originInstanceUuid.orActiveComputer(activeInstanceUuid) == computer && isNamed(it, prose) }
            .distinctBy { it.id }
            .take(maxCount)
            .toList()
    }

    /** Whether [prose] names this one by title or id, on whatever computer it runs. */
    public fun isNamed(automation: AutomationItem, prose: String): Boolean {
        val id = automation.id
        val title = automation.title.trim()
        return (id.length >= LEAST_ID_LENGTH && prose.says(id)) || (title.length >= LEAST_TITLE_LENGTH && prose.says(title))
    }

    /** As words of its own: `Sync` is not named by "synchronized". */
    private fun String.says(name: String): Boolean {
        var at = indexOf(name, ignoreCase = true)
        while (at >= 0) {
            if (!isOneWord(getOrNull(at - 1), name.first()) && !isOneWord(name.last(), getOrNull(at + name.length))) return true
            at = indexOf(name, at + 1, ignoreCase = true)
        }
        return false
    }

    /** Chinese puts nothing between its words, so its characters never go on with a name. */
    private fun isOneWord(left: Char?, right: Char?): Boolean =
        listOf(left, right).all { it != null && it.isLetterOrDigit() && it < FIRST_OF_EAST_ASIA }

    /**
     * What [named] finds, without those an earlier reply named already: there is one card for each automation, never one
     * further down.
     */
    public fun newlyNamed(
        prose: String,
        stepIndex: Int,
        automations: List<AutomationItem>,
        originInstanceUuid: String?,
        activeInstanceUuid: String?,
        steps: () -> List<CascadeStep>,
    ): List<AutomationItem> {
        val found = named(prose, automations, originInstanceUuid, activeInstanceUuid)
        if (found.isEmpty()) return emptyList()
        val earlier = steps().filter { it.stepIndex < stepIndex }.mapNotNull { it.finalReplyText }
        return found.filter { item -> earlier.none { isNamed(item, it) } }
    }

    /**
     * Whether [prose] speaks of something that runs again and again, by itself. It may name an automation nobody here knows
     * yet.
     */
    public fun speaksOfOne(prose: String): Boolean = words.containsMatchIn(prose)
}

/** What the agent said in this step, when it is a reply and has any text. */
public val CascadeStep.finalReplyText: String?
    get() = plannerResponse?.response
        ?.takeIf { it.isNotEmpty() && (type == CortexStepType.PLANNER_RESPONSE || type == CortexStepType.NOTIFY_USER) }
