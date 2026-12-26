package dev.antigravity.android.ui.automations

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.antigravity.android.core.ui.components.rememberPocketIonLoadingState
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AwaitedComputer
import dev.antigravity.android.ui.LocalGoogleSignIn
import dev.antigravity.shared.domain.WorkspaceAndAutomationState
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.PageContent
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.UnavailableAutomationHost
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** An empty list says "No automations yet" only when every computer was read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class AutomationsEmptyStateTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var retries = 0
    private var started = 0
    private var signIns = 0

    // region Which of them it is

    private val online = AwaitedComputer(name = "MacBook Pro", isOffline = false, canAnswer = true)
    private val offline = AwaitedComputer(name = "MacBook Pro", isOffline = true, canAnswer = false)

    private fun contentOf(
        state: WorkspaceAndAutomationState,
        computer: AwaitedComputer = online,
        needsGoogleSignIn: Boolean = false,
        hasContent: Boolean = false,
    ) = automationsPageContent(state, hasContent, computer, state.whyAutomationsAreMissing(needsGoogleSignIn))

    private fun read(vararg missing: UnavailableAutomationHost, error: String? = null, isRefused: Boolean = false) =
        WorkspaceAndAutomationState(
            hasLoadedAutomations = true,
            unavailableAutomationHosts = missing.toList(),
            automationsLoadError = error,
            automationsLoadFailure = REFUSED.takeIf { isRefused },
        )

    private fun host(name: String, isOffline: Boolean = false, needsSignIn: Boolean = false) =
        UnavailableAutomationHost(instanceUuid = "inst-$name", name = name, isOffline = isOffline, needsSignIn = needsSignIn)

    @Test
    fun `only a list that every computer answered is empty`() {
        assertEquals(PageContent.EMPTY, contentOf(read()))
        assertEquals("nobody was asked", PageContent.BARS, contentOf(WorkspaceAndAutomationState()))
        assertEquals("one is offline", PageContent.OFFLINE, contentOf(read(host("beta-mac", isOffline = true))))
        assertEquals("one didn't answer", PageContent.FAILED, contentOf(read(host("beta-mac"))))
        assertEquals("none answered", PageContent.FAILED, contentOf(read(error = "HTTP 504")))
    }

    @Test
    fun `without a way to the computer it is offline, not on its way`() {
        assertEquals(PageContent.OFFLINE, contentOf(WorkspaceAndAutomationState(), computer = offline))
        assertEquals("it was read before", PageContent.EMPTY, contentOf(read(), computer = offline))
        val nonePaired = offline.copy(isMissing = true)
        assertEquals("nothing will ever come", PageContent.EMPTY, contentOf(WorkspaceAndAutomationState(), computer = nonePaired))
    }

    @Test
    fun `a 401 or 403 is never an empty list`() {
        assertEquals("Google's answer", PageContent.FAILED, contentOf(read(host("Antigravity Cloud", needsSignIn = true))))
        assertEquals(PageContent.REFUSED, contentOf(read(error = "HTTP 401", isRefused = true)))
        assertEquals(PageContent.REFUSED, contentOf(read(error = "HTTP 401", isRefused = true), computer = offline))
    }

    @Test
    fun `an expired Google sign-in is not called offline`() {
        val waiting = WorkspaceAndAutomationState()
        assertEquals(PageContent.FAILED, contentOf(waiting, computer = offline, needsGoogleSignIn = true))
    }

    @Test
    fun `automations that are there stay, whatever the last read said`() {
        listOf(read(host("beta-mac")), read(error = "HTTP 401", isRefused = true), WorkspaceAndAutomationState()).forEach { state ->
            assertEquals(PageContent.CONTENT, contentOf(state, computer = offline, hasContent = true))
        }
    }

    @Test
    fun `a card names the computers that are missing, else the ones it waits for`() {
        val state = read(host("beta-mac", isOffline = true), host("studio-mac"))
        assertEquals(listOf("beta-mac"), state.computersBehind(PageContent.OFFLINE, awaited = listOf("MacBook Pro")))
        assertEquals(listOf("studio-mac"), state.computersBehind(PageContent.FAILED, awaited = listOf("MacBook Pro")))
        assertEquals(listOf("MacBook Pro"), state.computersBehind(PageContent.REFUSED, awaited = listOf("MacBook Pro")))
    }

    // endregion

    // region What it says

    private fun show(
        content: PageContent,
        computers: List<String> = listOf("MacBook Pro"),
        language: AppLanguage = AppLanguage.ENGLISH,
        isTryingAgain: Boolean = false,
        failure: SheetListFailure? = null,
    ) = composeRule.setContent {
        AntigravityTheme(darkTheme = true, language = language) {
            CompositionLocalProvider(LocalGoogleSignIn provides { signIns += 1 }) {
                AutomationsNothing(
                    content = content,
                    computers = computers,
                    loading = rememberPocketIonLoadingState(isLoading = content == PageContent.BARS),
                    isTryingAgain = isTryingAgain,
                    failure = failure,
                    onRetry = { retries += 1 },
                    onNewAutomation = { started += 1 },
                    hostAccessory = { Text("The computer", Modifier.testTag(HOST)) },
                )
            }
        }
    }

    @Test
    fun `every computer was read and has none`() {
        show(PageContent.EMPTY)
        composeRule.onNodeWithTag("automations-empty-card").assertIsDisplayed()
        composeRule.onNodeWithText("No automations yet").assertIsDisplayed()
        composeRule.onNodeWithText("Say what should run, and when.").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertDoesNotExist()
        composeRule.onNodeWithTag(HOST).assertIsDisplayed()

        composeRule.onNodeWithTag("btn-empty-agent-automation").performClick()
        assertEquals(1, started)
    }

    @Test
    fun `an offline computer is named instead of being counted as empty`() {
        show(PageContent.OFFLINE)
        composeRule.onNodeWithTag("automations-hosts-offline").assertIsDisplayed()
        composeRule.onNodeWithText("MacBook Pro is offline").assertIsDisplayed()
        composeRule.onNodeWithText("No automations yet").assertDoesNotExist()
        composeRule.onNodeWithText("Retry").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun `several offline computers are named in one line`() {
        show(PageContent.OFFLINE, computers = listOf("studio-mac", "beta-mac"))
        composeRule.onNodeWithTag("automations-hosts-offline").assertIsDisplayed()
        composeRule.onNodeWithText("Couldn’t load automations").assertIsDisplayed()
        composeRule.onNodeWithText("studio-mac, beta-mac are offline.").assertIsDisplayed()
    }

    @Test
    fun `a list that could not be read can be asked for again`() {
        show(PageContent.FAILED)
        composeRule.onNodeWithTag("automations-not-loaded").assertIsDisplayed()
        composeRule.onNodeWithText("Couldn’t load automations").assertIsDisplayed()
        composeRule.onNodeWithText("MacBook Pro didn’t answer.").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-empty-agent-automation").assertDoesNotExist()
        composeRule.onNodeWithText("Retry").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun `while it is tried again the card stays and takes no second tap`() {
        show(PageContent.FAILED, isTryingAgain = true)
        composeRule.onNodeWithTag("automations-not-loaded").assertIsDisplayed()
        composeRule.onNodeWithTag(ACTION).assertIsNotEnabled().performClick()
        assertEquals(0, retries)
    }

    @Test
    fun `a computer that refused says where to sign in`() {
        show(PageContent.REFUSED)
        composeRule.onNodeWithTag("automations-refused-card").assertIsDisplayed()
        composeRule.onNodeWithText("MacBook Pro refused access").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in again on MacBook Pro, then retry.").assertIsDisplayed()
        composeRule.onNodeWithText("No automations yet").assertDoesNotExist()
    }

    @Test
    fun `an expired Google sign-in is not looked for on the computer, and its button opens the sign-in`() {
        show(PageContent.FAILED, failure = GOOGLE)
        composeRule.onNodeWithText("Couldn’t load automations").assertIsDisplayed()
        composeRule.onNodeWithText(GOOGLE_SIGN_IN).assertIsDisplayed()
        composeRule.onNodeWithText("Sign in to Google").performClick()
        assertEquals(1, signIns)
        assertEquals(0, retries)
    }

    @Test
    fun `a computer that answered with an error is not called silent`() {
        show(PageContent.FAILED, failure = SheetListFailure(SheetListFailure.Kind.OTHER, "HTTP 500: internal"))
        composeRule.onNodeWithText("MacBook Pro answered with an error.").assertIsDisplayed()
        composeRule.onNodeWithText("500", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Retry").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun `it speaks Chinese`() {
        show(PageContent.OFFLINE, computers = listOf("studio-mac", "beta-mac"), language = AppLanguage.ZH_HANS)
        composeRule.onNodeWithText("无法加载自动化").assertIsDisplayed()
        composeRule.onNodeWithText("studio-mac、beta-mac 已离线。").assertIsDisplayed()
        composeRule.onNodeWithText("重试").assertIsDisplayed()
    }

    @Test
    fun `grey bars stand where the list will be, and after ten seconds there is a way out`() {
        show(PageContent.BARS)
        composeRule.onNodeWithTag(BARS).assertDoesNotExist()
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithTag(BARS).assertIsDisplayed()
        composeRule.onNode(hasContentDescription("Loading automations")).assertExists()
        composeRule.onNodeWithTag(HOST).assertIsDisplayed()
        composeRule.onNodeWithTag("automations-empty-card").assertDoesNotExist()

        composeRule.mainClock.advanceTimeBy(10_000)
        composeRule.onNodeWithText("Connecting to MacBook Pro").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-loading-way-out").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun `beside automations that are there it says nothing`() {
        show(PageContent.CONTENT)
        CARDS.forEach { composeRule.onNodeWithTag(it).assertDoesNotExist() }
        composeRule.onNodeWithTag(BARS).assertDoesNotExist()
    }

    // endregion

    // region The page, with a computer that answers late or not at all

    private fun exists(tag: String) = composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(tag: String) = composeRule.waitUntil("no $tag", WAIT_MS) { exists(tag) }

    private fun onPage(prepare: (AutomationLiveHost) -> Unit, check: (AutomationLiveHost) -> Unit) {
        val relay = AutomationLiveHost(name = "MacBook Pro")
        try {
            relay.coordinator.showAutomations(emptyList())
            prepare(relay)
            composeRule.setContent { AntigravityTheme { AutomationsScreen(coordinator = relay.coordinator) } }
            check(relay)
        } finally {
            relay.close()
        }
    }

    @Test
    fun `the page waits with grey bars, and only then says that there are none`() {
        val answer = CompletableDeferred<Unit>()
        onPage(prepare = { it.gate = answer }) {
            waitFor(BARS)
            assertFalse(exists("automations-empty-card"))
            assertFalse("one thing at a time", exists("input-automation-prompt"))
            answer.complete(Unit)
            waitFor("automations-empty-card")
            assertFalse(exists(BARS))
        }
    }

    @Test
    fun `a failed card stays while its button works, and goes when the list came`() {
        onPage(prepare = { it.failsWith = HttpStatusCode.GatewayTimeout }) { relay ->
            waitFor("automations-not-loaded")
            assertFalse("the card says it already", exists("automations-error-banner"))
            assertTrue("an automation can still be written", exists("input-automation-prompt"))

            val answer = CompletableDeferred<Unit>()
            relay.gate = answer
            relay.failsWith = null
            composeRule.onNodeWithTag(ACTION).performClick()
            composeRule.mainClock.advanceTimeBy(1_500)
            composeRule.onNodeWithTag("automations-not-loaded").assertExists()
            composeRule.onNodeWithTag(ACTION).assertIsNotEnabled()
            assertFalse(exists(BARS))

            answer.complete(Unit)
            waitFor("automations-empty-card")
            assertFalse(exists("automations-not-loaded"))
        }
    }

    @Test
    fun `a prompt that is being written stays when the computer turns out to have none`() {
        onPage(prepare = { it.failsWith = HttpStatusCode.InternalServerError }) { relay ->
            waitFor("automations-not-loaded")
            composeRule.onNodeWithText("MacBook Pro answered with an error.").assertExists()
            composeRule.onNodeWithTag("input-automation-prompt").performTextInput(PROMPT)

            relay.failsWith = null
            composeRule.onNodeWithTag(ACTION).performClick()
            waitFor("automations-empty-card")
            composeRule.onNodeWithText(PROMPT).assertExists()
        }
    }

    @Test
    fun `a page that was refused never says that there are none`() {
        onPage(prepare = { it.failsWith = HttpStatusCode.Unauthorized }) {
            waitFor("automations-not-loaded")
            composeRule.onNodeWithText("Couldn’t load automations").assertExists()
            composeRule.onNodeWithText(GOOGLE_SIGN_IN).assertExists()
            assertFalse(exists("automations-empty-card"))
            assertFalse(exists("automations-error-banner"))
        }
    }

    // endregion

    private companion object {
        const val HOST = "the-computer"
        const val ACTION = "btn-state-action"
        const val BARS = "automations-syncing-indicator"
        const val GOOGLE_SIGN_IN = "Your Google sign-in has expired. Sign in again, then retry."
        const val PROMPT = "Run the tests every night"
        const val WAIT_MS = 20_000L
        val REFUSED = SheetListFailure(SheetListFailure.Kind.SIGN_IN)
        val GOOGLE = REFUSED.copy(isHostRefusal = false)
        val CARDS = listOf(
            "automations-empty-card",
            "automations-not-loaded",
            "automations-hosts-offline",
            "automations-refused-card",
        )
    }
}
