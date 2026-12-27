package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals

class ConversationStateTest {

    private fun summary(
        status: CortexStepStatus = CortexStepStatus.DONE,
        isUnread: Boolean = false,
        backgroundTaskCount: Int = 0,
        hasRunningSubagents: Boolean = false,
        pendingInteractionTitle: String? = null,
    ): CascadeSummary = CascadeSummary(
        cascadeId = "cascade-001",
        title = "Rate limiter for transfers",
        projectSlug = "ledger-svc",
        workspaceUri = "file:///Users/dev/ledger-svc",
        status = status,
        stepCount = 412,
        isUnread = isUnread,
        backgroundTaskCount = backgroundTaskCount,
        hasRunningSubagents = hasRunningSubagents,
        pendingInteractionTitle = pendingInteractionTitle,
    )

    @Test
    fun everyPhaseHasItsState() {
        val states = LiveProgressPhase.entries.associateWith { it.conversationState() }
        assertEquals(
            mapOf(
                LiveProgressPhase.RUNNING to UeConversationState.RUNNING,
                LiveProgressPhase.WAITING_APPROVAL to UeConversationState.NEEDS_YOU,
                LiveProgressPhase.COMPLETED to UeConversationState.READ,
                LiveProgressPhase.UNREAD to UeConversationState.UNREAD,
                LiveProgressPhase.FAILED to UeConversationState.FAILED,
            ),
            states,
        )
    }

    @Test
    fun withoutAConnectionOnlyWhatGoesOnIsUnknown() {
        val states = LiveProgressPhase.entries.associateWith { it.conversationState(isConnected = false) }
        assertEquals(
            mapOf(
                LiveProgressPhase.RUNNING to UeConversationState.NOT_CONNECTED,
                LiveProgressPhase.WAITING_APPROVAL to UeConversationState.NOT_CONNECTED,
                LiveProgressPhase.COMPLETED to UeConversationState.READ,
                LiveProgressPhase.UNREAD to UeConversationState.UNREAD,
                LiveProgressPhase.FAILED to UeConversationState.FAILED,
            ),
            states,
        )
    }

    @Test
    fun aConversationSaysTheFirstThatIsTrue() {
        assertEquals(UeConversationState.NEEDS_YOU, summary(CortexStepStatus.WAITING, isUnread = true).conversationState())
        assertEquals(UeConversationState.NEEDS_YOU, summary(CortexStepStatus.BLOCKED).conversationState())
        assertEquals(UeConversationState.RUNNING, summary(CortexStepStatus.IN_PROGRESS, isUnread = true).conversationState())
        assertEquals(UeConversationState.RUNNING, summary(CortexStepStatus.PENDING).conversationState())
        assertEquals(UeConversationState.RUNNING, summary(isUnread = true, backgroundTaskCount = 1).conversationState())
        assertEquals(UeConversationState.RUNNING, summary(hasRunningSubagents = true).conversationState())
        assertEquals(UeConversationState.FAILED, summary(CortexStepStatus.ERROR, isUnread = true).conversationState())
        assertEquals(UeConversationState.UNREAD, summary(isUnread = true).conversationState())
        assertEquals(UeConversationState.READ, summary().conversationState())
        assertEquals(UeConversationState.READ, summary(CortexStepStatus.CANCELLED).conversationState())
    }

    @Test
    fun aFailureThatWasOpenedHasNoDotAnyMoreAsInTheLists() {
        val opened = summary(CortexStepStatus.ERROR)
        assertEquals(UeConversationState.READ, opened.conversationState())
        assertEquals(null, SidebarTaskStatusHelper.classifyConversation(status = opened.status, isUnread = opened.isUnread))
    }

    @Test
    fun aHelperThatStillAsksOrWorksCountsAfterAFailure() {
        for (status in listOf(CortexStepStatus.ERROR, CortexStepStatus.CANCELLED)) {
            val asks = summary(status, isUnread = true, pendingInteractionTitle = "Run the tests")
            assertEquals(UeConversationState.NEEDS_YOU, asks.conversationState())
            assertEquals(UeConversationState.RUNNING, summary(status, hasRunningSubagents = true).conversationState())
        }
        assertEquals(UeConversationState.FAILED, summary(CortexStepStatus.ERROR, isUnread = true, pendingInteractionTitle = " ").conversationState())
    }

    @Test
    fun theListsAndTheWidgetsSayTheSame() {
        fun CascadeSummary.inTheLists(isConnected: Boolean) = SidebarTaskStatusHelper.classifyConversation(
            status = status,
            pendingInteractionTitle = pendingInteractionTitle,
            isUnread = isUnread,
            isBackgroundWorking = isBackgroundWorking,
            hasRunningSubagents = hasRunningSubagents,
            isConnected = isConnected,
        )
        val filters = mapOf(
            UeConversationState.NEEDS_YOU to SidebarQuickStatusFilter.WAITING,
            UeConversationState.RUNNING to SidebarQuickStatusFilter.RUNNING,
            UeConversationState.FAILED to SidebarQuickStatusFilter.FAILED,
            UeConversationState.UNREAD to SidebarQuickStatusFilter.UNREAD_DONE,
        )
        val flags = listOf(true, false)
        for (status in CortexStepStatus.entries) for (isUnread in flags) for (hasHelpers in flags) for (asks in flags) for (isConnected in flags) {
            val summary = summary(
                status = status,
                isUnread = isUnread,
                hasRunningSubagents = hasHelpers,
                pendingInteractionTitle = "Run the tests".takeIf { asks },
            )
            assertEquals(
                filters[summary.conversationState(isConnected)],
                summary.inTheLists(isConnected),
                "$status, unread $isUnread, helpers $hasHelpers, asks $asks, connected $isConnected",
            )
        }
    }

    @Test
    fun aConversationOnAComputerThatIsOffline() {
        assertEquals(UeConversationState.NOT_CONNECTED, summary(CortexStepStatus.WAITING).conversationState(isConnected = false))
        assertEquals(UeConversationState.NOT_CONNECTED, summary(CortexStepStatus.IN_PROGRESS).conversationState(isConnected = false))
        assertEquals(UeConversationState.FAILED, summary(CortexStepStatus.ERROR, isUnread = true).conversationState(isConnected = false))
        assertEquals(UeConversationState.UNREAD, summary(isUnread = true).conversationState(isConnected = false))
        assertEquals(UeConversationState.READ, summary().conversationState(isConnected = false))
    }

    @Test
    fun theMarkIsGreyOnlyWithoutAConnectionAndWithoutADot() {
        val grey = UeConversationState.entries.filter { it.hasGreyMark(isConnected = false) }
        assertEquals(listOf(UeConversationState.RUNNING, UeConversationState.READ, UeConversationState.NOT_CONNECTED), grey)
        assertEquals(emptyList(), UeConversationState.entries.filter { it.hasGreyMark(isConnected = true) })
    }

    /** The same table as `ConversationStatusNotesTests.swift`. */
    @Test
    fun theComputersLineKeepsOnlyWhatItAddsToTheState() {
        val lines = mapOf(
            "Done · New reply · 18 steps" to null,
            "Done · New reply" to null,
            "Running · Step 3" to null,
            "Running..." to null,
            "Idle · 1 step" to null,
            "" to null,
            "Done · Load test passed" to "Load test passed",
            "Running in cloud · Step 2 of 5" to null,
            "Queued · Waiting for network" to "Waiting for network",
        )
        assertEquals(lines, lines.mapValues { (line, _) -> statusNotesOf(line) })
    }

    /** The same tables as `ConversationNoteTests.swift`. */
    @Test
    fun waitingStoppedAndDeniedHaveWordsOfTheirOwn() {
        val notes = mapOf(
            "Queued · Waiting to start" to ("Queued" to "已排队"),
            "Queued · Will send when back online" to ("Queued" to "已排队"),
            "Stopped · 12 steps" to ("Stopped" to "已停止"),
            "Denied · Awaiting instructions" to ("Denied" to "已拒绝"),
            "Done · 6 files changed" to ("6 files changed" to "6 files changed"),
            "Done · 18 steps" to (null to null),
            "" to (null to null),
        )
        assertEquals(
            notes,
            notes.mapValues { (line, _) -> statusNoteOf(line, AppLanguage.ENGLISH) to statusNoteOf(line, AppLanguage.ZH_HANS) },
        )
    }

    @Test
    fun aRunningConversationSaysThatItWaitsOnlyWhenItDoes() {
        val work = mapOf(
            "Queued · Will send when back online" to "已排队",
            "Running · Step 3" to "正在处理…",
            "" to "正在处理…",
            "Stopped · 12 steps" to "正在处理…",
            "Denied · Awaiting instructions" to "正在处理…",
            "Reading the settings pages" to "Reading the settings pages",
            "Stopped the old server" to "Stopped the old server",
        )
        assertEquals(work, work.mapValues { (line, _) -> workOf(line, AppLanguage.ZH_HANS) })
    }
}
