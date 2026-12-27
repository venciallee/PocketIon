package dev.antigravity.android.ui.review

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AwaitedComputer
import dev.antigravity.android.ui.automations.AutomationLiveHost
import dev.antigravity.android.ui.conversationPageContent
import dev.antigravity.android.ui.orStays
import dev.antigravity.shared.domain.DiffLoadFailure
import dev.antigravity.shared.model.PageContent
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a page says while its artifact is on the way, doesn't come, or isn't there. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class PlanPageStatesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val host = AutomationLiveHost(name = "MacBook Pro").apply { openSampleConversation() }

    @After
    fun close() = host.close()

    // region Which of them it is

    private val online = AwaitedComputer(name = "MacBook Pro", isOffline = false, canAnswer = true)
    private val offline = AwaitedComputer(name = "MacBook Pro", isOffline = true, canAnswer = false)
    private val connecting = AwaitedComputer(name = "MacBook Pro", isOffline = false, canAnswer = false)

    private fun contentOf(
        failure: SheetListFailure? = null,
        computer: AwaitedComputer = online,
        hasRead: Boolean = false,
        hasContent: Boolean = false,
    ) = conversationPageContent(hasContent, hasRead, failure, computer)

    @Test
    fun `only artifacts that were read can be none`() {
        assertEquals(PageContent.BARS, contentOf())
        assertEquals(PageContent.EMPTY, contentOf(hasRead = true))
        assertEquals(PageContent.OFFLINE, contentOf(computer = offline))
        assertEquals("still connecting", PageContent.BARS, contentOf(NO_ANSWER, computer = connecting))
        assertEquals(PageContent.FAILED, contentOf(NO_ANSWER))
        assertEquals("nothing will ever come", PageContent.EMPTY, contentOf(computer = offline.copy(isMissing = true)))
    }

    @Test
    fun `a 401 or 403 is never an empty page`() {
        assertEquals(PageContent.REFUSED, contentOf(REFUSED))
        assertEquals("read before", PageContent.REFUSED, contentOf(REFUSED, hasRead = true))
        assertEquals("the Google sign-in", PageContent.FAILED, contentOf(REFUSED.copy(isHostRefusal = false), computer = offline))
    }

    @Test
    fun `what is there stays, whatever the last read said`() {
        listOf(null, NO_ANSWER, REFUSED).forEach { failure ->
            assertEquals(PageContent.CONTENT, contentOf(failure, computer = offline, hasContent = true))
        }
    }

    @Test
    fun `a card that is tried again never turns into bars`() {
        val bars = PageContent.BARS
        assertEquals(PageContent.FAILED, bars.orStays(last = PageContent.FAILED, isTryingAgain = true, canAnswer = true))
        assertEquals(PageContent.OFFLINE, bars.orStays(last = PageContent.OFFLINE, isTryingAgain = true, canAnswer = true))
        assertEquals("it is back", bars, bars.orStays(last = PageContent.OFFLINE, isTryingAgain = false, canAnswer = true))
        assertEquals("the first time", bars, bars.orStays(last = null, isTryingAgain = false, canAnswer = true))
        assertEquals(PageContent.EMPTY, PageContent.EMPTY.orStays(last = PageContent.FAILED, isTryingAgain = true, canAnswer = true))
    }

    // endregion

    // region The plan

    private fun open() = composeRule.setContent {
        AntigravityTheme { ImplementationPlanReviewScreen(coordinator = host.coordinator, onBack = {}) }
    }

    private fun exists(tag: String) = composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(tag: String) = composeRule.waitUntil("no $tag", WAIT_MS) { exists(tag) }

    @Test
    fun `a ring alone, then no plan yet`() {
        val answer = CompletableDeferred<Unit>()
        host.gate = answer
        host.answers["GetArtifactSnapshots"] = """{"artifactSnapshots":[]}"""
        open()
        composeRule.waitUntil("no ring", WAIT_MS) {
            composeRule.onAllNodes(hasContentDescription("Loading the plan")).fetchSemanticsNodes().isNotEmpty()
        }
        assertFalse(exists("plan-empty-state"))

        answer.complete(Unit)
        waitFor("plan-empty-state")
        composeRule.onNodeWithText("No plan yet").assertIsDisplayed()
    }

    @Test
    fun `a plan that didn't come is not called missing, and its card stays while it is tried again`() {
        host.failsWith = HttpStatusCode.GatewayTimeout
        open()
        waitFor("plan-load-failed")
        composeRule.onNodeWithText("Couldn’t load the plan").assertIsDisplayed()
        composeRule.onNodeWithText("MacBook Pro didn’t answer.").assertIsDisplayed()
        assertFalse(exists("plan-empty-state"))

        val answer = CompletableDeferred<Unit>()
        host.gate = answer
        host.failsWith = null
        host.answers["GetArtifactSnapshots"] = """{"artifactSnapshots":[]}"""
        composeRule.onNodeWithTag("btn-plan-retry").performClick()
        composeRule.mainClock.advanceTimeBy(1_500)
        composeRule.onNodeWithTag("plan-load-failed").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-plan-retry").assertIsNotEnabled()

        answer.complete(Unit)
        waitFor("plan-empty-state")
        assertFalse(exists("plan-load-failed"))
    }

    @Test
    fun `an expired Google sign-in is said, not an empty page`() {
        host.failsWith = HttpStatusCode.Unauthorized
        open()
        waitFor("plan-load-failed")
        composeRule.onNodeWithText(GOOGLE_SIGN_IN).assertIsDisplayed()
        assertFalse(exists("plan-empty-state"))
    }

    @Test
    fun `a plan whose text was refused is not called missing`() {
        // The list came, and then the sign-in ran out: from there on every way to the text refuses.
        host.answers["GetArtifactSnapshots"] = SAMPLE_ANSWER
        runBlocking { host.readArtifacts() }
        host.failsWith = HttpStatusCode.Unauthorized
        open()
        waitFor("plan-load-failed")
        composeRule.onNodeWithText(GOOGLE_SIGN_IN).assertIsDisplayed()
        assertFalse(exists("plan-empty-state"))
    }

    @Test
    fun `an offline computer is named`() {
        host.failsWith = HttpStatusCode.GatewayTimeout
        host.coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
        open()
        waitFor("plan-load-failed")
        composeRule.onNodeWithText("MacBook Pro is offline").assertIsDisplayed()
    }

    // endregion

    // region Changes

    private fun showChanges(content: PageContent, failure: DiffLoadFailure?) = composeRule.setContent {
        AntigravityTheme {
            DiffNothingToReview(content = content, failure = failure, computerName = "MacBook Pro", onRetry = {})
        }
    }

    @Test
    fun `a computer that can't load changes has no Retry`() {
        showChanges(PageContent.FAILED, DiffLoadFailure(DiffLoadFailure.Kind.UNSUPPORTED, "Update Antigravity on MacBook Pro."))
        composeRule.onNodeWithTag("diff-load-failed").assertIsDisplayed()
        composeRule.onNodeWithText("MacBook Pro can’t load changes").assertIsDisplayed()
        composeRule.onNodeWithText("Update Antigravity on MacBook Pro.").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-diff-retry").assertDoesNotExist()
    }

    @Test
    fun `changes that were refused through the relay ask for the Google sign-in`() {
        val failure = DiffLoadFailure(DiffLoadFailure.Kind.AUTH, "HTTP 401", REFUSED.copy(isHostRefusal = false))
        showChanges(PageContent.FAILED, failure)
        composeRule.onNodeWithText("Couldn’t load changes").assertIsDisplayed()
        composeRule.onNodeWithText(GOOGLE_SIGN_IN).assertIsDisplayed()
        composeRule.onNodeWithTag("diff-empty-state").assertDoesNotExist()
    }

    // endregion

    private companion object {
        const val WAIT_MS = 20_000L
        const val GOOGLE_SIGN_IN = "Your Google sign-in has expired. Sign in again, then retry."
        val NO_ANSWER = SheetListFailure(SheetListFailure.Kind.NO_ANSWER)
        val REFUSED = SheetListFailure(SheetListFailure.Kind.SIGN_IN)
    }
}
