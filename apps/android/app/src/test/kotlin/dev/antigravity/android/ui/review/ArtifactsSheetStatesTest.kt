package dev.antigravity.android.ui.review

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.LocalGoogleSignIn
import dev.antigravity.android.ui.automations.AutomationLiveHost
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import dev.antigravity.shared.protocol.AntigravityRpcError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the Artifacts sheet says while its list is on the way, doesn't come, or is all there is. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ArtifactsSheetStatesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val host = AutomationLiveHost(name = "MacBook Pro").apply { openSampleConversation() }

    private var signIns = 0

    @After
    fun close() = host.close()

    private fun open(language: AppLanguage = AppLanguage.ENGLISH, fontScale: Float = 1f) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AntigravityTheme(darkTheme = true, language = language) {
                    CompositionLocalProvider(LocalGoogleSignIn provides { signIns += 1 }) {
                        ArtifactsSheet(coordinator = host.coordinator, onDismiss = {})
                    }
                }
            }
        }
    }

    private fun exists(tag: String) =
        composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(tag: String) = composeRule.waitUntil("no $tag", WAIT_MS) { exists(tag) }

    private fun waitForText(text: String) = composeRule.waitUntil("nothing says $text", WAIT_MS) {
        composeRule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun sheetTop(): Dp =
        composeRule.onNodeWithTag("sheet-handle", useUnmergedTree = true).getUnclippedBoundsInRoot().top

    /** From half to full. Scrolling to a row by itself doesn't raise the sheet, so the row could be under the screen. */
    private fun pullUp() {
        composeRule.onNodeWithTag("sheet-list").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
    }

    private fun loseTheNetwork() {
        host.failsWith = HttpStatusCode.GatewayTimeout
        host.coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
    }

    private fun expireTheSignIn() {
        host.failsWith = HttpStatusCode.Unauthorized
        host.coordinator.connectionStore.markAllChannelHostsOffline(error = AntigravityRpcError.Unauthorized())
    }

    @Test
    fun `a computer that doesn't answer is named, and Retry brings the list`() {
        host.failsWith = HttpStatusCode.GatewayTimeout
        val answer = CompletableDeferred<Unit>()
        host.gate = answer
        open()
        waitFor("sheet-skeleton")
        composeRule.onNode(hasContentDescription("Loading artifacts")).assertExists()
        val loading = sheetTop()

        answer.complete(Unit)
        waitFor("artifacts-failed")
        composeRule.onNodeWithText("Couldn’t load artifacts").assertIsDisplayed()
        composeRule.onNodeWithText("MacBook Pro didn’t answer.").assertIsDisplayed()
        composeRule.waitForIdle()
        assertEquals("the sheet moved", loading.value, sheetTop().value, 0.6f)

        val second = CompletableDeferred<Unit>()
        host.gate = second
        host.failsWith = null
        host.answers["GetArtifactSnapshots"] = SAMPLE_ANSWER
        composeRule.onNodeWithTag("btn-sheet-retry", useUnmergedTree = true).performClick()
        repeat(60) { frame ->
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals("grey rows in frame $frame", false, exists("sheet-skeleton"))
        }
        composeRule.onNodeWithTag("artifacts-failed").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-sheet-retry").assertIsNotEnabled()
        second.complete(Unit)
        waitForText("Move transfers to the outbox")
    }

    @Test
    fun `an expired Google sign-in is not an empty list, and not the computer's`() {
        host.failsWith = HttpStatusCode.Unauthorized
        open()
        waitFor("artifacts-failed")
        composeRule.onNodeWithText(GOOGLE_SIGN_IN).assertIsDisplayed()
    }

    @Test
    fun `an expired Google sign-in is said at once, although every computer looks offline`() {
        expireTheSignIn()
        open()
        waitFor("artifacts-failed")
        composeRule.onNodeWithText(GOOGLE_SIGN_IN).assertIsDisplayed()
        composeRule.onNodeWithText("Sign in to Google").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-sheet-retry").performClick()
        assertEquals(1, signIns)
    }

    @Test
    fun `with an expired Google sign-in the stored list stays, and its last row asks for it`() {
        host.storeSampleArtifacts()
        expireTheSignIn()
        open()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Move transfers to the outbox").assertIsDisplayed()
        pullUp()
        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasTestTag("sheet-last-row"))
        composeRule.onNodeWithText(GOOGLE_SIGN_IN).assertIsDisplayed()
    }

    @Test
    fun `an error of the computer is said in words, without its code`() {
        host.failsWith = HttpStatusCode.InternalServerError
        open()
        waitFor("artifacts-failed")
        composeRule.onNodeWithText("MacBook Pro answered with an error.").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("500", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `without the changed files it doesn't say that there are none`() {
        host.answers["GetArtifactSnapshots"] = NO_ARTIFACTS
        host.failingMethods["GetTrajectoryFileDiffs"] = HttpStatusCode.GatewayTimeout
        host.failingMethods["GetTurnDiff"] = HttpStatusCode.GatewayTimeout
        open()
        waitFor("artifacts-failed")
        composeRule.onNodeWithText("MacBook Pro didn’t answer.").assertIsDisplayed()
        assertEquals("a guess", false, exists("overview-empty-state"))
    }

    @Test
    fun `a conversation in the cloud calls its computer Cloud`() {
        host.coordinator.conversationSyncStore.updateSummaries {
            listOf(
                CascadeSummary(
                    cascadeId = "cas-ledger-outbox",
                    title = "Move transfers to the outbox",
                    workspaceUri = "",
                    status = CortexStepStatus.DONE,
                    stepCount = 1,
                    isCloud = true,
                    originHostName = "Antigravity",
                ),
            )
        }
        loseTheNetwork()
        open()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Cloud is offline").assertIsDisplayed()
    }

    @Test
    fun `opened offline without a stored list it says so at once`() {
        loseTheNetwork()
        open()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("artifacts-failed").assertIsDisplayed()
        composeRule.onNodeWithText("MacBook Pro is offline").assertIsDisplayed()
    }

    @Test
    fun `offline the stored list stays and its last row says why it is old`() {
        host.storeSampleArtifacts()
        loseTheNetwork()
        open()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Move transfers to the outbox").assertIsDisplayed()
        pullUp()
        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasTestTag("sheet-last-row"))
        composeRule.onNodeWithText("MacBook Pro is offline").assertIsDisplayed()
        assertEquals("nothing to retry", false, exists("btn-sheet-last-row-retry"))
    }

    @Test
    fun `a list that can't be refreshed stays, with Retry in its last row`() {
        host.storeSampleArtifacts()
        host.failsWith = HttpStatusCode.GatewayTimeout
        open()
        composeRule.waitUntil("the refresh didn't fail", WAIT_MS) {
            host.coordinator.reviewStore.state.value.artifactsLoadFailure != null
        }
        composeRule.waitForIdle()
        pullUp()
        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasTestTag("sheet-last-row"))
        composeRule.onNodeWithText("Couldn’t load artifacts").assertIsDisplayed()

        host.failsWith = null
        host.answers["GetArtifactSnapshots"] = SAMPLE_ANSWER
        composeRule.onNodeWithTag("btn-sheet-last-row-retry", useUnmergedTree = true).performClick()
        composeRule.waitUntil("the last row stays", WAIT_MS) { !exists("sheet-last-row") }
    }

    @Test
    fun `with a stored list there are never grey rows, not even at first`() {
        host.storeSampleArtifacts()
        composeRule.mainClock.autoAdvance = false
        open()
        repeat(40) {
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals("frame $it", false, exists("sheet-skeleton"))
        }
        composeRule.mainClock.autoAdvance = true
    }

    @Test
    fun `with large text the filters lose their numbers, not their names, and can be scrolled`() {
        host.storeSampleArtifacts()
        host.failsWith = HttpStatusCode.GatewayTimeout
        open(fontScale = 2f)
        composeRule.waitForIdle()
        fun words(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true)
            .onChildren().filterToOne(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
        words("artifacts-filter-artifacts").assertTextEquals("Docs")
        words("artifacts-filter-changes").assertTextEquals("Code")
        composeRule.onNodeWithTag("artifacts-filter-changes").assertContentDescriptionEquals("Code 3")
        composeRule.onNodeWithTag("artifacts-filter-changes").performScrollTo().performClick().assertIsSelected()
    }

    @Test
    fun `a conversation that made nothing says so`() {
        host.answers["GetArtifactSnapshots"] = NO_ARTIFACTS
        open()
        waitFor("overview-empty-state")
        composeRule.onNodeWithText("No artifacts yet").assertIsDisplayed()
        composeRule.onNodeWithText("Plans, files and recordings show up here.").assertIsDisplayed()
    }

    @Test
    fun `it speaks Chinese`() {
        host.failsWith = HttpStatusCode.GatewayTimeout
        open(AppLanguage.ZH_HANS)
        waitFor("artifacts-failed")
        composeRule.onNodeWithText("产物").assertIsDisplayed()
        composeRule.onNodeWithText("无法加载产物").assertIsDisplayed()
        composeRule.onNodeWithText("MacBook Pro 没有回应。").assertIsDisplayed()
        composeRule.onNodeWithText("重试").assertIsDisplayed()
    }

    @Test
    fun `the filters stand where their grey ones stood, and take a touch around their edge`() {
        // What is stored comes while the computer still thinks about it, and then it fails.
        host.failsWith = HttpStatusCode.GatewayTimeout
        val answer = CompletableDeferred<Unit>()
        host.gate = answer
        open()
        waitFor("sheet-skeleton")
        val grey = composeRule.onNodeWithTag("sheet-skeleton", useUnmergedTree = true).getUnclippedBoundsInRoot().top

        host.storeSampleArtifacts()
        answer.complete(Unit)
        waitFor("artifacts-filter-changes")
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()
        val filter = composeRule.onNodeWithTag("artifacts-filter-changes").getUnclippedBoundsInRoot()
        assertEquals("height of a filter", 32f, (filter.bottom - filter.top).value, 0.6f)
        assertEquals("they jumped", grey.value + 8f, filter.top.value, 0.6f)

        composeRule.onNodeWithTag("artifacts-filter-changes").performTouchInput { click(Offset(centerX, -6.dp.toPx())) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("artifacts-filter-changes").assertIsSelected()
    }

    @Test
    fun `a document opens full screen and a file in the same sheet, and Back returns to the list`() {
        host.storeSampleArtifacts()
        host.failsWith = HttpStatusCode.GatewayTimeout
        open()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Move transfers to the outbox").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-rich-artifact-viewer").assertIsDisplayed()
        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-rich-artifact-viewer").assertDoesNotExist()

        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasText("TransferLedger.kt", substring = true))
        composeRule.onNode(hasText("TransferLedger.kt", substring = true)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-single-file-diff").assertIsDisplayed()
        // The file has rows of its own, and they are the only ones.
        val lists = composeRule.onAllNodesWithTag("sheet-list", useUnmergedTree = true)
        lists.assertCountEquals(1)
        lists[0].assert(hasAnyAncestor(hasTestTag("sheet-single-file-diff")))
        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-single-file-diff").assertDoesNotExist()
        composeRule.onNodeWithTag("sheet-list").assertIsDisplayed()
        assertEquals(false, exists("btn-close-overview"))
    }

    @Test
    fun `a new conversation starts with no artifacts instead of the previous conversation's rows`() {
        host.storeSampleArtifacts()
        host.failsWith = HttpStatusCode.InternalServerError
        host.coordinator.createLocalDraftConversation(projectSlug = "demo-repo", title = "Brand new chat")
        open()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("overview-empty-state").assertIsDisplayed()
        composeRule.onNodeWithText("No artifacts yet").assertIsDisplayed()
        assertEquals(false, exists("artifacts-failed"))
        assertEquals(false, exists("sheet-skeleton"))
        composeRule.onAllNodesWithText("Move transfers to the outbox").assertCountEquals(0)
        composeRule.onAllNodesWithText("TransferLedger.kt", substring = true).assertCountEquals(0)
    }

    private companion object {
        const val WAIT_MS = 20_000L
        const val NO_ARTIFACTS = """{"artifactSnapshots":[]}"""
        const val GOOGLE_SIGN_IN = "Your Google sign-in has expired. Sign in again, then retry."
    }
}
