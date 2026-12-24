package dev.antigravity.android.ui.time

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.ui.chat.CommandOutputFullScreenDialog
import dev.antigravity.android.ui.chat.CommandOutputFullScreenPreview
import dev.antigravity.android.ui.chat.SwarmPostTime
import dev.antigravity.android.ui.feedback.FeedbackIssueSheet
import dev.antigravity.android.ui.review.ArtifactVersionCaption
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.FeedbackEnvironmentSnapshot
import dev.antigravity.shared.model.SwarmBoardPost
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The places that show a time or a length between other words. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class TimesInPlaceUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val now = PageNow(nowMs = 1_790_000_000_000L, utcOffsetSeconds = 0)

    private fun show(language: AppLanguage = AppLanguage.ENGLISH, content: @Composable () -> Unit) = composeRule.setContent {
        AntigravityTheme(darkTheme = true, language = language) {
            CompositionLocalProvider(LocalPageNow provides now, content = content)
        }
    }

    @Test
    fun aBoardPostShowsItsTimeThenTheComputersTextThenNothing() {
        var post by mutableStateOf(
            SwarmBoardPost(id = "p1", author = "reviewer", body = "Done.", timestampLabel = "10:42", createdAtEpochMs = now.nowMs - 300_000),
        )
        show { SwarmPostTime(post) }
        val time = composeRule.onNodeWithTag("swarm-post-time-p1")
        time.assertTextEquals("5m").assertContentDescriptionEquals("5 minutes ago")

        post = post.copy(createdAtEpochMs = 0L)
        composeRule.waitForIdle()
        time.assertTextEquals("10:42")

        post = post.copy(timestampLabel = "")
        composeRule.waitForIdle()
        time.assertDoesNotExist()
    }

    @Test
    fun aCommandSaysHowLongItTook() {
        var command by mutableStateOf(
            CommandOutputFullScreenPreview(
                commandLine = "go test ./...", output = "ok", exitCode = 0, durationMs = 42_000, hostLabel = null, isRunning = false,
            ),
        )
        show { CommandOutputFullScreenDialog(preview = command, onDismiss = {}) }
        composeRule.onNodeWithText("exit 0 · 42s", substring = true).assertIsDisplayed()

        command = command.copy(durationMs = 372_000)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("exit 0 · 6m", substring = true).assertIsDisplayed()

        command = command.copy(exitCode = null, isRunning = true)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("running · 6:12", substring = true).assertIsDisplayed()

        command = command.copy(exitCode = 0, durationMs = null, isRunning = false)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("6m", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("0s", substring = true).assertDoesNotExist()
    }

    @Test
    fun aPlanSaysItsVersionAndWhenItChanged() {
        var updatedAtMs by mutableStateOf<Long?>(now.nowMs - 300_000)
        show { ArtifactVersionCaption(version = 2, updatedAtMs = updatedAtMs, textStyle = LocalPocketIonStyle.current.typography.bodySmall) }
        composeRule.onNodeWithText("v2 · 5m ago").assertContentDescriptionEquals("v2 · 5 minutes ago")

        updatedAtMs = 0L
        composeRule.waitForIdle()
        composeRule.onNodeWithText("v2").assertIsDisplayed()
    }

    /** The report goes to the people who write the app, so it stays in English. */
    @Test
    fun aReportSaysInEnglishWhenTheLastErrorWas() {
        show(AppLanguage.ZH_HANS) {
            FeedbackIssueSheet(
                environment = FeedbackEnvironmentSnapshot(
                    deviceModel = "Pixel", osVersion = "Android 16", appVersion = "1.0", appBuild = "1", lastErrorCode = "HTTP 503",
                ),
                lastErrorAtMs = now.nowMs - 7_200_000,
                onDismiss = {},
            )
        }
        composeRule.onNodeWithText("HTTP 503 · 2h ago", substring = true, useUnmergedTree = true).assertExists()
    }
}
