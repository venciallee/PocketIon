package dev.antigravity.shared.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReplyQuoteDomainTest {

    @Test
    fun quoteReplyToComposerTrimsIgnoresBlankAndDeduplicates() {
        val store = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        ).workspaceStore

        store.quoteReplyToComposer(passage = "   \n\t  ", chipId = "quote-blank")
        assertTrue(store.state.value.attachedComposerChips.isEmpty())

        store.quoteReplyToComposer(passage = "  Keep this invariant intact.  ", chipId = "quote-1")
        store.quoteReplyToComposer(passage = "Keep this invariant intact.", chipId = "quote-2")
        assertEquals(1, store.state.value.attachedComposerChips.size)
        val first = store.state.value.attachedComposerChips.single()
        assertEquals("quote-1", first.id)
        assertTrue(first.isReplyQuote)
        assertEquals("Keep this invariant intact.", first.decodedReplyQuote())

        store.quoteReplyToComposer(passage = "Another distinct reply.", chipId = "quote-3")
        assertEquals(2, store.state.value.attachedComposerChips.size)
        assertEquals("Another distinct reply.", store.state.value.attachedComposerChips[1].decodedReplyQuote())
    }
}
