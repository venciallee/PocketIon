package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NewPageMiddleTest {
    private val en = AppLanguage.ENGLISH
    private val zh = AppLanguage.ZH_HANS
    private val automation = PendingDraftConversation(title = "New Automation", workflowCommand = "/automation")
    private val conversation = PendingDraftConversation()

    private fun middle(
        draft: PendingDraftConversation = automation,
        isComputerOffline: Boolean = false,
        hasInternet: Boolean = true,
        computers: Int = 2,
    ) = NewPageMiddle.of(draft, isComputerOffline, hasInternet, "MacBook Pro", computers)

    @Test
    fun theAutomationPageSaysWhatToDo() {
        val shown = middle()
        assertEquals("Say what should run, and when", shown.title(en))
        assertEquals("说说要做什么、什么时候做", shown.title(zh))
        assertEquals("The agent sets up the schedule with you.", shown.line(en))
        assertEquals("Agent 会和你一起定好计划。", shown.line(zh))
        assertFalse(shown.canRetry)
    }

    @Test
    fun theConversationPageAsksOneQuestion() {
        val shown = middle(conversation)
        assertEquals("What should we build?", shown.title(en))
        assertEquals("要做点什么？", shown.title(zh))
        assertNull(shown.line(en))
        assertFalse(shown.canRetry)
    }

    @Test
    fun anOfflineComputerOffersAnotherOnlyWhenThereIsOne() {
        val two = middle(isComputerOffline = true)
        assertEquals("MacBook Pro is offline", two.title(en))
        assertEquals("MacBook Pro 已离线", two.title(zh))
        assertEquals("Your text is kept. Send it when the computer is back, or pick another one below.", two.line(en))
        assertEquals("文字会保留。等电脑恢复后发送，或在下方换一台。", two.line(zh))
        assertTrue(two.canRetry)

        val one = middle(isComputerOffline = true, computers = 1)
        assertEquals("Your text is kept. Send it when the computer is back.", one.line(en))
        assertEquals("文字会保留。等电脑恢复后发送。", one.line(zh))
    }

    @Test
    fun withoutInternetTheComputerIsNotToBlame() {
        val shown = middle(isComputerOffline = true, hasInternet = false)
        assertEquals("No internet connection", shown.title(en))
        assertEquals("无网络连接", shown.title(zh))
        assertEquals("Your text is kept. Send it when you are back online.", shown.line(en))
        assertEquals("文字会保留，联网后再发送。", shown.line(zh))
        assertTrue(shown.canRetry)
    }

    @Test
    fun theBarNamesTheDraftInTheLanguageOfTheApp() {
        assertEquals("New automation", automation.barTitle(en))
        assertEquals("新建自动化", automation.barTitle(zh))
        assertEquals("New conversation", conversation.barTitle(en))
        assertEquals("新建对话", conversation.barTitle(zh))
        assertEquals("Release notes", conversation.copy(title = "Release notes").barTitle(zh))
    }

    @Test
    fun onlyWhatIsStoredUntilItHasANameIsTranslated() {
        assertEquals("新建对话", shownTitle("New Conversation", zh))
        assertEquals("New automation", shownTitle("New Automation", en))
        assertEquals("New Automation for releases", shownTitle("New Automation for releases", zh))
        assertEquals("", shownTitle("", zh))
    }
}
