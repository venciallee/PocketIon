package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals

class ConversationStateTest {

    private fun summary(
        status: CortexStepStatus = CortexStepStatus.DONE,
        isUnread: Boolean = false,
        backgroundTaskCount: Int = 0,
        hasRunningSubagents: Boolean = false,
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
}
