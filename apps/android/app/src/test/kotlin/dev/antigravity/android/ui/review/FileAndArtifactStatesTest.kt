package dev.antigravity.android.ui.review

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.LocalGoogleSignIn
import dev.antigravity.android.ui.automations.AutomationLiveHost
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.ArtifactSnapshot
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** One changed file and one artifact: what they say until the computer has answered, and when it gave nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class FileAndArtifactStatesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val host = AutomationLiveHost(name = "MacBook Pro").apply { openSampleConversation() }
    private var signIns = 0

    @After
    fun close() = host.close()

    private fun exists(tag: String) = composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(tag: String) = composeRule.waitUntil("no $tag", WAIT_MS) { exists(tag) }

    @Test
    fun `Retry in a long wait doesn't say that the file has no changes`() {
        val answer = CompletableDeferred<Unit>()
        host.gate = answer
        composeRule.setContent {
            AntigravityTheme {
                SingleFileDiffSheet(
                    coordinator = host.coordinator,
                    filePath = "/Users/dev/ledger-svc/src/TransferLedger.kt",
                    stepIndex = null,
                    onDismiss = {},
                    onOpenFullReview = null,
                )
            }
        }
        waitFor(FILE_BARS)
        composeRule.mainClock.advanceTimeBy(10_500)
        composeRule.onNodeWithTag("btn-loading-way-out").performClick()
        repeat(60) { frame ->
            composeRule.mainClock.advanceTimeByFrame()
            assertFalse("no changes in frame $frame", exists("single-file-no-lines"))
            assertFalse("failed in frame $frame", exists("diff-load-failed"))
        }

        answer.complete(Unit)
        waitFor("single-file-no-lines")
        assertFalse(exists(FILE_BARS))
    }

    @Test
    fun `a file that isn't there yet shows nothing for 300 ms, and no empty box`() {
        host.gate = CompletableDeferred()
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AntigravityTheme {
                SingleFileDiffSheet(
                    coordinator = host.coordinator,
                    filePath = "/Users/dev/ledger-svc/src/TransferLedger.kt",
                    stepIndex = null,
                    onDismiss = {},
                    onOpenFullReview = null,
                )
            }
        }
        repeat(15) { frame ->
            composeRule.mainClock.advanceTimeByFrame()
            assertFalse("bars in frame $frame", exists(FILE_BARS))
            assertFalse("an empty box in frame $frame", exists("sheet-section-box"))
        }
        composeRule.mainClock.advanceTimeBy(200)
        assertTrue(exists(FILE_BARS))
    }

    private fun openArtifact() = composeRule.setContent {
        AntigravityTheme {
            CompositionLocalProvider(LocalGoogleSignIn provides { signIns += 1 }) {
                RichArtifactViewerSheet(coordinator = host.coordinator, artifact = WITHOUT_TEXT, onDismiss = {})
            }
        }
    }

    @Test
    fun `an artifact that didn't come says so, and its card stays while it is tried again`() {
        host.failsWith = HttpStatusCode.GatewayTimeout
        openArtifact()
        waitFor(ARTIFACT_FAILED)
        composeRule.onNodeWithText("Couldn’t load the artifact").assertIsDisplayed()

        val answer = CompletableDeferred<Unit>()
        host.gate = answer
        composeRule.onNodeWithTag("btn-artifact-retry").performClick()
        composeRule.mainClock.advanceTimeBy(1_500)
        composeRule.onNodeWithTag(ARTIFACT_FAILED).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-artifact-retry").assertIsNotEnabled()
        answer.complete(Unit)
    }

    @Test
    fun `an artifact behind an expired Google sign-in leads to the sign-in`() {
        host.failsWith = HttpStatusCode.Unauthorized
        openArtifact()
        waitFor(ARTIFACT_FAILED)
        composeRule.onNodeWithText("Your Google sign-in has expired. Sign in again, then retry.").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in to Google").performClick()
        assertEquals(1, signIns)
    }

    private companion object {
        const val WAIT_MS = 20_000L
        const val FILE_BARS = "single-file-loading-skeleton"
        const val ARTIFACT_FAILED = "artifact-load-failed"
        val WITHOUT_TEXT = ArtifactSnapshot(
            artifactPath = "file:///Users/dev/ledger-svc/brain/walkthrough.md",
            title = "What changed and why",
            summary = "Ready · v2",
            kind = ArtifactKind.WALKTHROUGH,
            content = "",
        )
    }
}
