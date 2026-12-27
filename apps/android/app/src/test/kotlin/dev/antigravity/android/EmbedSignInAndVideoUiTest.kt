package dev.antigravity.android

import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.view.View
import android.view.ViewGroup
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.lifecycle.Lifecycle
import dev.antigravity.android.core.ui.components.AndroidEmbedFileDetailCache
import dev.antigravity.android.core.ui.components.EmbedHost
import dev.antigravity.android.core.ui.components.LocalEmbedHost
import dev.antigravity.android.core.ui.components.LocalEmbedResourceResolver
import dev.antigravity.android.core.ui.components.PocketIonMarkdownContentView
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.EmbedResourceSource
import dev.antigravity.shared.model.EmbedSignInException
import dev.antigravity.shared.model.ResolvedEmbedResource
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowMediaMetadataRetriever
import org.robolectric.shadows.util.DataSource

/** Why a file isn't there when the sign-in was refused, and a video in a reply. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class EmbedSignInAndVideoUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val laptop = EmbedHost(name = "MacBook Pro")
    private var markdown by mutableStateOf("")

    @After
    fun forget() {
        AndroidEmbedFileDetailCache.clearAll()
        ShadowMediaMetadataRetriever.reset()
    }

    private fun show(
        source: String,
        language: AppLanguage = AppLanguage.ENGLISH,
        host: EmbedHost? = laptop,
        resolver: suspend (String) -> ResolvedEmbedResource?,
    ) {
        markdown = source
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                CompositionLocalProvider(
                    LocalAppLanguage provides language,
                    LocalEmbedHost provides host,
                    LocalEmbedResourceResolver provides resolver,
                ) {
                    Box(modifier = Modifier.width(412.dp).verticalScroll(rememberScrollState()).padding(16.dp)) {
                        PocketIonMarkdownContentView(markdown = markdown)
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun waitForText(text: String) {
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    // region Sign-in

    @Test
    fun pageSaysThatTheGoogleSignInExpired() {
        show(PAGE, resolver = { throw EmbedSignInException(isHostRefusal = false) })
        waitForText(GOOGLE_EXPIRED)
        composeRule.onNodeWithText("report.html").assertIsDisplayed()
        composeRule.onNodeWithTag("reply-retry").assertIsDisplayed()
    }

    @Test
    fun fileComesBackOnRetryOnceSomeoneIsSignedIn() {
        var isSignedIn = false
        var asked = 0
        show(FILE, resolver = { uri ->
            asked += 1
            if (!isSignedIn) throw EmbedSignInException(isHostRefusal = false)
            ResolvedEmbedResource(
                uri = uri,
                mimeType = "text/plain",
                textContent = "package ratelimit\n",
                source = EmbedResourceSource.REMOTE_HOST,
            )
        })
        waitForText(GOOGLE_EXPIRED)
        assertEquals(1, asked)

        isSignedIn = true
        composeRule.onNodeWithTag("reply-retry").performClick()
        waitForText("Go · 1 line")
        composeRule.onNodeWithText(GOOGLE_EXPIRED).assertDoesNotExist()
        assertEquals(2, asked)
    }

    @Test
    fun fileSaysWhichComputerRejectedThisPhone() {
        show(FILE, resolver = { throw EmbedSignInException(isHostRefusal = true) })
        waitForText("MacBook Pro refused access")
        composeRule.onNodeWithText("ratelimit.go").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertIsDisplayed()
    }

    @Test
    fun aComputerWithoutANameIsYours() {
        show(FILE, language = AppLanguage.ZH_HANS, host = null, resolver = { throw EmbedSignInException(isHostRefusal = true) })
        waitForText("你的电脑拒绝了访问")
    }

    @Test
    fun pictureSaysThatTheGoogleSignInExpired() {
        show(PICTURE, language = AppLanguage.ZH_HANS, resolver = { throw EmbedSignInException(isHostRefusal = false) })
        waitForText("Google 登录已过期。请重新登录，然后重试。")
        composeRule.onNodeWithText("重试").assertIsDisplayed()
    }

    @Test
    fun aPhoneWithoutANetworkSaysThatFirst() {
        show(
            PAGE,
            host = EmbedHost(name = "MacBook Pro", isOnline = false, isPhoneOnline = false),
            resolver = { throw EmbedSignInException(isHostRefusal = false) },
        )
        waitForText("This phone is offline")
    }

    @Test
    fun anExpiredSignInIsNotAComputerThatIsOff() {
        // Without a sign-in the app lists every computer as offline.
        show(
            PAGE,
            host = EmbedHost(name = "MacBook Pro", isOnline = false),
            resolver = { throw EmbedSignInException(isHostRefusal = false) },
        )
        waitForText(GOOGLE_EXPIRED)
    }

    @Test
    fun anyOtherFailureReadsAsBefore() {
        show(PAGE, resolver = { throw IllegalStateException("host error") })
        waitForText("Couldn’t load it from MacBook Pro")
    }

    // endregion

    // region Video

    @Test
    fun videoIsAsTallAsItsProportionsSay() {
        videoIs(width = 1920, height = 1080)
        show(VIDEO, resolver = ::video)
        // 380 wide between the margins: 380 * 9 / 16.
        waitForVideoHeight(214f)
        assertEquals(380f, composeRule.onNodeWithTag("embed-video").getUnclippedBoundsInRoot().width.value, 0.5f)
    }

    @Test
    fun uprightVideoStopsAtAThirdOfTheScreen() {
        videoIs(width = 1920, height = 1080, rotation = 90)
        show(VIDEO, resolver = ::video)
        waitForVideoHeight(305f)
    }

    @Test
    fun videoOfUnknownSizeKeepsItsHeight() {
        show(VIDEO, resolver = ::video)
        waitForVideoHeight(168f)
    }

    @Test
    fun videoPlaysFullScreenOverAndOverAndStopsWithTheApp() {
        show(VIDEO, resolver = ::video)
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("embed-video").fetchSemanticsNodes().isNotEmpty() }
        // Nothing plays in the conversation.
        assertEquals(null, ShadowDialog.getLatestDialog())

        composeRule.onNodeWithTag("embed-video").performClick()
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000) { shownVideo() != null }
        val shown = shownVideo()!!
        val player = RecordingPlayer()
        composeRule.runOnUiThread { shadowOf(shown).onPreparedListener.onPrepared(player) }
        assertTrue("A video in a reply plays in a loop", player.loops)
        assertTrue(shown.isPlaying)

        composeRule.runOnUiThread { shown.dispatchWindowVisibilityChanged(View.GONE) }
        assertFalse("It stops with the app", shown.isPlaying)
        // The system opens the video again when the app comes back: it waits for Play.
        composeRule.runOnUiThread { shadowOf(shown).onPreparedListener.onPrepared(player) }
        assertFalse(shown.isPlaying)
    }

    /** The system may take the surface, and the player with it, before it says that the window is gone. */
    @Test
    fun videoKeepsItsPlaceWhenThePlayerIsGoneBeforeTheWindow() {
        show(VIDEO, resolver = ::video)
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("embed-video").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("embed-video").performClick()
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000) { shownVideo() != null }
        val shown = shownVideo()!!
        composeRule.runOnUiThread {
            shadowOf(shown).onPreparedListener.onPrepared(RecordingPlayer())
            shown.seekTo(1_500)
        }

        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        composeRule.runOnUiThread {
            // What VideoView says once its player is released.
            shown.seekTo(0)
            shown.stopPlayback()
            shown.dispatchWindowVisibilityChanged(View.GONE)
            shadowOf(shown).onPreparedListener.onPrepared(RecordingPlayer())
        }
        assertEquals(1_500, shown.currentPosition)
        assertFalse("It waits for Play", shown.isPlaying)
    }

    private class RecordingPlayer : MediaPlayer() {
        var loops = false
        override fun setLooping(looping: Boolean) {
            loops = looping
        }
    }

    private fun shownVideo(): VideoView? {
        fun find(view: View): VideoView? = when (view) {
            is VideoView -> view
            is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
            else -> null
        }
        return ShadowDialog.getLatestDialog()?.window?.decorView?.let(::find)
    }

    private fun waitForVideoHeight(expected: Float) {
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("embed-video").fetchSemanticsNodes().any {
                abs(it.size.height / it.layoutInfo.density.density - expected) < 0.5f
            }
        }
        assertEquals(expected, composeRule.onNodeWithTag("embed-video").getUnclippedBoundsInRoot().height.value, 0.5f)
    }

    private fun videoIs(width: Int, height: Int, rotation: Int = 0) {
        // The name Robolectric has for every video that is read from memory.
        val source = DataSource.toDataSource("MediaDataSource")
        ShadowMediaMetadataRetriever.addMetadata(source, MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH, "$width")
        ShadowMediaMetadataRetriever.addMetadata(source, MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT, "$height")
        ShadowMediaMetadataRetriever.addMetadata(source, MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION, "$rotation")
    }

    @Suppress("RedundantSuspendModifier")
    private suspend fun video(uri: String) = ResolvedEmbedResource(
        uri = uri,
        mimeType = "video/mp4",
        binaryData = ByteArray(16) { it.toByte() },
        source = EmbedResourceSource.REMOTE_HOST,
    )

    // endregion

    private companion object {
        const val GOOGLE_EXPIRED = "Your Google sign-in has expired. Sign in again, then retry."
        const val PAGE = "<agent-embed src=\"file:///w/report.html\"></agent-embed>"
        const val FILE = "<agent-embed src=\"file:///w/ratelimit.go\"></agent-embed>"
        const val PICTURE = "![p99](file:///w/load-test-p99.png)"
        const val VIDEO = "<agent-embed src=\"file:///w/demo.mp4\"></agent-embed>"
    }
}
