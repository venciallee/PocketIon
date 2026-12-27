package dev.antigravity.shared.model

private const val AUTOMATION_COMMAND = "/automation"
private const val STORED_AUTOMATION_TITLE = "New Automation"

public val PendingDraftConversation.isAutomation: Boolean
    get() = workflowCommand.equals(AUTOMATION_COMMAND, ignoreCase = true)

public fun PendingDraftConversation.barTitle(language: AppLanguage): String = shownTitle(title, language)

/** What is stored until a conversation has a name is a mark for the code that sends it, not a word for people. */
public fun shownTitle(stored: String, language: AppLanguage): String = when (stored) {
    STORED_AUTOMATION_TITLE -> UeWords.newAutomation(language)
    CascadeSummaryTitleResolver.PLACEHOLDER_TITLE -> UeWords.newConversation(language)
    else -> stored
}

/** What stands in the middle of a page nobody has written in yet. */
public sealed interface NewPageMiddle {
    public data object Automation : NewPageMiddle

    public data object Conversation : NewPageMiddle

    public data class ComputerOffline(val name: String, val canPickAnother: Boolean) : NewPageMiddle

    public data object NoInternet : NewPageMiddle

    /** Nothing can be sent now, and looking again may change that. */
    public val canRetry: Boolean
        get() = this is ComputerOffline || this is NoInternet

    public fun title(language: AppLanguage): String = when (this) {
        Automation -> UeWords.whatToRun(language)
        Conversation -> UeWords.whatToBuild(language)
        is ComputerOffline -> UeWords.isOffline(name, language)
        NoInternet -> UeWords.noInternet(language)
    }

    /** null: the title says it all. */
    public fun line(language: AppLanguage): String? = when (this) {
        Automation -> UeWords.agentSetsItUp(language)
        Conversation -> null
        is ComputerOffline -> if (canPickAnother) UeWords.sendWhenItIsBackOrPick(language) else UeWords.sendWhenItIsBack(language)
        NoInternet -> UeWords.sendWhenOnline(language)
    }

    public companion object {
        /** [computers] is how many can be picked below, the one that is picked included. */
        public fun of(
            draft: PendingDraftConversation,
            isComputerOffline: Boolean,
            hasInternet: Boolean,
            computerName: String,
            computers: Int,
        ): NewPageMiddle = when {
            isComputerOffline && !hasInternet -> NoInternet
            isComputerOffline -> ComputerOffline(name = computerName, canPickAnother = computers > 1)
            draft.isAutomation -> Automation
            else -> Conversation
        }
    }
}
