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

    private val words = Regex(
        listOf(
            """\b(automations?|scheduled?|schedules|cron|hourly|daily|nightly|weekly|monthly)\b""",
            """\bevery (hour|day|night|morning|evening|week|weekday|month|mon|tues|wednes|thurs|fri|satur|sun|\d)""",
            "自动化|定时|每天|每日|每晚|每周|每月|每小时|每个工作日|每隔",
        ).joinToString("|"),
        RegexOption.IGNORE_CASE,
    )

    /** The ones of [automations] that [prose] names by title or id. */
    public fun named(prose: String, automations: List<AutomationItem>, maxCount: Int = 2): List<AutomationItem> {
        if (prose.isBlank() || automations.isEmpty()) return emptyList()
        val said = prose.lowercase()
        return automations.asSequence()
            .filter { item ->
                val title = item.title.trim().lowercase()
                (item.id.length >= LEAST_ID_LENGTH && item.id.lowercase() in said) ||
                    (title.length >= LEAST_TITLE_LENGTH && title in said)
            }
            .distinctBy { it.id }
            .take(maxCount)
            .toList()
    }

    /** Without those an earlier reply named already: there is one card for each automation, never one further down. */
    public fun newlyNamed(
        prose: String,
        stepIndex: Int,
        automations: List<AutomationItem>,
        steps: () -> List<CascadeStep>,
    ): List<AutomationItem> {
        val found = named(prose, automations)
        if (found.isEmpty()) return emptyList()
        val earlier = steps().filter { it.stepIndex < stepIndex }.mapNotNull { it.finalReplyText }
        return found.filter { item -> earlier.none { named(it, listOf(item)).isNotEmpty() } }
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
