package dev.antigravity.android

import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import dev.antigravity.android.core.ui.haptics.LocalAntigravityHaptics
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.pairing.PairingScannerActions
import dev.antigravity.android.ui.pairing.PairingScannerPage
import dev.antigravity.android.ui.pairing.PairingScannerState
import dev.antigravity.android.ui.pairing.RemoteControlLinkDialog
import dev.antigravity.android.ui.pairing.RemoteControlQrScannerDialog
import dev.antigravity.android.ui.pairing.WelcomeAndPairingScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.PairingScan
import dev.antigravity.shared.model.PairingScan.Source.CAMERA
import dev.antigravity.shared.model.RemoteControlPairingGuide
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.platform.NetworkReachabilityMonitoring
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock

/** The scanner says where the code is on the computer, and every way it can go wrong ends in a sentence. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xhdpi")
class PairingScannerTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val submitted = mutableListOf<String>()
    private lateinit var pageView: View
    private var isNetworkReachable by mutableStateOf(true)
    private val haptics = HapticsSpy()

    private fun showPage(
        state: PairingScannerState,
        actions: PairingScannerActions = PairingScannerActions(),
        language: AppLanguage = AppLanguage.ENGLISH,
        textScale: Float = 1f,
        reducedMotion: Boolean = true,
    ) {
        composeRule.setContent {
            pageView = LocalView.current
            AntigravityTheme(language = language, reducedMotionOverride = reducedMotion) {
                CompositionLocalProvider(
                    LocalDensity provides Density(LocalDensity.current.density, textScale),
                ) {
                    PairingScannerPage(state = state, actions = actions)
                }
            }
        }
        composeRule.waitForIdle()
    }

    /** With the camera, the permission and the picker of the real one. There is no camera here. */
    private fun showScanner(link: String) {
        composeRule.setContent {
            AntigravityTheme(reducedMotionOverride = true) {
                CompositionLocalProvider(LocalAntigravityHaptics provides haptics) {
                    RemoteControlQrScannerDialog(
                        isNetworkReachable = isNetworkReachable,
                        initialValue = link,
                        onSubmitLink = { submitted += it },
                        onDismiss = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun bounds(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun assertDp(expected: Dp, actual: Dp, what: String) =
        assertEquals("$what should be $expected", expected.value, actual.value, 0.6f)

    private fun tapConnect() {
        composeRule.onNodeWithTag("btn-submit-remote-link").performScrollTo().performClick()
        composeRule.waitForIdle()
    }

    // region Texts

    @Test
    fun `three rows say where the code is`() {
        showPage(PairingScannerState())
        composeRule.onNodeWithText("On your computer, in Antigravity").assertIsDisplayed()
        composeRule.onNodeWithTag("qr-step-1").assertContentDescriptionEquals("1. Settings, Environments")
        composeRule.onNodeWithTag("qr-step-2").assertContentDescriptionEquals("2. Turn on Remote Control")
        composeRule.onNodeWithTag("qr-step-3").assertContentDescriptionEquals("3. Scan the code next to Device name")
        composeRule.onNodeWithText("From “copy link” next to the code", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Turn Remote Control off there to end the access.").assertExists()
    }

    @Test
    fun `in Chinese the names on the computer stay English`() {
        showPage(PairingScannerState(), language = AppLanguage.ZH_HANS)
        composeRule.onNodeWithText("在电脑上的 Antigravity 里").assertIsDisplayed()
        composeRule.onNodeWithTag("qr-step-1").assertContentDescriptionEquals("1. Settings, Environments")
        composeRule.onNodeWithTag("qr-step-2").assertContentDescriptionEquals("2. 打开 Remote Control")
        composeRule.onNodeWithTag("qr-step-3").assertContentDescriptionEquals("3. 扫描 Device name 旁边的二维码")
        composeRule.onNodeWithText("点二维码旁边的 copy link 复制", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("在电脑上关闭 Remote Control 即可停止访问。").assertExists()
    }

    @Test
    fun `welcome names the same place`() {
        composeRule.setContent {
            AntigravityTheme(reducedMotionOverride = true) { WelcomeAndPairingScreen() }
        }
        composeRule.onNodeWithTag("btn-welcome-get-started").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("On your computer: ${RemoteControlPairingGuide.FULL_PATH}. Scan the code there.")
            .assertIsDisplayed()
            .assertContentDescriptionEquals("On your computer: Antigravity, Settings, Environments. Scan the code there.")
    }

    @Test
    fun `the page for a link names the same place`() {
        composeRule.setContent {
            AntigravityTheme(language = AppLanguage.ZH_HANS, reducedMotionOverride = true) {
                RemoteControlLinkDialog(onSubmitLink = {}, onDismiss = {})
            }
        }
        composeRule.onNodeWithText("粘贴 ${RemoteControlPairingGuide.FULL_PATH} 里二维码旁边的链接。").assertIsDisplayed()
    }

    // endregion

    // region Sizes

    @Test
    fun `picture, rows and link stand where the standard says and the rows are above the fold`() {
        showPage(PairingScannerState())
        val picture = bounds("qr-camera-viewfinder")
        assertDp(16.dp, picture.left, "picture left")
        assertDp(390.dp - 16.dp, picture.right, "picture right")
        assertDp(300.dp, picture.bottom - picture.top, "picture height")

        val steps = (1..3).map { bounds("qr-step-$it") }
        steps.forEach { assertDp(48.dp, it.bottom - it.top, "row height") }
        assertTrue("three rows above the fold, they end at ${steps.last().bottom}", steps.last().bottom < 844.dp)

        val link = bounds("btn-qr-paste-link-toggle")
        assertDp(72.dp, link.bottom - link.top, "link row height")
        assertDp(20.dp, link.top - steps.last().bottom, "from the rows to the link")
        val close = bounds("btn-qr-close")
        assertTrue("Close is on the left", close.right < 64.dp)
        assertDp(UeSpec.Bar.UNDER.dp, picture.top - close.bottom, "from the bar's button to the picture")
    }

    @Test
    fun `large text takes its room from the picture and the rows wrap`() {
        showPage(PairingScannerState(), textScale = 2f)
        val picture = bounds("qr-camera-viewfinder")
        assertDp(200.dp, picture.bottom - picture.top, "picture height at 200 %")
        val last = bounds("qr-step-3")
        assertTrue("the third row has more than one line", last.bottom - last.top > 64.dp)
        composeRule.onNodeWithText("Turn Remote Control off there to end the access.").performScrollTo().assertIsDisplayed()
    }

    // endregion

    // region When it isn't the usual case

    @Test
    fun `a code of another app is said under the picture and the scanner goes on`() {
        showPage(PairingScannerState(scan = PairingScan().reading("https://example.com/menu", CAMERA, isNetworkReachable = true)))
        composeRule.onNodeWithTag("qr-notice").assertTextEquals("This isn’t an Antigravity code").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-qr-retry").assertDoesNotExist()
        assertTrue(bounds("qr-notice").top >= bounds("qr-camera-viewfinder").bottom)
        assertTrue(bounds("qr-notice").bottom <= bounds("qr-step-1").top)
    }

    @Test
    fun `a link of another app is not connected with`() {
        showScanner(link = "https://example.com/menu")
        tapConnect()
        composeRule.onNodeWithTag("qr-notice").performScrollTo().assertTextEquals("This isn’t an Antigravity code")
        assertEquals(emptyList<String>(), submitted)

        composeRule.onNodeWithTag("input-remote-control-link").performTextReplacement(LINK)
        assertEquals(listOf("failed"), haptics.felt)
        tapConnect()
        assertEquals(listOf(LINK), submitted)
        assertEquals("connecting has only begun", listOf("failed"), haptics.felt)
        composeRule.onNodeWithTag("qr-notice").assertDoesNotExist()
    }

    @Test
    fun `without a network the code is kept and Retry connects with it`() {
        isNetworkReachable = false
        showScanner(link = LINK)
        tapConnect()
        composeRule.onNodeWithTag("qr-notice").performScrollTo().assertTextEquals("No internet connection")
        assertEquals(emptyList<String>(), submitted)

        composeRule.onNodeWithTag("btn-qr-retry").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("qr-notice").assertExists()
        assertEquals("still no network", emptyList<String>(), submitted)
        assertEquals("it was no try", emptyList<String>(), haptics.felt)

        isNetworkReachable = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-qr-retry").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(LINK), submitted)
    }

    @Test
    fun `after signing out the scanner still knows that there is no network`() {
        val coordinator = AntigravityCoreCoordinator(networkMonitor = NoNetwork)
        composeRule.setContent { AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = null) }
        composeRule.waitForIdle()
        runBlocking { coordinator.disconnectAndClearCredentials() }
        composeRule.waitForIdle()
        assertTrue("nobody watches the network", coordinator.connectionState.value.isDeviceNetworkReachable)

        composeRule.onNodeWithTag("btn-welcome-get-started").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-welcome-scan-qr").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("input-remote-control-link").performTextReplacement(LINK)
        tapConnect()
        composeRule.onNodeWithTag("qr-notice").performScrollTo().assertTextEquals("No internet connection")
        composeRule.onNodeWithTag("btn-qr-retry").assertExists()
        runBlocking { coordinator.close() }
    }

    @Test
    fun `a notice stays in sight when the link field is folded in`() {
        isNetworkReachable = false
        showScanner(link = LINK)
        tapConnect()
        assertTrue("at the field", bounds("qr-notice").bottom <= bounds("btn-qr-pick-photo").top)

        composeRule.onNodeWithTag("btn-qr-paste-link-toggle").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("input-remote-control-link").assertDoesNotExist()
        composeRule.onNodeWithTag("qr-notice").performScrollTo().assertIsDisplayed()
        assertTrue("under the Photos row", bounds("qr-notice").top >= bounds("btn-qr-pick-photo").bottom)

        isNetworkReachable = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-qr-retry").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(LINK), submitted)
    }

    @Test
    fun `what is wrong with a picture is said without a camera and with the link folded in`() {
        val scan = PairingScan().reading(codes = null, isNetworkReachable = true)
        showPage(PairingScannerState(scan = scan, hasCamera = false))
        composeRule.onNodeWithTag("qr-notice").performScrollTo().assertIsDisplayed().assertTextEquals("Couldn’t read the picture")
        assertTrue(bounds("qr-notice").top >= bounds("btn-qr-pick-photo").bottom)
    }

    @Test
    fun `with a camera the notice about a link moves under the picture when the field is folded in`() {
        var retried = 0
        val scan = PairingScan().reading(LINK, PairingScan.Source.LINK, isNetworkReachable = false)
        showPage(PairingScannerState(scan = scan, link = LINK), PairingScannerActions(onRetry = { retried++ }))
        assertTrue(bounds("qr-notice").top >= bounds("qr-camera-viewfinder").bottom)
        assertTrue(bounds("qr-notice").bottom <= bounds("qr-step-1").top)
        composeRule.onNodeWithTag("btn-qr-retry").assertIsDisplayed().performClick()
        assertEquals(1, retried)
    }

    @Test
    fun `another text in the field takes away Retry for the old link`() {
        isNetworkReachable = false
        showScanner(link = LINK)
        tapConnect()
        composeRule.onNodeWithTag("btn-qr-retry").assertExists()

        composeRule.onNodeWithTag("input-remote-control-link").performTextReplacement(OTHER_LINK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-qr-retry").assertDoesNotExist()
        composeRule.onNodeWithTag("qr-notice").assertDoesNotExist()

        isNetworkReachable = true
        composeRule.waitForIdle()
        tapConnect()
        assertEquals(listOf(OTHER_LINK), submitted)
    }

    @Test
    fun `without a camera the rows come first, then the link, then the camera's permission`() {
        var openedSettings = 0
        showPage(
            PairingScannerState(hasCamera = false),
            PairingScannerActions(onOpenSettings = { openedSettings++ }),
        )
        composeRule.onNodeWithTag("qr-camera-viewfinder").assertDoesNotExist()
        composeRule.onNodeWithText("Allow the camera in Settings", useUnmergedTree = true).assertExists()
        val tops = listOf("qr-step-1", "qr-step-3", "btn-qr-paste-link-toggle", "btn-enable-qr-camera").map { bounds(it).top }
        assertEquals("from top to bottom", tops.sortedBy { it.value }, tops)

        composeRule.onNodeWithTag("btn-enable-qr-camera").performScrollTo().performClick()
        assertEquals(1, openedSettings)
    }

    @Test
    fun `a phone without a camera opens on the rows and the link field`() {
        showScanner(link = "")
        composeRule.onNodeWithTag("qr-camera-viewfinder").assertDoesNotExist()
        composeRule.onNodeWithTag("qr-step-1").assertIsDisplayed()
        composeRule.onNodeWithTag("input-remote-control-link").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-submit-remote-link").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("btn-enable-qr-camera").performScrollTo().assertHasClickAction()
    }

    // endregion

    // region What is felt when connecting with it ends

    /** Pastes a link to a computer in the same network. It answers with [answer] once the wait shows. */
    private fun connectDirectly(answer: HttpStatusCode) {
        val isLetThrough = CompletableDeferred<Unit>()
        val asked = AtomicInteger()
        val computer = MockEngine { request ->
            asked.incrementAndGet()
            isLetThrough.await()
            val body = if (request.url.encodedPath.endsWith("/GetWorkspaceInfos")) """{"workspaces":[]}""" else "{}"
            respond(body, answer, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
            clientFactory = { host, csrf, _, _, _, _, _ ->
                AntigravityKmpRpcClient(host = host, csrfToken = csrf, httpClientOverride = HttpClient(computer))
            },
        )
        try {
            composeRule.setContent {
                CompositionLocalProvider(LocalAntigravityHaptics provides haptics) {
                    AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = null)
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-welcome-get-started").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-welcome-scan-qr").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("input-remote-control-link").performTextReplacement(DIRECT_LINK)
            tapConnect()
            composeRule.waitUntil(WAIT_MS) { asked.get() > 0 }
            assertEquals("reading a code is not the end", emptyList<String>(), haptics.felt)

            ShadowSystemClock.advanceBy(Duration.ofMillis(UeSpec.Wait.SHOW))
            isLetThrough.complete(Unit)
            composeRule.waitUntil(WAIT_MS) { haptics.felt.isNotEmpty() }
            composeRule.waitForIdle()
        } finally {
            isLetThrough.complete(Unit)
            runBlocking { coordinator.close() }
        }
    }

    @Test
    fun `a connection that stands is felt once`() {
        connectDirectly(HttpStatusCode.OK)
        assertEquals(listOf("worked"), haptics.felt)
    }

    @Test
    fun `a connection that fails is felt once`() {
        connectDirectly(HttpStatusCode.InternalServerError)
        assertEquals(listOf("failed"), haptics.felt)
    }

    // endregion

    // region Motion

    /** Whether the page looks different half a second later. It has come in by then. */
    private fun somethingMoves(reducedMotion: Boolean, scan: PairingScan = PairingScan()): Boolean {
        // A clock that runs by itself skips every animation without an end.
        composeRule.mainClock.autoAdvance = false
        showPage(PairingScannerState(scan = scan), reducedMotion = reducedMotion)
        composeRule.mainClock.advanceTimeBy(2_000)
        val before = drawPage()
        composeRule.mainClock.advanceTimeBy(500)
        return !before.sameAs(drawPage())
    }

    private fun drawPage() = composeRule.runOnIdle {
        createBitmap(pageView.width, pageView.height).also { pageView.draw(Canvas(it)) }
    }

    @Test
    fun `the finder's line moves while the camera looks`() = assertTrue(somethingMoves(reducedMotion = false))

    @Test
    fun `the finder's line stands still with animations off`() = assertFalse(somethingMoves(reducedMotion = true))

    @Test
    fun `the finder's line stands still while a code is kept`() {
        val kept = PairingScan().reading(LINK, CAMERA, isNetworkReachable = false)
        assertFalse(somethingMoves(reducedMotion = false, scan = kept))
    }

    // endregion

    @Test
    fun `TalkBack hears what each control is and how it is set`() {
        showPage(PairingScannerState(hasTorch = true, isTorchOn = true))
        composeRule.onNodeWithContentDescription("Close").assertHasClickAction()
        composeRule.onNodeWithContentDescription("Flashlight").assert(hasStateDescription("On")).assertHasClickAction()
        composeRule.onNodeWithContentDescription("Choose from Photos").assertHasClickAction()
        composeRule.onNodeWithTag("btn-qr-paste-link-toggle").assert(hasStateDescription("Collapsed")).assertHasClickAction()
    }

    @Test
    fun `a relay link from the scanner opens Cloud Relay sign-in directly and cancels back to pairing`() {
        CookieManager.getInstance().removeAllCookies(null)
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
        )
        try {
            composeRule.setContent {
                pageView = LocalView.current
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = null,
                    darkThemeOverride = false,
                )
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-welcome-get-started").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-welcome-scan-qr").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("input-remote-control-link").performTextReplacement(LINK)
            tapConnect()

            composeRule.waitUntil(WAIT_MS) {
                composeRule.onAllNodesWithTag("cloud-relay-signin-screen").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("dialog-remote-control-link").assertDoesNotExist()
            composeRule.onNodeWithTag("cloud-relay-signin-screen").assertIsDisplayed()
            composeRule.runOnIdle {
                assertNotNull("Expected sign-in WebView attached in root view", findWebView(pageView.rootView))
            }

            composeRule.onNodeWithTag("btn-relay-signin-cancel").performClick()
            composeRule.waitUntil(WAIT_MS) {
                composeRule.onAllNodesWithTag("cloud-relay-signin-screen").fetchSemanticsNodes().isEmpty()
            }
            composeRule.onNodeWithTag("welcome-pairing-screen").assertIsDisplayed()
        } finally {
            runBlocking { coordinator.close() }
        }
    }

    private fun findWebView(view: View): WebView? = when (view) {
        is WebView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findWebView(view.getChildAt(it)) }
        else -> null
    }

    private companion object {
        /** Made up. */
        const val LINK = "https://antigravity.google.com/r/11111111-2222-3333-4444-555555555555"
        const val OTHER_LINK = "https://antigravity.google.com/r/66666666-7777-8888-9999-000000000000"
        const val DIRECT_LINK = "pocketion://pair?url=https://192.0.2.7:8443&csrf=made-up&name=Studio%20Mac"
        const val WAIT_MS = 20_000L

        val NoNetwork = object : NetworkReachabilityMonitoring {
            override fun start(onChange: (NetworkReachabilityStatus) -> Unit) = onChange(NetworkReachabilityStatus.Unsatisfied)
            override fun stop() = Unit
        }
    }
}
