package dev.antigravity.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import dev.antigravity.android.core.platform.AndroidLiveUpdateBuilder
import dev.antigravity.android.ui.launch.launchPictureOf
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.HostProjectionShard
import dev.antigravity.shared.domain.InMemoryProjectionStorage
import dev.antigravity.shared.domain.ProjectionStoragePort
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.platform.SecretStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Which starts of the real page show the launch picture, and that nothing keeps it up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-mdpi")
class LaunchStartTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var coordinator: AntigravityCoreCoordinator? = null

    @After
    fun close() {
        useCoordinator(null)
        coordinator?.let { runBlocking { it.close() } }
    }

    private fun useCoordinator(value: AntigravityCoreCoordinator?) {
        // The app of the test makes its own in the background: if that ended after ours is in, it would take ours out again.
        if (value != null) AppGraph.coordinator(context)
        AppGraph::class.java.getDeclaredField("coordinatorInstance").apply { isAccessible = true }.set(AppGraph, value)
    }

    private fun makeCoordinator(
        secrets: SecretStore = InMemorySecretStore(),
        storage: ProjectionStoragePort = InMemoryProjectionStorage(),
    ) = AntigravityCoreCoordinator(
        secretStore = secrets,
        projectionStorage = storage,
        autoPreloadConversations = false,
        enableForegroundHeartbeatLoop = false,
        enablePostConnectHydration = false,
    ).also { coordinator = it }

    private fun useCoordinator() = makeCoordinator().also { useCoordinator(it) }

    // ---------------------------------------------------------------- the stored data can't be read

    @Test
    fun aStoreThatFailsDoesNotKeepThePictureUp() {
        val coordinator = makeCoordinator(
            secrets = object : SecretStore by InMemorySecretStore() {
                override suspend fun loadCredentials(): SavedBackendCredentials? = throw IllegalStateException("Keystore is locked")
            },
            storage = object : ProjectionStoragePort by InMemoryProjectionStorage() {
                override suspend fun loadAllHostShards(): List<HostProjectionShard> = throw IllegalStateException("Disk is full")
            },
        )
        assertFalse(coordinator.isLaunchDataReady.value)
        // Only now: the app of the test reads its store in the background as well.
        useCoordinator(coordinator)
        AppGraph.prewarmAsync(context)
        runBlocking { withTimeout(10_000) { coordinator.isLaunchDataReady.first { it } } }
    }

    // ---------------------------------------------------------------- the system's launch screen

    private fun FrameLayout.add(left: Int, top: Int, width: Int, height: Int) = View(context).also {
        addView(it, FrameLayout.LayoutParams(width, height).apply { setMargins(left, top, 0, 0) })
    }

    /** A launch screen on a page of its own: only what is in a window knows where it is. */
    private fun onScreen(fill: FrameLayout.() -> View?): Pair<FrameLayout, View?> {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val screen = FrameLayout(context)
        val icon = screen.fill()
        activity.get().setContentView(screen)
        activity.visible()
        return screen to icon
    }

    @Test
    fun theMarkAndTheWordsStayWhereTheSystemHadThem() {
        val (screen, icon) = onScreen {
            add(126, 377, 160, 160).also {
                add(0, 0, 0, 0)
                add(106, 775, 200, 80)
            }
        }
        val picture = requireNotNull(launchPictureOf(screen, icon, discShare = 1f, page = screen))
        assertEquals(Offset(206f, 457f), picture.middle)
        assertEquals(160f, picture.disc)
        assertEquals(41f, picture.ringRadius, 0.01f)
        assertEquals(11f, picture.ringLine, 0.01f)
        assertEquals(Rect(106f, 775f, 306f, 855f), picture.words)
    }

    @Test
    fun beforeAndroid12TheIconIsLargerThanItsDiscAndThereAreNoWords() {
        val (screen, icon) = onScreen { add(86, 337, 240, 240) }
        val picture = requireNotNull(launchPictureOf(screen, icon, discShare = 2f / 3f, page = screen))
        assertEquals(Offset(206f, 457f), picture.middle)
        assertEquals(160f, picture.disc, 0.01f)
        assertNull(picture.words)
    }

    @Test
    fun aLaunchScreenWithoutAnIconHasNoPicture() {
        val (screen, icon) = onScreen { add(0, 0, 0, 0) }
        assertNull(launchPictureOf(screen, icon = null, discShare = 1f, page = screen))
        assertNull(launchPictureOf(screen, icon, discShare = 1f, page = screen))
    }

    // ---------------------------------------------------------------- the real page

    private fun freshProcess(isForPage: Boolean = true) = AppGraph.launchGate.processStarted(isForPage)

    private val fromIcon = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(context, MAIN)

    private fun overlay() = composeRule.onAllNodesWithTag("launch-overlay", useUnmergedTree = true)

    private fun opened(intent: Intent, check: (ActivityScenario<MainActivity>) -> Unit) {
        composeRule.mainClock.autoAdvance = false
        ActivityScenario.launch<MainActivity>(intent).use(check)
    }

    @Test
    fun aStartFromTheIconShowsThePictureAndTheNextOneDoesNot() {
        useCoordinator().endLaunchDataWait()
        freshProcess()
        opened(fromIcon) { scenario ->
            overlay().assertCountEquals(1)
            assertTrue("Chromium waits", AppGraph.launchGate.isMoving.value)
            // Nothing says here that the system's launch screen is gone: it ends all the same.
            composeRule.mainClock.advanceTimeBy(700)
            overlay().assertCountEquals(1)
            composeRule.mainClock.advanceTimeBy(400)
            overlay().assertCountEquals(0)
            composeRule.onAllNodesWithTag("welcome-pairing-screen").assertCountEquals(1)
            composeRule.mainClock.advanceTimeByFrame()
            assertFalse("and starts now", AppGraph.launchGate.isMoving.value)
            scenario.recreate()
            overlay().assertCountEquals(0)
            assertFalse(AppGraph.launchGate.isMoving.value)
        }
        opened(fromIcon) { overlay().assertCountEquals(0) }
    }

    /** Android ends the process of an app that nobody looks at. Its page comes back with its state, in a new process. */
    @Test
    fun aPageThatComesBackInANewProcessShowsThePictureToo() {
        useCoordinator().endLaunchDataWait()
        freshProcess()
        opened(fromIcon) { scenario ->
            overlay().assertCountEquals(1)
            composeRule.mainClock.advanceTimeBy(1_100)
            overlay().assertCountEquals(0)
            freshProcess()
            scenario.recreate()
            overlay().assertCountEquals(1)
            assertTrue(AppGraph.launchGate.isMoving.value)
            composeRule.mainClock.advanceTimeBy(1_100)
            overlay().assertCountEquals(0)
        }
    }

    @Test
    fun aProcessThatWasStartedInTheBackgroundShowsNothingHoweverLateItIsOpened() {
        useCoordinator()
        freshProcess(isForPage = false)
        opened(fromIcon) { overlay().assertCountEquals(0) }
    }

    @Test
    fun verifyAndShowcaseScenesShowNothing() {
        listOf("pocketion://verify/agents-home", "pocketion://showcase/welcome").forEach { link ->
            freshProcess()
            opened(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setClassName(context, MAIN)) { overlay().assertCountEquals(0) }
        }
    }

    @Test
    fun aNotificationAndALinkFadeAsSoonAsTheDataIsThere() {
        useCoordinator().endLaunchDataWait()
        val notification = Intent(Intent.ACTION_VIEW).putExtra(AndroidLiveUpdateBuilder.EXTRA_CASCADE_ID, "chat-1")
        val link = Intent(Intent.ACTION_VIEW, Uri.parse("pocketion://cascade/chat-1"))
        listOf(notification, link).forEach { intent ->
            freshProcess()
            opened(intent.setClassName(context, MAIN)) {
                overlay().assertCountEquals(1)
                composeRule.mainClock.advanceTimeBy(350)
                overlay().assertCountEquals(0)
            }
        }
    }

    @Test
    fun goingToTheBackgroundTakesThePictureAway() {
        useCoordinator()
        freshProcess()
        opened(fromIcon) { scenario ->
            overlay().assertCountEquals(1)
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            composeRule.mainClock.advanceTimeByFrame()
            overlay().assertCountEquals(0)
        }
    }

    private companion object {
        const val MAIN = "dev.antigravity.android.MainActivity"
    }
}
