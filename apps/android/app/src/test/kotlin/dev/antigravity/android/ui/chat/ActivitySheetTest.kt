package dev.antigravity.android.ui.chat

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.test.espresso.Espresso
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.LocalGoogleSignIn
import dev.antigravity.android.ui.automations.AutomationLiveHost
import dev.antigravity.android.ui.review.openSampleConversation
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.BackgroundTaskItem
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ConversationActivityTab
import dev.antigravity.shared.model.ConversationOverviewSnapshot
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.SwarmBoardPayload
import dev.antigravity.shared.model.SwarmMemberItem
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Background tasks: their sections and rows, and what the sheet says when the computer doesn't answer. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ActivitySheetTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val host = AutomationLiveHost(name = "MacBook Pro").apply { openSampleConversation() }
    private var dismissed = 0
    private var signIns = 0

    @After
    fun close() = host.close()

    private fun seed(items: List<BackgroundTaskItem> = sampleTasks, board: SwarmBoardPayload? = null) {
        host.coordinator.orchestrationStore.seedFixture(
            overview = ConversationOverviewSnapshot(backgroundTasks = items),
            swarmBoard = board,
        )
        host.coordinator.conversationSyncStore.updateSummaries {
            listOf(
                CascadeSummary(
                    cascadeId = "cas-ledger-outbox",
                    title = "Move transfers to the outbox",
                    workspaceUri = "",
                    status = CortexStepStatus.IN_PROGRESS,
                    stepCount = 1,
                    originInstanceUuid = AutomationLiveHost.HOST_UUID,
                    originHostName = "MacBook Pro",
                ),
            )
        }
    }

    private fun open(
        language: AppLanguage = AppLanguage.ENGLISH,
        tab: ConversationActivityTab? = null,
        fontScale: Float = 1f,
    ) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
                LocalGoogleSignIn provides { signIns += 1 },
            ) {
                AntigravityTheme(darkTheme = true, language = language) {
                    ConversationActivitySheet(coordinator = host.coordinator, onDismiss = { dismissed += 1 }, initialTab = tab)
                }
            }
        }
    }

    private fun node(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true)

    private fun exists(tag: String) =
        composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(tag: String) = composeRule.waitUntil("no $tag", WAIT_MS) { exists(tag) }

    private fun showLastRow() {
        composeRule.onNodeWithTag("sheet-list").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasTestTag("sheet-last-row"))
    }

    private fun failTheTasks() {
        host.failingMethods["ListBackgroundTasks"] = HttpStatusCode.GatewayTimeout
    }

    @Test
    fun `three sections with their numbers, and one row for every task`() {
        failTheTasks()
        seed()
        open()
        composeRule.onNodeWithText("Background tasks").assertIsDisplayed()
        listOf("Needs you · 1", "Running · 1", "Finished · 2").forEach { composeRule.onNodeWithText(it).assertExists() }
        node("activity-task-line-bg-deploy").assertTextEquals("Needs approval")
        node("activity-task-line-bg-race").assertTextEquals("go test -race ./...")
        node("activity-task-time-bg-race").assertTextEquals("2m 41s")
        node("activity-task-line-bg-bench").assertTextEquals("Failed")
        assertEquals("nobody told the time it ended", false, exists("activity-task-time-bg-lint"))
        assertEquals("no way out but Back, a swipe and a tap outside", false, exists("btn-activity-close"))
    }

    @Test
    fun `there are never grey rows, not even at first`() {
        seed()
        composeRule.mainClock.autoAdvance = false
        open()
        repeat(40) {
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals("frame $it", false, exists("sheet-skeleton"))
        }
        composeRule.mainClock.autoAdvance = true
    }

    @Test
    fun `Review is as high as a button in a row, and an action of the row for TalkBack`() {
        failTheTasks()
        seed()
        open()
        val button = node("btn-activity-review-bg-deploy").getUnclippedBoundsInRoot()
        assertTrue("$button", (button.bottom - button.top).value in 39.4f..48.6f)
        val actions = composeRule.onNodeWithTag("activity-task-row-bg-deploy").fetchSemanticsNode()
            .config.getOrNull(SemanticsActions.CustomActions).orEmpty()
        assertEquals(listOf("Review"), actions.map { it.label })

        composeRule.runOnUiThread { actions.single().action() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-activity-task-detail").assertIsDisplayed()
        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("activity-task-row-bg-deploy").assertIsDisplayed()
        assertEquals("Back went to the list, not out", 0, dismissed)
    }

    @Test
    fun `with large text Review is under the words, which are shown in full`() {
        failTheTasks()
        seed()
        open(fontScale = 2f)
        val button = node("btn-activity-review-bg-deploy").getUnclippedBoundsInRoot()
        val line = node("activity-task-line-bg-deploy").getUnclippedBoundsInRoot()
        assertTrue("$button beside $line", button.top >= line.bottom)
        assertEquals("not at the right too", 1, composeRule.onAllNodesWithTag("btn-activity-review-bg-deploy", true).fetchSemanticsNodes().size)
    }

    @Test
    fun `a task that was stopped stays so when you go back at once`() {
        letTheComputerStopTasks()
        seed()
        open()
        val asked = CompletableDeferred<Unit>()
        stopTheRaceTest(asked)
        composeRule.onNodeWithTag("btn-activity-back").performClick()
        composeRule.waitForIdle()
        assertEquals("the request was called off", CortexStepStatus.CANCELLED, statusOfTheRaceTest())
        composeRule.waitUntil("nobody asked the computer", WAIT_MS) { stopRequests() == 1 }
        asked.complete(Unit)
        composeRule.waitForIdle()
        assertEquals(CortexStepStatus.CANCELLED, statusOfTheRaceTest())
    }

    @Test
    fun `a task the computer won't stop runs again, also after you went back`() {
        letTheComputerStopTasks()
        host.failingMethods["CancelBackgroundTask"] = HttpStatusCode.BadGateway
        seed()
        open()
        val asked = CompletableDeferred<Unit>()
        stopTheRaceTest(asked)
        composeRule.onNodeWithTag("btn-activity-back").performClick()
        composeRule.waitForIdle()
        asked.complete(Unit)
        composeRule.waitUntil("nobody is told", WAIT_MS) {
            host.coordinator.currentActionFeedback.value?.kind == ActionFeedbackKind.NOTICE
        }
        assertEquals(CortexStepStatus.IN_PROGRESS, statusOfTheRaceTest())
    }

    /** It is known to, once it did. */
    private fun letTheComputerStopTasks() {
        failTheTasks()
        runBlocking {
            checkNotNull(host.coordinator.connectionStore.activeClient()).cancelBackgroundTask("cas-ledger-outbox", "an-earlier-one")
        }
        host.calls.clear()
    }

    private fun stopTheRaceTest(gate: CompletableDeferred<Unit>) {
        composeRule.onNodeWithTag("activity-task-row-bg-race").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasTestTag("btn-activity-stop-task"))
        host.gate = gate
        composeRule.onNodeWithTag("btn-activity-stop-task").performClick()
    }

    private fun stopRequests() = host.calls.count { it == "CancelBackgroundTask" }

    private fun statusOfTheRaceTest() =
        host.coordinator.orchestrationStore.state.value.overview.backgroundTasks.single { it.id == "race" }.status

    @Test
    fun `Finished closes and opens, and says which it is`() {
        failTheTasks()
        seed()
        open()
        fun state() = composeRule.onNodeWithTag("activity-section-finished").fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.StateDescription)
        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasTestTag("activity-section-finished"))
        assertEquals("Expanded", state())
        composeRule.onNodeWithTag("activity-section-finished").performClick()
        composeRule.waitForIdle()
        assertEquals("Collapsed", state())
        assertEquals(false, exists("activity-task-row-bg-lint"))
        composeRule.onNodeWithTag("activity-section-finished").performClick()
        composeRule.waitForIdle()
        assertEquals("Expanded", state())
        assertEquals(true, exists("activity-task-row-bg-lint"))
    }

    @Test
    fun `without the computer nobody says that a task runs`() {
        seed()
        host.failsWith = HttpStatusCode.GatewayTimeout
        host.coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
        open()
        composeRule.waitForIdle()
        node("activity-task-line-bg-race").assertTextEquals("Not live")
        node("activity-task-line-bg-deploy").assertTextEquals("Not live")
        assertEquals(false, exists("activity-task-time-bg-race"))
        assertEquals("it can still be read", true, exists("btn-activity-review-bg-deploy"))
        node("activity-task-line-bg-bench").assertTextEquals("Failed")
        showLastRow()
        composeRule.onNodeWithText("MacBook Pro is offline").assertIsDisplayed()
    }

    @Test
    fun `tasks that don't come are said in the last row, and Retry brings them`() {
        failTheTasks()
        seed()
        open()
        waitFor("sheet-last-row")
        showLastRow()
        composeRule.onNodeWithText("Couldn’t load background tasks").assertIsDisplayed()

        host.failingMethods.clear()
        val answer = CompletableDeferred<Unit>()
        host.gate = answer
        node("btn-sheet-last-row-retry").performClick()
        composeRule.waitUntil("nothing says that it asks again", WAIT_MS) { !exists("btn-sheet-last-row-retry") }
        val ring = UeWords.loading("", AppLanguage.ENGLISH).trim()
        composeRule.onNodeWithContentDescription(ring, useUnmergedTree = true).assertIsDisplayed()
        answer.complete(Unit)
        composeRule.waitUntil("the last row stays", WAIT_MS) { !exists("sheet-last-row") }
    }

    @Test
    fun `a rejected sign-in is said, not hidden behind the computer`() {
        host.failingMethods["ListBackgroundTasks"] = HttpStatusCode.Unauthorized
        seed()
        open()
        waitFor("sheet-last-row")
        showLastRow()
        composeRule.onNodeWithText("Your Google sign-in has expired. Sign in again, then retry.").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in to Google").performClick()
        assertEquals("the way out is the sign-in, not Retry", 1, signIns)
    }

    @Test
    fun `it speaks Chinese`() {
        failTheTasks()
        seed()
        open(AppLanguage.ZH_HANS)
        composeRule.onNodeWithText("后台任务").assertIsDisplayed()
        listOf("需要确认 · 1", "运行中 · 1", "已完成 · 2").forEach { composeRule.onNodeWithText(it).assertExists() }
        waitFor("sheet-last-row")
        showLastRow()
        composeRule.onNodeWithText("无法加载后台任务").assertIsDisplayed()
    }

    @Test
    fun `with a swarm there are two tabs, and its refresh is only at the swarm`() {
        failTheTasks()
        val board = SwarmBoardPayload(
            swarmId = "cas-ledger-outbox",
            title = "Ledger Swarm",
            members = listOf(SwarmMemberItem(name = "Lead", role = "Architect", status = CortexStepStatus.DONE)),
        )
        seed(board = board)
        // The computer gave it just now, so opening the swarm doesn't ask for it again.
        runBlocking { host.coordinator.orchestrationStore.refreshSwarmBoard("cas-ledger-outbox") { board } }
        open()
        composeRule.onNodeWithText("Activity").assertIsDisplayed()
        composeRule.onNodeWithTag("tab-activity-tasks").assertIsSelected()
        composeRule.onNodeWithText("Tasks 4").assertIsDisplayed()
        assertEquals(false, exists("btn-swarm-refresh"))

        composeRule.onNodeWithTag("tab-activity-swarm").performClick()
        composeRule.waitForIdle()
        assertEquals(true, exists("btn-swarm-refresh"))
        composeRule.onNodeWithTag("swarm-member-Lead").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-swarm-worker-detail").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-activity-back").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab-activity-swarm").assertIsSelected()
    }

    @Test
    fun `nothing in the background is said, not shown as an error`() {
        seed(items = emptyList())
        open()
        waitFor("activity-empty-state")
        composeRule.onNodeWithText("No background tasks yet").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Couldn’t", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `a swarm that isn't here yet has grey rows, and no words about loading`() {
        val answer = CompletableDeferred<Unit>()
        host.gate = answer
        seed(items = emptyList())
        open(tab = ConversationActivityTab.SWARM)
        waitFor("sheet-skeleton")
        composeRule.onNodeWithTag("sheet-skeleton").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Loading Swarm", substring = true).fetchSemanticsNodes().size)
        assertEquals("one sign is enough", false, exists("sheet-last-row"))
        answer.complete(Unit)
        composeRule.waitUntil("the grey rows stay", WAIT_MS) { !exists("sheet-skeleton") }
    }

    @Test
    fun `background tasks that are on their way are grey rows, not an empty list`() {
        val answer = CompletableDeferred<Unit>()
        host.gate = answer
        seed(items = emptyList())
        open()
        waitFor("sheet-skeleton")
        composeRule.onNodeWithTag("sheet-skeleton").assertIsDisplayed()
        composeRule.waitUntil("nobody asks for them", WAIT_MS) { "ListBackgroundTasks" in host.calls }
        assertEquals(true, exists("sheet-skeleton"))
        assertEquals("called empty before the answer", false, exists("activity-empty-state"))
        answer.complete(Unit)
        waitFor("activity-empty-state")
        composeRule.onNodeWithText("Commands show up here while they run.").assertIsDisplayed()
    }

    @Test
    fun `background tasks that are answered after 50 ms never meet grey rows`() = assertNoGreyRowsForAQuickAnswer(tab = null)

    @Test
    fun `a swarm that is answered after 50 ms never meets grey rows`() =
        assertNoGreyRowsForAQuickAnswer(ConversationActivityTab.SWARM)

    private fun assertNoGreyRowsForAQuickAnswer(tab: ConversationActivityTab?) {
        val answer = CompletableDeferred<Unit>()
        host.gate = answer
        seed(items = emptyList())
        host.calls.clear()
        composeRule.mainClock.autoAdvance = false
        open(tab = tab)
        composeRule.mainClock.advanceTimeBy(50)
        composeRule.waitUntil("nobody asks within 50 ms", WAIT_MS) { host.calls.isNotEmpty() }
        host.gate = null
        answer.complete(Unit)
        // The answer travels in real time, so the clock of the page gives it some before each frame.
        repeat(12) { frame ->
            if (!exists("activity-empty-state")) Thread.sleep(200)
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals("grey rows in frame $frame", false, exists("sheet-skeleton"))
        }
        assertEquals("the answer isn't shown", true, exists("activity-empty-state"))
        repeat(60) { frame ->
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals("grey rows after the answer, in frame $frame", false, exists("sheet-skeleton"))
        }
    }

    @Test
    fun `without a swarm it says how to start one`() {
        seed(items = emptyList())
        open(tab = ConversationActivityTab.SWARM)
        waitFor("activity-empty-state")
        composeRule.onNodeWithText("No Swarm yet").assertIsDisplayed()
        composeRule.onNodeWithText("Type /swarm to start one.").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-swarm-empty-refresh").assertIsDisplayed()
    }

    @Test
    fun `a swarm that couldn't be read is not called missing, and says so until the next answer`() {
        host.failsWith = HttpStatusCode.InternalServerError
        seed(items = emptyList())
        open(tab = ConversationActivityTab.SWARM)
        waitFor("activity-failed")
        composeRule.onNodeWithText("Couldn’t load the Swarm board").assertIsDisplayed()
        composeRule.onNodeWithText("MacBook Pro answered with an error.").assertIsDisplayed()
        assertEquals(false, exists("activity-empty-state"))

        val answer = CompletableDeferred<Unit>()
        host.failsWith = null
        host.gate = answer
        val asked = host.calls.size
        composeRule.onNodeWithTag("btn-sheet-retry").performClick()
        composeRule.waitForIdle()
        composeRule.waitUntil("nobody is asked again", WAIT_MS) { host.calls.size > asked }
        composeRule.onNodeWithTag("activity-failed").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-sheet-retry").assertIsNotEnabled()
        assertEquals("grey rows in place of what failed", false, exists("sheet-skeleton"))
        answer.complete(Unit)
        waitFor("activity-empty-state")
    }

    private companion object {
        const val WAIT_MS = 20_000L
    }
}
