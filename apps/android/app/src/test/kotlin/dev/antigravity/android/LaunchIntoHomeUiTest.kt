package dev.antigravity.android

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.core.graphics.ColorUtils
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.launch.LaunchClock
import dev.antigravity.android.ui.launch.LaunchCover
import dev.antigravity.android.ui.launch.LaunchDataEffect
import dev.antigravity.android.ui.launch.LaunchMotion
import dev.antigravity.android.ui.launch.LaunchPageHost
import dev.antigravity.android.ui.launch.LaunchPicture
import dev.antigravity.android.ui.launch.LaunchStart
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.HostProjectionShard
import dev.antigravity.shared.domain.InMemoryProjectionStorage
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.LaunchPage
import dev.antigravity.shared.model.LaunchShow
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.LiveCookieProvider
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** The launch picture over the real Home, frame by frame, with a store that holds a computer, its project and its lists. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-mdpi")
class LaunchIntoHomeUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val hostId = "00000000-0000-0000-0000-000000000010"
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val answer = CompletableDeferred<Unit>()

    /** The stored sign-in is read when this is done. Null: at once. */
    private var signIn: CompletableDeferred<Unit>? = null
    private lateinit var coordinator: AntigravityCoreCoordinator
    private lateinit var motion: LaunchMotion
    private var shownMotion by mutableStateOf<LaunchMotion?>(null)
    private val clock = LaunchClock()

    @After
    fun close() {
        answer.complete(Unit)
        background.cancel()
        if (::coordinator.isInitialized) runBlocking { coordinator.close() }
    }

    private fun chat(id: String, status: CortexStepStatus, isUnread: Boolean = false, minutesAgo: Int) = CascadeSummary(
        cascadeId = id,
        title = "Chat $id",
        projectSlug = "SampleApp",
        workspaceUri = "file:///demo/SampleApp",
        status = status,
        stepCount = 3,
        isUnread = isUnread,
        updatedAtEpochMs = System.currentTimeMillis() - minutesAgo * 60_000L,
        originInstanceUuid = hostId,
        originHostName = "demo-mac",
    )

    private fun manyChats() = listOf(
        chat("ask-1", CortexStepStatus.WAITING, minutesAgo = 1),
        chat("ask-2", CortexStepStatus.WAITING, minutesAgo = 2),
        chat("unread-1", CortexStepStatus.DONE, isUnread = true, minutesAgo = 3),
        chat("unread-2", CortexStepStatus.DONE, isUnread = true, minutesAgo = 4),
    )

    private fun coordinatorWith(chats: List<CascadeSummary>, isPaired: Boolean = true): AntigravityCoreCoordinator = runBlocking {
        val storage = InMemoryProjectionStorage()
        val secrets = InMemorySecretStore()
        if (isPaired) {
            storage.saveKnownHosts(
                listOf(RemoteHostInstance(instanceId = hostId, hostname = "demo-mac", endpointUrl = "https://antigravity.google.com/r/$hostId")),
            )
            storage.saveHostShards(
                listOf(
                    HostProjectionShard(
                        hostKey = "host:$hostId",
                        instanceId = hostId,
                        hostname = "demo-mac",
                        summaries = chats,
                        projects = listOf(
                            ProjectWorkspace(
                                id = "repo-1",
                                name = "SampleApp",
                                pathDisplay = "~/SampleApp",
                                workspaceUri = "file:///demo/SampleApp",
                                hostName = "demo-mac",
                                activeBranch = "feat/launch",
                                originInstanceUuid = hostId,
                            ),
                        ),
                    ),
                ),
            )
            secrets.saveCredentials(
                SavedBackendCredentials(
                    endpointUrlString = "https://antigravity.google.com/r/$hostId",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    hostname = "demo-mac",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    authUser = "0",
                    resolvedInstanceUuid = hostId,
                    relayApiKey = "AI" + "zaSyLAUNCHUITEST00000000000000000000",
                ),
            )
        }
        val engine = MockEngine {
            answer.await()
            respond("{}", HttpStatusCode.ServiceUnavailable)
        }
        AntigravityCoreCoordinator(
            secretStore = secrets,
            projectionStorage = storage,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
            liveCookieProvider = signIn?.let { read ->
                object : LiveCookieProvider {
                    override suspend fun readCookieHeader(targetOrigin: String): String? = null.also { read.await() }
                }
            },
            clientFactory = { h, csrf, cookie, authUser, uuid, key, tls ->
                AntigravityKmpRpcClient(
                    host = h, csrfToken = csrf, sessionCookie = cookie, authUser = authUser, resolvedInstanceUuid = uuid,
                    relayApiKey = key, tlsConfig = tls, httpClientOverride = HttpClient(engine),
                )
            },
        )
    }

    /** What `AppGraph.prewarmAsync` does. The computer never answers. */
    private fun readStore() {
        background.launch {
            coordinator.hydrateOfflineCache()
            runCatching { coordinator.restoreSavedSession(startSummaryStream = false) }
        }
        runBlocking { withTimeout(20_000) { coordinator.isLaunchDataReady.first { it } } }
    }

    /** The page as `MainActivity` puts it together. */
    private fun open(
        chats: List<CascadeSummary> = manyChats(),
        isPaired: Boolean = true,
        reduceMotion: Boolean = false,
        isAppDark: Boolean = false,
    ) {
        coordinator = coordinatorWith(chats, isPaired)
        motion = requireNotNull(
            LaunchMotion.of(
                LaunchStart(
                    isFirst = true,
                    startedInBackground = false,
                    isStaged = false,
                    isFromIcon = true,
                    reduceMotion = reduceMotion,
                ),
                showsMark = true,
                showsWords = true,
                clock = clock::ms,
            ),
        )
        shownMotion = motion
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            Box(Modifier.fillMaxSize()) {
                val shown = shownMotion
                LaunchPageHost(shown, isAppDark = isAppDark) {
                    AntigravityAppRoot(
                        coordinator = coordinator,
                        darkThemeOverride = isAppDark,
                        onLaunchPageChanged = { shown?.pageChanged(it) },
                    )
                }
                if (shown != null) {
                    LaunchDataEffect(shown, coordinator)
                    LaunchCover(shown, clock, isAppDark = isAppDark)
                }
            }
        }
        frame()
        composeRule.runOnUiThread {
            motion.start(LaunchPicture(middle = Offset(206f, 457.5f), words = Rect(106f, 775f, 306f, 855f)))
        }
    }

    private fun frame(count: Int = 1) = repeat(count) {
        Snapshot.sendApplyNotifications()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
    }

    /** Until the picture opens. Returns after the frame in which it does. */
    private fun waitForGo() {
        var frames = 0
        while (motion.isCovering) {
            frame()
            assertTrue("it always goes", frames++ < 70)
        }
    }

    private fun runToEnd() {
        var frames = 0
        while (!motion.isOver) {
            frame()
            assertTrue("it always ends", frames++ < 90)
        }
        frame(2)
    }

    private fun picture(): Bitmap = composeRule.runOnUiThread {
        val view = composeRule.activity.window.decorView
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    }

    private fun nodes(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true)

    private fun assertHomeIsWhole() {
        nodes("welcome-pairing-screen").assertCountEquals(0)
        composeRule.onAllNodesWithText("No Project").assertCountEquals(0)
        composeRule.onAllNodes(hasText("SampleApp") and hasAnyAncestor(hasTestTag("home-project-picker")), useUnmergedTree = true)
            .assertCountEquals(1)
        composeRule.onAllNodes(hasText("feat/launch") and hasAnyAncestor(hasTestTag("home-branch-picker")), useUnmergedTree = true)
            .assertCountEquals(1)
        nodes("home-needs-approval-banner").assertCountEquals(1)
        nodes("home-unread-item-unread-1").assertCountEquals(1)
    }

    /** The marks of the lists look the same as on a Home that had no launch at all. */
    private fun assertMarksAreAllThere() {
        val after = picture()
        composeRule.runOnUiThread { shownMotion = null }
        frame(2)
        val without = picture()
        val top = composeRule.onNodeWithTag("home-needs-approval-banner").getUnclippedBoundsInRoot().top.value.toInt()
        val bottom = composeRule.onNodeWithTag("home-unread-item-unread-2").getUnclippedBoundsInRoot().bottom.value.toInt()
        var different = 0
        for (y in top until bottom) for (x in 16 until 72) if (after.getPixel(x, y) != without.getPixel(x, y)) different++
        assertEquals("marks from $top to $bottom", 0, different)
        val dot = composeRule.onNodeWithTag("home-unread-item-unread-1").getUnclippedBoundsInRoot()
        val emerald = colours.slotEmerald.toArgb()
        val y = ((dot.top + dot.bottom) / 2).value.toInt()
        assertTrue("the dot of the first unread row", (16 until 72).any { x -> after.getPixel(x, y) == emerald })
    }

    // ---------------------------------------------------------------- Home's first picture

    @Test
    fun homeIsWholeInItsFirstPictureAndStaysSo() {
        open()
        // Nothing is read yet: under the picture there is still Welcome.
        nodes("welcome-pairing-screen").assertCountEquals(1)
        assertEquals(LaunchPage.WELCOME, motion.page)
        frame(3)
        readStore()
        waitForGo()
        assertEquals(LaunchShow.OPEN, motion.show)
        assertEquals("it did not have to wait for the longest time", 300f, requireNotNull(motion.go), 17f)
        assertHomeIsWhole()
        val hello = composeRule.onNodeWithTag("home-greeting", useUnmergedTree = true).fetchSemanticsNode().positionOnScreen
        while (!motion.isOver) {
            frame()
            assertHomeIsWhole()
        }
        val helloAfter = composeRule.onNodeWithTag("home-greeting", useUnmergedTree = true).fetchSemanticsNode().positionOnScreen
        assertTrue("the greeting only grows with Home: $hello, $helloAfter", (hello - helloAfter).getDistance() < 60f)
    }

    @Test
    fun dataThatComesLateIsWaitedForAndHomeIsWholeThenToo() {
        open()
        frame(30)
        assertTrue(motion.isCovering)
        readStore()
        waitForGo()
        assertTrue("${motion.go}", requireNotNull(motion.go) in 480f..620f)
        assertHomeIsWhole()
    }

    @Test
    fun withoutAComputerItOpensWelcomeWithoutIons() {
        open(isPaired = false)
        readStore()
        waitForGo()
        assertEquals(LaunchShow.OPEN, motion.show)
        nodes("welcome-pairing-screen").assertCountEquals(1)
        assertEquals(0, ionsNow())
        runToEnd()
        nodes("launch-overlay").assertCountEquals(0)
    }

    // ---------------------------------------------------------------- ions and marks

    /** As drawn, one dp is one pixel: the ring of the computer that is still connecting. */
    private fun computerMarkWidth(): Float =
        composeRule.onNodeWithTag("host-switcher-loading-indicator", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.width

    private fun ionColoursNow(): List<Color> = buildList {
        composeRule.runOnUiThread { motion.forEachIon(motion.drawnMs) { color, _, _ -> add(color) } }
    }

    private fun ionsNow(): Int = ionColoursNow().size

    private val colours = AntigravityDesignTokens.extendedColors(darkTheme = false)

    @Test
    fun theComputerAndTheFirstThreeRowsHaveIonsAndLand() {
        open()
        readStore()
        frame(8)
        assertEquals("the computer's turns while it waits", 1, ionsNow())
        waitForGo()
        assertEquals(
            "the ring of a computer that is tried, two that ask, one that is unread",
            listOf(colours.brandRingStroke, colours.slotAmber, colours.slotAmber, colours.slotEmerald),
            ionColoursNow(),
        )
        assertEquals("the real mark is hidden until its ion is there", 0f, computerMarkWidth())
        runToEnd()
        assertEquals("as large as it always is", UeSpec.Computer.MARK.toFloat(), computerMarkWidth())
        assertMarksAreAllThere()
    }

    /** Reading the sign-in can take longer than reading the lists. Nobody has asked the computer by then. */
    @Test
    fun aComputerWhoseFirstTryIsOpenHasTheColourOfItsRingFromTheStart() {
        val read = CompletableDeferred<Unit>()
        signIn = read
        open()
        val seen = mutableSetOf<Color>()
        fun watch(frames: Int) = repeat(frames) {
            frame()
            // The computer's comes first. In the frame in which it opens the rows have theirs too.
            seen += ionColoursNow().take(1)
        }
        runBlocking { coordinator.hydrateOfflineCache() }
        watch(12)
        assertEquals("Home is there with its lists, its computer isn't read yet", LaunchPage.HOME, motion.page)
        assertFalse(coordinator.connectionState.value.hasPairedBackend)
        assertEquals(setOf(colours.brandRingStroke), seen)
        background.launch { runCatching { coordinator.restoreSavedSession(startSummaryStream = false) } }
        runBlocking { withTimeout(20_000) { coordinator.isLaunchDataReady.first { it } } }
        watch(12)
        assertTrue(coordinator.connectionState.value.hasPairedBackend)
        assertFalse("the sign-in is still being read", coordinator.connectionState.value.isConnecting)
        read.complete(Unit)
        runBlocking { withTimeout(20_000) { coordinator.connectionState.first { it.isConnecting } } }
        while (motion.isCovering) watch(1)
        assertEquals(LaunchShow.OPEN, motion.show)
        assertEquals("neither green nor coral on the way", setOf(colours.brandRingStroke), seen)
    }

    /** The ion turns on the launch picture, and that has the phone's appearance. */
    private fun assertIonOfATriedComputerCanBeSeen(isAppDark: Boolean) {
        open(isAppDark = isAppDark)
        readStore()
        frame(8)
        assertTrue(motion.isCovering)
        val ground = composeRule.activity.getColor(R.color.launch_background)
        val contrast = ColorUtils.calculateContrast(ionColoursNow().single().toArgb(), ground)
        assertTrue("$contrast : 1", contrast > 10.0)
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-night-mdpi")
    fun onADarkPhoneTheIonOfALightAppCanBeSeen() = assertIonOfATriedComputerCanBeSeen(isAppDark = false)

    @Test
    fun onALightPhoneTheIonOfADarkAppCanBeSeen() = assertIonOfATriedComputerCanBeSeen(isAppDark = true)

    @Test
    fun withoutANetworkTheComputersIonIsCoralAndNothingWaits() {
        open()
        coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
        readStore()
        waitForGo()
        assertEquals(300f, requireNotNull(motion.go), 17f)
        assertEquals(colours.slotCoral, ionColoursNow().first())
        assertHomeIsWhole()
        runToEnd()
        assertMarksAreAllThere()
    }

    @Test
    fun withoutRowsThereIsOneIon() {
        open(chats = listOf(chat("done", CortexStepStatus.DONE, minutesAgo = 5)))
        readStore()
        waitForGo()
        assertEquals(1, ionsNow())
    }

    @Test
    fun aRunningRowHasNoIon() {
        open(chats = listOf(chat("running", CortexStepStatus.IN_PROGRESS, minutesAgo = 1)))
        readStore()
        waitForGo()
        assertEquals(1, ionsNow())
    }

    // ---------------------------------------------------------------- the finger, another page, the background

    @Test
    fun beforeItGoesThePictureTakesTheFingerAndFromThenOnHomeHasIt() {
        open()
        readStore()
        frame(12)
        assertTrue(motion.isCovering)
        nodes("home-unread-item-unread-1").assertCountEquals(1)
        composeRule.onNodeWithTag("home-unread-item-unread-1").performTouchInput { down(center); up() }
        frame(2)
        assertEquals(LaunchPage.HOME, motion.page)

        waitForGo()
        composeRule.onNodeWithTag("home-unread-item-unread-1").performClick()
        frame(3)
        assertEquals("it opened the conversation", LaunchPage.OTHER, motion.page)
    }

    @Test
    fun aPageChangeInTheMiddleLeavesEveryMarkInItsPlace() {
        open()
        readStore()
        waitForGo()
        frame(6)
        composeRule.onNodeWithTag("home-unread-item-unread-2").performClick()
        frame(2)
        assertFalse("Home no longer moves", motion.isHomeMoving)
        assertTrue("what is left of the picture fades", motion.isOverlayShown)
        runToEnd()
        nodes("launch-overlay").assertCountEquals(0)
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        frame(40)
        assertHomeListsAreThere()
        assertMarksOfWaitingRowsAreThere()
    }

    /** Opening a conversation marks it read, so the lists are shorter than before. */
    private fun assertHomeListsAreThere() {
        nodes("home-needs-approval-banner").assertCountEquals(1)
        nodes("home-unread-item-unread-1").assertCountEquals(1)
    }

    private fun assertMarksOfWaitingRowsAreThere() {
        val after = picture()
        composeRule.runOnUiThread { shownMotion = null }
        frame(2)
        val without = picture()
        val row = composeRule.onNodeWithTag("home-needs-approval-banner").getUnclippedBoundsInRoot()
        val different = (row.top.value.toInt() until row.bottom.value.toInt()).sumOf { y ->
            (16 until 72).count { x -> after.getPixel(x, y) != without.getPixel(x, y) }
        }
        assertEquals(0, different)
    }

    @Test
    fun goingToTheBackgroundInTheMiddleLeavesEveryMarkInItsPlace() {
        open()
        readStore()
        waitForGo()
        frame(6)
        composeRule.runOnUiThread { motion.wentToBackground() }
        frame(2)
        nodes("launch-overlay").assertCountEquals(0)
        assertEquals("as large as it always is", UeSpec.Computer.MARK.toFloat(), computerMarkWidth())
        assertMarksAreAllThere()
    }

    // ---------------------------------------------------------------- the same picture as the system's

    /** On a real screen a dp is more than a pixel: words that are drawn small and enlarged would blur when the system's go. */
    @Test
    @Config(qualifiers = "w412dp-h915dp-xxhdpi")
    fun theWordsAreAsSharpAsTheOnesOfTheSystem() {
        open()
        frame()
        val left = 106 * 3
        val top = 775 * 3
        val system = Bitmap.createBitmap(200 * 3, 80 * 3, Bitmap.Config.ARGB_8888)
        composeRule.runOnUiThread {
            val canvas = Canvas(system)
            canvas.drawColor(composeRule.activity.getColor(R.color.launch_background))
            requireNotNull(composeRule.activity.getDrawable(R.drawable.launch_wordmark)).apply {
                setBounds(0, 0, system.width, system.height)
                draw(canvas)
            }
        }
        val ours = picture()
        var inked = 0
        var different = 0
        for (y in 0 until system.height) for (x in 0 until system.width) {
            val expected = system.getColor(x, y).luminance()
            if (expected < 0.5f) inked++
            if (abs(expected - ours.getColor(left + x, top + y).luminance()) > 0.2f) different++
        }
        assertTrue("there are words: $inked", inked > 1_000)
        assertTrue("$different of $inked pixels are not the system's", different < inked / 50)
    }

    // ---------------------------------------------------------------- the overlay in the tree

    @Test
    fun theOverlayIsInTheTreeOnlyWhileItIsShownAndSaysNothing() {
        open()
        val node = nodes("launch-overlay").fetchSemanticsNodes().single()
        assertEquals("only its tag", listOf(SemanticsProperties.TestTag), node.config.map { it.key })
        readStore()
        waitForGo()
        nodes("launch-overlay").assertCountEquals(1)
        runToEnd()
        nodes("launch-overlay").assertCountEquals(0)
    }

    @Test
    fun withoutAnimationsTheSamePictureFades() {
        open(reduceMotion = true)
        val first = picture()
        readStore()
        while (motion.isCovering) {
            assertTrue("it stands still", first.sameAs(picture()))
            frame()
        }
        assertEquals(LaunchShow.FADE, motion.show)
        assertTrue("it does not wait for a ring", requireNotNull(motion.go) < 200f)
        assertHomeIsWhole()
        assertEquals(0, ionsNow())
        runToEnd()
        assertMarksAreAllThere()
    }
}
