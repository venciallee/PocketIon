package dev.antigravity.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.InMemoryProjectionStorage
import dev.antigravity.shared.platform.InMemorySecretStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Turning the phone, the dark look and another text size make the page again. What was open stays open. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-w412dp-h915dp-xhdpi")
class PageMadeAgainTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val made = mutableListOf<AntigravityCoreCoordinator>()

    private fun useNewCoordinator(isDemo: Boolean) {
        val coordinator = AntigravityCoreCoordinator(
            secretStore = InMemorySecretStore(),
            projectionStorage = InMemoryProjectionStorage(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
        )
        made += coordinator
        if (isDemo) coordinator.enterInteractiveDemoMode()
        coordinator.endLaunchDataWait()
        // The app of the test makes its own in the background: if that ended after ours is in, it would take ours out again.
        AppGraph.coordinator(context)
        use(coordinator)
    }

    private fun use(coordinator: AntigravityCoreCoordinator?) =
        AppGraph::class.java.getDeclaredField("coordinatorInstance").apply { isAccessible = true }.set(AppGraph, coordinator)

    @After
    fun tearDown() {
        use(null)
        runBlocking { made.forEach { it.close() } }
    }

    private fun isThere(tag: String) =
        composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

    private fun waitFor(tag: String) = composeRule.waitUntil(WAIT_MS) { isThere(tag) }

    private fun tap(tag: String) {
        waitFor(tag)
        composeRule.onNodeWithTag(tag).performClick()
        composeRule.waitForIdle()
    }

    private fun ActivityScenario<MainActivity>.turn() {
        RuntimeEnvironment.setQualifiers("en-w915dp-h412dp-land-xhdpi")
        recreate()
        composeRule.waitForIdle()
    }

    private fun opened(
        intent: Intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN),
        check: (ActivityScenario<MainActivity>) -> Unit,
    ) = ActivityScenario.launch<MainActivity>(intent).use(check)

    private fun openConversation() {
        tap("btn-sidebar")
        tap("conversation-row-cas-rate-limiter")
        waitFor("chat-steps-list")
    }

    @Test
    fun aConversationStaysAndGoesBackToHome() {
        useNewCoordinator(isDemo = true)
        opened { scenario ->
            openConversation()
            scenario.turn()
            waitFor("chat-steps-list")
            tap("btn-chat-back")
            waitFor("home-composer-card")
        }
    }

    @Test
    fun aSheetOverAConversationStays() {
        useNewCoordinator(isDemo = true)
        opened { scenario ->
            openConversation()
            tap("btn-chat-more")
            tap("btn-chat-overview")
            waitFor("sheet-conversation-overview")
            scenario.turn()
            waitFor("sheet-conversation-overview")
            waitFor("chat-steps-list")
        }
    }

    @Test
    fun automationsStayAndSoDoesTheOneThatIsBeingWritten() {
        useNewCoordinator(isDemo = true)
        opened { scenario ->
            tap("btn-sidebar")
            tap("drawer-automations")
            waitFor("btn-new-automation")
            scenario.turn()
            waitFor("btn-new-automation")
            RuntimeEnvironment.setQualifiers("en-w412dp-h915dp-port-xhdpi")
            scenario.recreate()
            tap("btn-new-automation")
            waitFor("input-new-automation-prompt")
            composeRule.onNodeWithTag("input-new-automation-prompt").performTextInput(PROMPT)
            scenario.recreate()
            waitFor("input-new-automation-prompt")
            composeRule.onNodeWithTag("input-new-automation-prompt").assertTextContains(PROMPT)
        }
    }

    /** The page has the same intent when it is made again. */
    @Test
    fun aLinkIsFollowedOnlyOnce() {
        useNewCoordinator(isDemo = false)
        val link = Intent(Intent.ACTION_VIEW, Uri.parse("pocketion://cascade/chat-1")).setClass(context, MainActivity::class.java)
        opened(link) { scenario ->
            waitFor("btn-chat-back")
            Espresso.pressBack()
            composeRule.waitUntil(WAIT_MS) { !isThere("btn-chat-back") }
            scenario.recreate()
            composeRule.waitForIdle()
            assertTrue("The link was followed again", !isThere("btn-chat-back"))
        }
    }

    /** The demo ends with its process, so there is nothing left to show on the page that was open. */
    @Test
    fun afterTheProcessHasEndedAPageOfTheDemoIsTheWelcomePage() {
        useNewCoordinator(isDemo = true)
        opened { scenario ->
            openConversation()
            useNewCoordinator(isDemo = false)
            scenario.recreate()
            waitFor("welcome-pairing-screen")
        }
    }

    private companion object {
        const val WAIT_MS = 10_000L
        const val PROMPT = "Check the nightly build"
    }
}
