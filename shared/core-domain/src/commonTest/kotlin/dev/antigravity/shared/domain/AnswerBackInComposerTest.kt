package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ComposerAttachmentChip
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The words of an answer that didn't arrive are never lost, and never take the place of what was typed since. */
class AnswerBackInComposerTest {
    private val asked = "chat-that-asks"
    private val photo = ComposerAttachmentChip(
        id = "photo-1",
        kind = ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
        label = "photo.jpg",
        targetUri = "attachment://photo/photo-1/photo.jpg",
        inlinePayload = "AAAA",
    )
    private val file = ComposerAttachmentChip(
        id = "file-1",
        kind = ComposerAttachmentChip.Kind.FILE_MENTION,
        label = "First.md",
        targetUri = "file:///Users/dev/demo/First.md",
    )

    private fun withCoordinator(check: AntigravityCoreCoordinator.() -> Unit) = runTest {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false, enableForegroundHeartbeatLoop = false)
        try {
            coordinator.chatStore.setActiveCascade(asked)
            coordinator.check()
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun `an empty composer has the words, names, and phone files again`() = withCoordinator {
        putAnswerBackInComposer(asked, "Use git mv", listOf(file, photo))
        assertEquals("Use git mv @First.md", chatState.value.draftInputText)
        assertEquals(listOf("First.md"), chatState.value.draft.names.map { it.label })
        assertEquals(listOf(photo), workspaceStore.state.value.attachedComposerChips)
    }

    @Test
    fun `they go under what was typed since`() = withCoordinator {
        chatStore.setDraftInputText("And the")
        putAnswerBackInComposer(asked, "Use git mv", listOf(photo), draftTextOnScreen = "And the docs")
        assertEquals("And the docs\nUse git mv", chatState.value.draftInputText)
    }

    @Test
    fun `a command in front of them is an inline name again`() = withCoordinator {
        putAnswerBackInComposer(asked, "/plan the move")
        assertEquals("/plan the move", chatState.value.draftInputText)
        assertEquals(listOf("/plan"), chatState.value.draft.names.map { it.copyToken })
    }

    @Test
    fun `in another conversation they wait in their own`() = withCoordinator {
        chatStore.setActiveCascade("another-chat")
        chatStore.setDraftInputText("Something else")
        putAnswerBackInComposer(asked, "Use git mv", listOf(photo), draftTextOnScreen = "Something else")
        assertEquals("Something else", chatState.value.draftInputText)
        assertEquals(emptyList(), workspaceStore.state.value.attachedComposerChips)
        chatStore.setActiveCascade(asked)
        assertEquals("Use git mv", chatState.value.draftInputText)
    }
}
