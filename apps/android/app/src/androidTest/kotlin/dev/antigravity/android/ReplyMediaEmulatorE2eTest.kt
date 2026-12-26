package dev.antigravity.android

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.ActivityManager
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.webkit.WebView
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import dev.antigravity.android.core.ui.components.AndroidEmbedFileDetailCache
import dev.antigravity.android.core.ui.components.EmbedHost
import dev.antigravity.android.core.ui.components.LocalEmbedHost
import dev.antigravity.android.core.ui.components.LocalEmbedResourceResolver
import dev.antigravity.android.core.ui.components.PocketIonMarkdownContentView
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.InMemoryProjectionStorage
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.LiveCookieProvider
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.platform.SilentCookieRenewalResult
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.SapisidHashGenerator
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.plugin
import io.ktor.http.URLProtocol
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * What a reply shows, where only a real Android can tell: the system's share sheet, a video that really plays, and a
 * computer that refuses this phone.
 *
 * The app is the real one ([MainActivity] with its own coordinator, network client, WebView and player). The computer it is
 * connected to is [LocalComputer], a small HTTP server of this test.
 *
 * The log of a run shows the first line of a failure and no more, so that line carries all of it: what was on the screen
 * and what the computer was asked for. See [reported].
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class ReplyMediaEmulatorE2eTest {

    /** Like in the app, what a screen waits for goes on on the main thread, not on the thread that has the answer. */
    @get:Rule
    val composeRule = createEmptyComposeRule(StandardTestDispatcher())

    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val phone: UiAutomation = instrumentation.uiAutomation
    private val app: Context = instrumentation.targetContext
    private val computer = LocalComputer()
    private val clip: ByteArray by lazy { instrumentation.context.assets.open(CLIP).use { it.readBytes() } }

    @Before
    fun start() {
        // Otherwise the system asks for it on top of the conversation.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            phone.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        computer.start()
    }

    @After
    fun stop() {
        runBlocking { runCatching { AppGraph.coordinator(app).disconnectAndClearCredentials() } }
        computer.close()
        AndroidEmbedFileDetailCache.clearAll()
    }

    // region The system's share sheet

    @Test
    fun aWideDiagramGoesToTheShareSheetAsOnePicture() {
        val shared = AtomicReference<Intent>()
        val watch = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action == Intent.ACTION_CHOOSER) shared.set(intent)
                return null // It opens for real.
            }
        }
        inReply("emulator-share", "Here is the flow.\n\n```mermaid\n$WIDE_DIAGRAM\n```") {
            waitFor("The diagram is drawn, and wider than the reply", DRAWING) { isShown("mermaid-expand-fullscreen-pill") }
            composeRule.onNodeWithTag("mermaid-expand-fullscreen-pill").performClick()
            waitFor("The diagram is full screen with Share", DRAWING) { isShown("mermaid-fullscreen-share") }
            val drawn = drawnDiagram()

            instrumentation.addMonitor(watch)
            try {
                composeRule.onNodeWithTag("mermaid-fullscreen-share").performClick()
                waitFor("The diagram is handed over", DRAWING) { shared.get() != null }
                waitFor("The system's share sheet is on top") { isShareSheetOnTop() }
            } finally {
                instrumentation.removeMonitor(watch)
            }

            val picture = sharedPicture(shared.get())
            assertShowsAllOf(drawn, picture)

            phone.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            waitFor("Back closes the share sheet only") { resumed<MainActivity>() != null && !isShareSheetOnTop() }
            waitFor("The diagram is still there") { isShown("mermaid-fullscreen-dialog") }
            composeRule.onNodeWithTag("mermaid-fullscreen-share").assertIsDisplayed()
        }
    }

    /** The app that shows the share sheet: a part of the system since Android 14, the system itself before. */
    private fun isShareSheetOnTop(): Boolean {
        val shown = phone.rootInActiveWindow?.packageName?.toString().orEmpty()
        return shown == "android" || shown.endsWith(".intentresolver")
    }

    private fun sharedPicture(chooser: Intent): Bitmap {
        @Suppress("DEPRECATION")
        val send = checkNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)) { "Nothing in $chooser" }
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("image/png", send.type)
        assertNotEquals(
            "The app that takes it may read it",
            0,
            send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
        @Suppress("DEPRECATION")
        val uri = checkNotNull(send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)) { "No picture in $send" }
        assertEquals("content", uri.scheme)
        assertEquals("image/png", app.contentResolver.getType(uri))
        val bytes = checkNotNull(app.contentResolver.openInputStream(uri)) { "$uri can't be opened" }.use { it.readBytes() }
        return checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) { "$uri is no picture: ${bytes.size} bytes" }
    }

    /** The size of the diagram on its page, and where its first and its last box are. */
    private class DrawnDiagram(val width: Double, val height: Double, val boxes: List<List<Double>>)

    private fun drawnDiagram(): DrawnDiagram {
        val answer = AtomicReference<String>()
        waitFor("The page tells what it drew", DRAWING) {
            onMain { shownViews().filterIsInstance<WebView>().lastOrNull()?.evaluateJavascript(DRAWN_SCRIPT, answer::set) }
            SystemClock.sleep(200)
            answer.get().orEmpty().contains("boxes")
        }
        val page = JSONObject(answer.get())
        val boxes = page.getJSONArray("boxes")
        return DrawnDiagram(
            width = page.getDouble("width"),
            height = page.getDouble("height"),
            boxes = (0 until boxes.length()).map { index ->
                val box = boxes.getJSONArray(index)
                (0 until box.length()).map(box::getDouble)
            },
        )
    }

    /** All of it, far wider than the screen: 24 around it, up to three pixels to a point, and words in both ends. */
    private fun assertShowsAllOf(diagram: DrawnDiagram, picture: Bitmap) {
        val margin = 24.0
        val width = diagram.width + margin * 2
        val height = diagram.height + margin * 2
        val scale = min(3.0, min(4096 / max(width, height), sqrt(12_000_000 / (width * height))))
        val about = "picture ${picture.width}x${picture.height}, diagram ${diagram.width}x${diagram.height}, " +
            "boxes ${diagram.boxes}, screen ${app.resources.displayMetrics.widthPixels}"
        assertEquals("Its width: $about", width * scale, picture.width.toDouble(), 1.5)
        assertEquals("Its height: $about", height * scale, picture.height.toDouble(), 1.5)

        val ground = picture.getPixel(2, 2)
        assertEquals("No holes in the ground: $about", 255, Color.alpha(ground))
        fun inks(left: Double, top: Double, right: Double, bottom: Double): Set<Int> {
            val found = HashSet<Int>()
            for (x in (left * scale).toInt() until min((right * scale).toInt(), picture.width)) {
                for (y in (top * scale).toInt() until min((bottom * scale).toInt(), picture.height)) {
                    found += picture.getPixel(x, y)
                }
            }
            return found
        }
        assertEquals("Nothing is drawn into the margin: $about", setOf(ground), inks(0.0, 0.0, margin - 2, height))
        assertEquals("Nothing is cut off at the end: $about", setOf(ground), inks(width - margin + 2, 0.0, width, height))
        assertEquals("The first and the last box: $about", 2, diagram.boxes.size)
        diagram.boxes.forEach { (x, y, boxWidth, boxHeight) ->
            // Well inside the box's own line: its fill, and the words on it.
            val inside = inks(
                margin + x + boxWidth * 0.2,
                margin + y + boxHeight * 0.25,
                margin + x + boxWidth * 0.8,
                margin + y + boxHeight * 0.75,
            )
            val brightness = inside.map { (Color.red(it) + Color.green(it) + Color.blue(it)) / 3 }
            assertTrue(
                "The words of the box at $x are in the picture: brightness ${brightness.minOrNull()}..${brightness.maxOrNull()}, $about",
                brightness.max() - brightness.min() > 60,
            )
        }
    }

    // endregion

    // region A video

    @Test
    fun aVideoHasItsOwnHeightAndPlaysFullScreenOverAndOver() {
        inReply("emulator-loop", videoReply("walkthrough-loop.mp4")) {
            waitFor("The video is as tall as its proportions say") {
                val box = composeRule.onAllNodesWithTag("embed-video").fetchSemanticsNodes().firstOrNull()?.size
                box != null && box.width > 0 && abs(box.height - box.width * 9 / 16f) <= 2f
            }
            val video = composeRule.onNodeWithTag("embed-video").fetchSemanticsNode()
            assertEquals("Its length, read from the file", "0:06", video.config.getOrNull(SemanticsProperties.StateDescription))
            assertEquals("Nothing plays in the conversation", null, player())

            playFullScreen()
            waitForWholeVideo("upright")

            val positions = mutableListOf<Int>()
            val colors = mutableListOf<String>()
            var starts = 0
            val deadline = SystemClock.elapsedRealtime() + 45_000
            while (SystemClock.elapsedRealtime() < deadline && (starts < 2 || !colors.containsInOrder("red", "blue", "red"))) {
                val now = player() ?: throw AssertionError("The player went away")
                if (positions.isNotEmpty() && now.position < positions.last() - CLIP_MILLIS / 2) starts += 1
                positions += now.position
                colorOnScreen()?.let { if (colors.lastOrNull() != it) colors += it }
                SystemClock.sleep(100)
            }
            val seen = "positions $positions, on the screen $colors"
            assertTrue("It starts over at least twice: $seen", starts >= 2)
            assertTrue("The picture on the screen starts over as well: $seen", colors.containsInOrder("red", "blue", "red"))
            assertTrue("It goes on playing: $seen", player()?.isPlaying == true)
        }
    }

    @Test
    fun aVideoStopsWithTheAppAndGoesOnFromItsPlace() {
        inReply("emulator-background", videoReply("walkthrough-background.mp4")) {
            playFullScreen()
            waitFor("It has played for a while") { (player()?.position ?: 0) in 1_000..2_500 }

            var place = checkNotNull(player()).position
            phone.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            waitFor("It stops when the app goes to the background") {
                val now = player()
                if (now?.isPlaying == true) place = now.position
                now?.isPlaying == false
            }
            waitFor("The app is in the background") { resumed<MainActivity>() == null }
            repeat(10) {
                SystemClock.sleep(200)
                assertEquals("It stays silent in the background", false, player()?.isPlaying)
            }

            // What choosing the app in Recents does: no new link, no new activity.
            app.getSystemService(ActivityManager::class.java).appTasks.first().moveToFront()
            waitFor("The app is back") { resumed<MainActivity>() != null }
            waitFor("The video is still full screen, at its place") {
                isShown("dialog-remote-artifact-preview") && abs((player()?.position ?: 0) - place) <= 1_000
            }
            val back = player()
            SystemClock.sleep(1_500)
            assertEquals("It waits for Play (it stopped at $place, came back at ${back?.position})", false, player()?.isPlaying)

            // Android's player may show its controls by itself while it waits.
            if (onScreen(playButton()) == null) tap(checkNotNull(onScreen(video())))
            waitFor("The controls are there") { onScreen(playButton()) != null }
            tap(checkNotNull(onScreen(playButton())))
            waitFor("Play goes on from there: it stopped at $place") {
                player().let { it != null && it.isPlaying && it.position > place - 1_000 }
            }
        }
    }

    @Test
    fun aVideoStaysFullScreenWhenThePhoneIsTurned() {
        inReply("emulator-turn", videoReply("walkthrough-turn.mp4")) {
            playFullScreen()
            try {
                for ((turn, orientation) in listOf(
                    UiAutomation.ROTATION_FREEZE_90 to Configuration.ORIENTATION_LANDSCAPE,
                    UiAutomation.ROTATION_FREEZE_0 to Configuration.ORIENTATION_PORTRAIT,
                )) {
                    phone.setRotation(turn)
                    val side = if (orientation == Configuration.ORIENTATION_LANDSCAPE) "lying down" else "upright"
                    waitFor("The app is $side") { resumed<MainActivity>()?.resources?.configuration?.orientation == orientation }
                    waitFor("The video is still full screen, $side") { isShown("dialog-remote-artifact-preview") }
                    waitFor("It plays, $side") { player()?.isPlaying == true }
                    waitForWholeVideo(side)
                }
            } finally {
                phone.setRotation(UiAutomation.ROTATION_FREEZE_0)
                phone.setRotation(UiAutomation.ROTATION_UNFREEZE)
            }
        }
    }

    private fun videoReply(name: String): String {
        computer.files["/w/$name"] = clip
        return "Here is the recording.\n\n<agent-embed src=\"file:///w/$name\"></agent-embed>"
    }

    private fun playFullScreen() {
        waitFor("The reply shows the video") { isShown("embed-video") }
        composeRule.onNodeWithTag("embed-video").performClick()
        waitFor("The video is full screen") { isShown("dialog-remote-artifact-preview") }
        waitFor("It plays by itself", DRAWING) { player().let { it != null && it.isPlaying && it.position > 0 } }
        assertEquals("The whole clip", CLIP_MILLIS.toDouble(), checkNotNull(player()).length.toDouble(), 150.0)
    }

    /** As large as the window lets it be, in its own proportions, with nothing cut off. */
    private fun waitForWholeVideo(side: String) {
        var seen = ""
        try {
            waitFor("The whole video is on the screen, $side") {
                val view = video()
                val place = onScreen(view)
                val window = onMain { view?.rootView?.let { it.width to it.height } }
                seen = "$place of a video that is ${view?.width} by ${view?.height}, in a window of $window"
                view != null && place != null && window != null &&
                    place.width() == view.width && place.height() == view.height &&
                    abs(view.width * 9 - view.height * 16) <= 16 * 4 &&
                    (view.width == window.first || view.height >= window.second / 2)
            }
        } catch (failure: AssertionError) {
            throw AssertionError("It is $seen", failure)
        }
    }

    private class Player(val isPlaying: Boolean, val position: Int, val length: Int)

    private fun video(): VideoView? = onMain { shownViews().filterIsInstance<VideoView>().lastOrNull() }

    private fun player(): Player? = onMain {
        shownViews().filterIsInstance<VideoView>().lastOrNull()?.let { Player(it.isPlaying, it.currentPosition, it.duration) }
    }

    /** Play and Pause of Android's own controls. */
    private fun playButton(): View? = onMain {
        val id = Resources.getSystem().getIdentifier("pause", "id", "android")
        shownViews().lastOrNull { it.id == id && it.isShown }
    }

    /** "red" or "blue", the two halves of the clip, as they are on the screen: high in the video, above its controls. */
    private fun colorOnScreen(): String? {
        val place = onScreen(video()) ?: return null
        val screen = phone.takeScreenshot()?.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        val x = place.centerX()
        val y = place.top + place.height() / 4
        if (!Rect(0, 0, screen.width, screen.height).contains(x, y)) return null
        val pixel = screen.getPixel(x, y)
        return when {
            Color.red(pixel) > 120 && Color.blue(pixel) < 90 -> "red"
            Color.blue(pixel) > 120 && Color.red(pixel) < 90 -> "blue"
            else -> null
        }
    }

    private fun List<String>.containsInOrder(vararg wanted: String): Boolean {
        var next = 0
        forEach { if (next < wanted.size && it == wanted[next]) next += 1 }
        return next == wanted.size
    }

    // endregion

    // region A refused sign-in

    @Test
    fun filesTheComputerRefusesSaySoAndComeBackOnRetry() {
        val files = listOf("quota-a.go" to 401, "quota-b.go" to 403)
        fun answerEveryFileWith(status: (String) -> Int) = files.forEach { (name, _) -> computer.failures["/w/$name"] = status(name) }
        files.forEach { (name, _) -> computer.files["/w/$name"] = "package quota\n".toByteArray() }
        answerEveryFileWith { name -> files.toMap().getValue(name) }
        val reply = files.joinToString("\n\n", prefix = "These changed.\n\n") { (name, _) ->
            "<agent-embed src=\"file:///w/$name\"></agent-embed>"
        }
        inReply("emulator-refused", reply) {
            waitFor("401 and 403 are a refusal") { count("MacBook Pro refused access") == 2 }
            files.forEach { (name, status) ->
                composeRule.onNodeWithText(name).assertIsDisplayed()
                assertTrue("$status was the computer's answer", "ReadFile /w/$name -> $status" in computer.log)
            }

            answerEveryFileWith { 500 }
            retry(files.size)
            waitFor("500 is an ordinary failure, not a refusal") {
                count("Couldn’t load it from MacBook Pro") == 2 && count("MacBook Pro refused access") == 0
            }

            computer.failures.clear()
            retry(files.size)
            waitFor("The files are back") { count("Go · 1 line") == 2 && !isShown("reply-retry") }
        }
    }

    /** Taps every Retry on the screen. */
    private fun retry(count: Int) {
        composeRule.onAllNodesWithTag("reply-retry").assertCountEquals(count)
        // Tapped from the last one up: a row that loads has no Retry.
        for (index in count - 1 downTo 0) composeRule.onAllNodesWithTag("reply-retry")[index].performClick()
    }

    /**
     * The same through Google's relay. Its servers can't be reached from a test, so the requests that are meant for them go
     * to [LocalComputer] instead, which answers 401. What Google itself answers to an expired session is not tested here.
     */
    @Test
    fun aFileBehindTheRelaySaysThatTheGoogleSignInExpired() {
        val relayed = HttpClient().apply {
            plugin(HttpSend).intercept { request ->
                request.headers["X-Meant-For"] = request.url.host
                request.url.protocol = URLProtocol.HTTP
                request.url.host = "127.0.0.1"
                request.url.port = computer.port
                execute(request)
            }
        }
        val endpoint = "${SapisidHashGenerator.DEFAULT_ORIGIN}/r/$RELAY_COMPUTER"
        val coordinator = AntigravityCoreCoordinator(
            secretStore = InMemorySecretStore().also { store ->
                runBlocking {
                    store.saveCredentials(
                        SavedBackendCredentials(
                            endpointUrlString = endpoint,
                            channel = RemoteConnectionChannel.CLOUD_RELAY,
                            hostname = "MacBook Pro",
                            authUser = "0",
                            resolvedInstanceUuid = RELAY_COMPUTER,
                            relayApiKey = "AI" + "zaSyEMULATORTEST00000000000000000000",
                        ),
                    )
                }
            },
            preferencesStore = InMemoryPreferencesStore(),
            projectionStorage = InMemoryProjectionStorage(),
            liveCookieProvider = ExpiredCookies,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
            clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                AntigravityKmpRpcClient(
                    host = host,
                    csrfToken = csrf,
                    sessionCookie = cookie,
                    authUser = authUser,
                    resolvedInstanceUuid = resolvedUuid,
                    relayApiKey = relayApiKey,
                    tlsConfig = tlsConfig,
                    httpClientOverride = relayed,
                )
            },
        )
        try {
            runBlocking { runCatching { coordinator.restoreSavedSession(startSummaryStream = false) } }
            computer.isGoogleSignInExpired = true
            val resolver: suspend (String) -> ResolvedEmbedResource? = {
                coordinator.resolveEmbedResource(uri = it, cascadeId = "emulator-relay")
            }
            ActivityScenario.launch<ComponentActivity>(Intent(app, ComponentActivity::class.java)).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        AntigravityTheme(darkTheme = true) {
                            CompositionLocalProvider(
                                LocalAppLanguage provides AppLanguage.ENGLISH,
                                LocalEmbedHost provides EmbedHost(name = "MacBook Pro"),
                                LocalEmbedResourceResolver provides resolver,
                            ) {
                                Box(modifier = Modifier.statusBarsPadding().padding(16.dp)) {
                                    PocketIonMarkdownContentView(
                                        markdown = "<agent-embed src=\"file:///w/relay-notes.go\"></agent-embed>",
                                    )
                                }
                            }
                        }
                    }
                }
                reported {
                    waitFor("The file says that the sign-in expired", 40_000) { count("Your Google sign-in has expired. Sign in again, then retry.") == 1 }
                    assertTrue("A 401 to a request for Google said so", computer.log.any { "google" in it && it.endsWith("-> 401") })
                    val asked = computer.log.size
                    composeRule.onNodeWithTag("reply-retry").performClick()
                    waitFor("Retry asks again and says the same", 40_000) {
                        count("Your Google sign-in has expired. Sign in again, then retry.") == 1 && computer.log.size > asked
                    }
                }
            }
        } finally {
            runBlocking { coordinator.close() }
            relayed.close()
        }
    }

    private object ExpiredCookies : LiveCookieProvider {
        override suspend fun readCookieHeader(targetOrigin: String): String = "SAPISID=test; SID=test"
        override suspend fun applySetCookieHeaders(originUrl: String, setCookieHeaders: List<String>) = Unit
        override suspend fun renewSessionSilently(originUrl: String, reason: String): SilentCookieRenewalResult =
            SilentCookieRenewalResult(requiresInteractiveSignIn = true, failureReason = "expired")
        override suspend fun clearCookies() = Unit
    }

    // endregion

    // region The app and the screen

    /** [check] looks at the real app, connected to [computer], in a conversation whose last answer is [markdown]. */
    private fun inReply(conversation: String, markdown: String, check: () -> Unit) {
        computer.conversation = conversation
        computer.reply = markdown
        val coordinator = AppGraph.coordinator(app)
        runBlocking {
            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:${computer.port}",
                csrfToken = "emulator-test",
                hostName = "MacBook Pro",
            )
        }
        reported {
            waitFor("The app sees a network: without one it asks for nothing") {
                coordinator.connectionState.value.isDeviceNetworkReachable
            }
        }
        val link = Intent(Intent.ACTION_VIEW, Uri.parse("pocketion://cascade/$conversation"), app, MainActivity::class.java)
        ActivityScenario.launch<MainActivity>(link).use { reported(check) }
    }

    private fun isShown(tag: String): Boolean = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes(
        atLeastOneRootRequired = false,
    ).isNotEmpty()

    private fun count(text: String): Int = composeRule.onAllNodesWithText(text).fetchSemanticsNodes(
        atLeastOneRootRequired = false,
    ).size

    private fun waitFor(what: String, timeoutMillis: Long = 20_000, condition: () -> Boolean) {
        try {
            composeRule.waitUntil(timeoutMillis, condition)
        } catch (failure: ComposeTimeoutException) {
            throw AssertionError("Not so after $timeoutMillis ms: $what", failure)
        }
    }

    /** Whatever fails in [check] says in one line what it was, where, and how the phone and the computer stood then. */
    private fun reported(check: () -> Unit) {
        try {
            check()
        } catch (failure: Throwable) {
            val line = failure.stackTrace.firstOrNull { it.className.startsWith(javaClass.name) && it.methodName != "waitFor" }
            throw AssertionError("${failure.message ?: failure} (line ${line?.lineNumber}) || ${report()}".inOneLine(), failure)
        }
    }

    private fun report(): String = listOf(
        "on top: ${shell("dumpsys activity activities").lines().filter { "ResumedActivity" in it }}",
        "focus: ${shell("dumpsys window").lines().filter { "mCurrentFocus" in it }}",
        "active window: ${runCatching { phone.rootInActiveWindow?.packageName }.getOrNull()}",
        "player: ${runCatching { player() }.getOrNull()?.let { "playing ${it.isPlaying}, at ${it.position} of ${it.length}" }}",
        "asked of the computer: ${computer.log.takeLast(60)}",
        "the app shows: " + runCatching { composeRule.onAllNodes(isRoot()).printToString(maxDepth = Int.MAX_VALUE) }
            .getOrElse { "nothing, ${it.message}" }
            .lines()
            .map { it.trimStart(' ', '|', '-') }
            .filterNot { line -> UNTOLD.any(line::startsWith) }
            .joinToString(" "),
    ).joinToString(" || ")

    private fun String.inOneLine(): String = lines().joinToString(" ") { it.trim() }.take(24_000)

    private inline fun <reified T : Activity> resumed(): T? = onMain {
        ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).filterIsInstance<T>().firstOrNull()
    }

    private fun shownViews(): Sequence<View> {
        fun all(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(all(view.getChildAt(index)))
        }
        return WindowInspector.getGlobalWindowViews().asSequence().flatMap(::all)
    }

    private fun onScreen(view: View?): Rect? = onMain {
        val visible = Rect()
        if (view == null || !view.isShown || !view.getGlobalVisibleRect(visible) || visible.isEmpty) return@onMain null
        val origin = IntArray(2).also(view.rootView::getLocationOnScreen)
        visible.apply { offset(origin[0], origin[1]) }
    }

    private fun tap(place: Rect) {
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, place.exactCenterX(), place.exactCenterY(), 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            assertTrue("The tap arrives", phone.injectInputEvent(event, true))
            event.recycle()
        }
    }

    private fun <T> onMain(read: () -> T): T {
        val result = AtomicReference<Result<T>>()
        instrumentation.runOnMainSync { result.set(runCatching(read)) }
        return result.get().getOrThrow()
    }

    private fun shell(command: String): String = runCatching {
        ParcelFileDescriptor.AutoCloseInputStream(phone.executeShellCommand(command)).use { it.readBytes().decodeToString() }
    }.getOrElse { "$command: $it" }

    // endregion

    private companion object {
        /** Six seconds, 320 by 180: three seconds red, three seconds blue. Made with ffmpeg from two plain colors. */
        const val CLIP = "reply-clip.mp4"
        const val CLIP_MILLIS = 6_000

        /** The first WebView and the first video of a fresh emulator take their time. */
        const val DRAWING = 60_000L
        const val RELAY_COMPUTER = "inst-emulator-mac-1"

        /** What the tree of the screen says about every node, and nobody needs. */
        val UNTOLD = listOf("Actions = ", "Focused = ", "MergeDescendants = ", "IsContainer = ", "IsTraversalGroup = ", "Has ")

        val WIDE_DIAGRAM = "flowchart LR\n" + listOf(
            "Request received", "Check the token", "Look up the limit", "Count the calls",
            "Write the log", "Call the service", "Shape the answer", "Send it back",
        ).let { steps ->
            steps.indices.joinToString("\n") { "  S$it[${steps[it]}]" } + "\n  " + steps.indices.joinToString(" --> ") { "S$it" }
        }

        /** The page's own numbers: the diagram's size, and `[x, y, width, height]` of its first and last box. */
        const val DRAWN_SCRIPT = """
(function () {
  var svg = document.querySelector('#diagram svg');
  if (!svg) return null;
  var box = svg.viewBox.baseVal, shown = svg.getBoundingClientRect();
  if (!shown.width) return null;
  var points = box.width / shown.width;
  var nodes = Array.prototype.map.call(svg.querySelectorAll('.node'), function (node) {
    var at = node.getBoundingClientRect();
    return [(at.left - shown.left) * points, (at.top - shown.top) * points, at.width * points, at.height * points];
  }).sort(function (one, other) { return one[0] - other[0]; });
  if (nodes.length < 2) return null;
  return { width: box.width, height: box.height, boxes: [nodes[0], nodes[nodes.length - 1]] };
})()"""
    }
}

/** The computer of this test: a conversation with one answer, and files that can be refused. */
private class LocalComputer : AutoCloseable {
    private val server = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
    val port: Int = server.localPort

    /** Every request and its answer, in order. */
    val log = CopyOnWriteArrayList<String>()
    val files = ConcurrentHashMap<String, ByteArray>()

    /** The status a file is answered with instead of itself. */
    val failures = ConcurrentHashMap<String, Int>()

    @Volatile var conversation = ""

    @Volatile var reply = ""

    @Volatile var isGoogleSignInExpired = false

    private class Request(val method: String, val type: String, val meantFor: String?, val body: String)

    private class Answer(val status: Int, val body: String, val note: String = "")

    fun start() {
        thread(isDaemon = true, name = "local-computer") {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { socket.use(::serve) } }
            }
        }
    }

    override fun close() = server.close()

    private fun serve(socket: Socket) {
        val request = read(BufferedInputStream(socket.getInputStream())) ?: return
        val answer = answer(request)
        log += listOfNotNull(request.meantFor?.let { "[$it]" }, request.method, answer.note, "-> ${answer.status}")
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        val body = answer.body.toByteArray()
        socket.getOutputStream().apply {
            write(
                (
                    "HTTP/1.1 ${answer.status} Answer\r\nContent-Type: application/json\r\n" +
                        "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                    ).toByteArray(),
            )
            write(body)
            flush()
        }
    }

    private fun read(input: BufferedInputStream): Request? {
        val head = ByteArrayOutputStream()
        while (!head.toString(Charsets.ISO_8859_1.name()).endsWith("\r\n\r\n")) {
            val next = input.read()
            if (next < 0) return null
            head.write(next)
        }
        val lines = head.toString(Charsets.ISO_8859_1.name()).split("\r\n")
        fun header(name: String) = lines.firstOrNull { it.startsWith("$name:", ignoreCase = true) }?.substringAfter(":")?.trim()
        val body = ByteArray(header("Content-Length")?.toIntOrNull() ?: 0)
        var count = 0
        while (count < body.size) {
            val more = input.read(body, count, body.size - count)
            if (more < 0) break
            count += more
        }
        return Request(
            method = lines.first().split(" ").getOrElse(1) { "" }.substringBefore('?').substringAfterLast('/'),
            type = header("Content-Type").orEmpty(),
            meantFor = header("X-Meant-For"),
            body = body.decodeToString(),
        )
    }

    private fun answer(request: Request): Answer {
        if (request.meantFor != null) return answerForGoogle(request)
        // Every way to a file fails like the file itself. One of them names no file, only the conversation.
        val path = files.keys.firstOrNull { it in request.body.replace("\\/", "/") }
        val failure = if (request.method == "GetArtifactSnapshots") failures.values.firstOrNull() else path?.let(failures::get)
        if (failure != null) return Answer(failure, if (failure == 500) "host error" else "unauthorized", path.orEmpty())
        return when (request.method) {
            "ReadFile" -> when (val bytes = path?.let(files::get)) {
                null -> Answer(404, """{"code":"not_found","message":"file not found"}""", request.body)
                else -> Answer(
                    200,
                    JSONObject().put("content", Base64.getEncoder().encodeToString(bytes)).put("encoding", "base64").toString(),
                    path,
                )
            }
            "GetCascadeTrajectorySteps" -> when {
                "proto" in request.type -> Answer(415, """{"code":"unimplemented","message":"json only"}""")
                conversation in request.body -> Answer(200, steps(), conversation)
                else -> Answer(200, """{"steps":[]}""")
            }
            "GetAllCascadeTrajectories" -> Answer(
                200,
                JSONObject().put(
                    "trajectorySummaries",
                    JSONObject().put(
                        conversation,
                        JSONObject().put("summary", "Emulator check").put("stepCount", 2).put("status", "CASCADE_RUN_STATUS_IDLE"),
                    ),
                ).toString(),
            )
            "GetWorkspaceInfos" -> Answer(200, """{"workspaceInfos":[]}""")
            "GetUserStatus" -> Answer(200, """{"serverInfo":{"version":"v2.38.0"}}""")
            "ListProjects" -> Answer(200, """{"projects":[]}""")
            else -> Answer(200, "{}")
        }
    }

    private fun answerForGoogle(request: Request): Answer = when {
        isGoogleSignInExpired -> Answer(401, "unauthorized")
        request.method == "ListInstances" ->
            Answer(200, """[[["inst-emulator-mac-1",["MacBook Pro","2.38.0",true],1,[1740000000,0]]],5]""")
        else -> Answer(504, "gateway timeout")
    }

    private fun steps(): String {
        val done = "CORTEX_STEP_STATUS_DONE"
        return JSONObject().put(
            "steps",
            JSONArray()
                .put(
                    JSONObject().put("type", "CORTEX_STEP_TYPE_USER_INPUT").put("status", done)
                        .put("userInput", JSONObject().put("userResponse", "Show me")),
                )
                .put(
                    JSONObject().put("type", "CORTEX_STEP_TYPE_PLANNER_RESPONSE").put("status", done)
                        .put("plannerResponse", JSONObject().put("response", reply)),
                ),
        ).toString()
    }
}
