package dev.antigravity.android.ui.pairing

import android.graphics.Color
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.MadeUpWebError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AppRoute
import dev.antigravity.android.ui.shouldAnimateAppRouteTransition
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowWebView

/** A web view whose loads are always whole when they end, as those of a page that has loaded are. */
@Implements(WebView::class)
class LoadedShadowWebView : ShadowWebView() {
    @Implementation
    fun getProgress(): Int = 100
}

/**
 * The real sign-in screen with its web view. Robolectric's web view loads nothing: it only notes what it was asked for,
 * and the test says what happened to it. The cookie is made up and never leaves the test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi", shadows = [LoadedShadowWebView::class])
class SignInPageE2eTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var cancelled = 0
    private val signedIn = mutableListOf<CloudRelayCapturedSession>()

    private fun find(view: View): WebView? = when (view) {
        is WebView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
        else -> null
    }

    private val web: WebView get() = checkNotNull(find(composeRule.activity.window.decorView)) { "no web view" }
    private val client: WebViewClient get() = shadowOf(web).webViewClient

    private fun open(darkTheme: Boolean = true) {
        composeRule.setContent {
            AntigravityTheme(darkTheme = darkTheme) {
                CloudRelaySignInScreen(
                    targetRelayUrl = RELAY_URL,
                    onAuthenticated = { signedIn += it },
                    onCancel = { cancelled += 1 },
                    hostName = "MacBook Pro",
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun starts(url: String) = composeRule.runOnIdle {
        shadowOf(web).pushEntryToHistory(url)
        client.onPageStarted(web, url, null)
    }

    private fun isSeen(url: String) = composeRule.runOnIdle { client.onPageCommitVisible(web, url) }

    private fun finishes(url: String) = composeRule.runOnIdle { client.onPageFinished(web, url) }

    private fun after(seconds: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))
        composeRule.mainClock.advanceTimeBy(seconds * 1_000)
        composeRule.waitForIdle()
    }

    private fun waitForText(text: String) = composeRule.waitUntil(WAIT_MS) {
        composeRule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitForTag(tag: String) = composeRule.waitUntil(WAIT_MS) {
        composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }

    private fun assertCovered(isCovered: Boolean) {
        composeRule.waitForIdle()
        if (isCovered) {
            composeRule.onNodeWithTag("signin-cover").assertIsDisplayed()
        } else {
            composeRule.onNodeWithTag("signin-cover").assertDoesNotExist()
        }
        val expected = if (isCovered) {
            View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        } else {
            View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        }
        composeRule.runOnIdle {
            assertEquals("what TalkBack reads of the page", expected, web.importantForAccessibility)
            assertEquals("the page stays under the cover", View.VISIBLE, web.visibility)
        }
    }

    private fun addCookie(url: String = RELAY_URL) =
        CookieManager.getInstance().setCookie(url, "SAPISID=made-up-for-this-test")

    private fun assertAddress(host: String) =
        composeRule.onNodeWithTag("signin-address").assertContentDescriptionEquals("Address $host")

    @Test
    fun theCoverFollowsWhatTheWebViewReports() {
        open()
        waitForText("Opening Google")
        assertCovered(true)
        after(5)
        waitForText("Still opening")

        starts(GOOGLE_URL)
        composeRule.onNodeWithTag("signin-address").assertContentDescriptionEquals("Address accounts.google.com")
        assertCovered(true)
        composeRule.runOnIdle { shadowOf(web).webChromeClient.onProgressChanged(web, 40) }
        composeRule.onNodeWithTag("signin-progress").assertExists()
        isSeen(GOOGLE_URL)
        assertCovered(false)
        finishes(GOOGLE_URL)
        composeRule.runOnIdle { shadowOf(web).webChromeClient.onProgressChanged(web, 100) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("signin-progress").assertDoesNotExist()

        // Google sends back to the relay.
        starts(RELAY_URL)
        waitForText("Connecting to MacBook Pro")
        assertCovered(true)
        // The page that is there is still Google's until the next one is.
        composeRule.onNodeWithTag("signin-address").assertContentDescriptionEquals("Address accounts.google.com")
        isSeen(RELAY_URL)
        composeRule.onNodeWithTag("signin-address").assertContentDescriptionEquals("Address antigravity.google.com")
        assertCovered(true)
        composeRule.runOnIdle { assertTrue(signedIn.isEmpty()) }
    }

    @Test
    fun theCookiesSaySignedInAndContinueWithoutThemShowsThePage() {
        open()
        addCookie()
        starts(RELAY_URL)
        isSeen(RELAY_URL)
        waitForText("Signed in")
        composeRule.onNodeWithTag("btn-relay-use-session").assertDoesNotExist()
        after(6)
        waitForTag("btn-relay-use-session")
        CookieManager.getInstance().removeAllCookies(null)
        composeRule.onNodeWithTag("btn-relay-use-session").performClick()
        composeRule.waitUntil(WAIT_MS) { composeRule.onAllNodesWithTag("signin-cover").fetchSemanticsNodes().isEmpty() }
        composeRule.runOnIdle { assertTrue("nothing was taken for a sign-in", signedIn.isEmpty()) }
    }

    @Test
    fun continueCapturesAsUseCurrentSessionDid() {
        open()
        addCookie()
        starts(RELAY_URL)
        isSeen(RELAY_URL)
        waitForText("Signed in")
        after(6)
        waitForTag("btn-relay-use-session")
        composeRule.onNodeWithTag("btn-relay-use-session").performClick()
        waitForTheCapture()
    }

    private fun waitForTheCapture() {
        composeRule.waitUntil(WAIT_MS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) // it asks the page first, for a moment
            signedIn.isNotEmpty()
        }
        assertEquals("SAPISID=made-up-for-this-test", signedIn.single().cookieHeader)
    }

    /** The relay has more than one host. */
    @Test
    fun anotherHostOfTheRelaySaysSignedInToo() {
        open()
        addCookie(OTHER_RELAY_URL)
        starts(OTHER_RELAY_URL)
        isSeen(OTHER_RELAY_URL)
        waitForText("Signed in")
        after(6)
        waitForTag("btn-relay-use-session")
        composeRule.onNodeWithTag("btn-relay-use-session").performClick()
        waitForTheCapture()
    }

    @Test
    fun cookiesThatComeAfterTheLoadSaySignedIn() {
        open()
        starts(RELAY_URL)
        isSeen(RELAY_URL)
        finishes(RELAY_URL)
        waitForText("Opening Google")
        addCookie()
        composeRule.waitUntil(WAIT_MS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            composeRule.onAllNodesWithText("Signed in", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        // Without them the relay's page would show 3 seconds after its load.
        after(3)
        assertCovered(true)
        waitForText("Signed in")
    }

    /** New web views report the start of a load only when its page comes, and until then Google's page is still there. */
    @Test
    fun theWayBackIsCoveredFromTheMomentThePageAsksForIt() {
        open()
        starts(GOOGLE_URL)
        isSeen(GOOGLE_URL)
        fun asksFor(url: String, isPage: Boolean) = composeRule.runOnIdle {
            assertFalse("the web view loads it itself", client.shouldOverrideUrlLoading(web, request(url, isPage)))
        }
        asksFor(RELAY_URL, isPage = false)
        assertCovered(false)
        asksFor("https://accounts.google.com/next", isPage = true)
        assertCovered(false)
        asksFor(RELAY_URL, isPage = true)
        waitForText("Connecting to MacBook Pro")
        assertCovered(true)
        assertAddress("accounts.google.com")
    }

    @Test
    fun theWayBackThroughAnAppLinkIsCoveredToo() {
        open()
        starts(GOOGLE_URL)
        isSeen(GOOGLE_URL)
        val link = "intent://antigravity.google.com/#Intent;scheme=https;S.browser_fallback_url=${Uri.encode(RELAY_URL)};end"
        composeRule.runOnIdle { assertTrue(client.shouldOverrideUrlLoading(web, request(link, isPage = true))) }
        waitForText("Connecting to MacBook Pro")
        assertCovered(true)
        composeRule.runOnIdle { assertTrue(shadowOf(web).lastLoadedUrl.startsWith(RELAY_URL)) }
    }

    @Test
    fun theAddressStaysThatOfThePageThatFailed() {
        open()
        starts(GOOGLE_URL)
        val error = MadeUpWebError(WebViewClient.ERROR_CONNECT, "net::ERR_CONNECTION_REFUSED")
        composeRule.runOnIdle { client.onReceivedError(web, request(GOOGLE_URL, isPage = true), error) }
        waitForText("Google can’t be reached")
        assertAddress("accounts.google.com")
        composeRule.onNodeWithTag("btn-relay-signin-retry").performClick()
        waitForText("Opening Google")
        assertAddress("accounts.google.com")
        composeRule.runOnIdle { assertEquals(GOOGLE_URL, shadowOf(web).lastLoadedUrl) }
    }

    /** White would flash in the dark, but a page without a background of its own counts on it. */
    @Test
    fun theWebViewIsWhiteOnlyFromTheFirstPageOn() {
        open()
        val canvas = AntigravityDesignTokens.extendedColors(darkTheme = true).canvasObsidian.toArgb()
        fun assertBehindThePage(color: Int) = composeRule.runOnIdle { assertEquals(color, shadowOf(web).backgroundColor) }
        assertBehindThePage(canvas)
        starts(GOOGLE_URL)
        isSeen("about:blank")
        assertBehindThePage(canvas)
        isSeen(GOOGLE_URL)
        assertBehindThePage(Color.WHITE)
    }

    @Test
    fun onPageFinishedTurnsBackgroundWhiteEvenIfCommitVisibleWasSkipped() {
        open(darkTheme = true)
        val canvas = AntigravityDesignTokens.extendedColors(darkTheme = true).canvasObsidian.toArgb()
        composeRule.runOnIdle { assertEquals(canvas, shadowOf(web).backgroundColor) }
        starts(GOOGLE_URL)
        finishes("about:blank")
        composeRule.runOnIdle { assertEquals(canvas, shadowOf(web).backgroundColor) }
        finishes(GOOGLE_URL)
        composeRule.runOnIdle { assertEquals(Color.WHITE, shadowOf(web).backgroundColor) }
    }

    @Test
    fun webViewUsesMatchParentViewportAndLightThemeInLightMode() {
        open(darkTheme = false)
        val lightCanvas = AntigravityDesignTokens.extendedColors(darkTheme = false).canvasObsidian.toArgb()
        composeRule.runOnIdle {
            assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, web.layoutParams?.width)
            assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, web.layoutParams?.height)
            assertTrue("useWideViewPort enabled for responsive sign-in pages", web.settings.useWideViewPort)
            assertTrue("loadWithOverviewMode enabled for responsive sign-in pages", web.settings.loadWithOverviewMode)
            assertEquals(lightCanvas, shadowOf(web).backgroundColor)
            val attrs = web.context.theme.obtainStyledAttributes(intArrayOf(android.R.attr.isLightTheme))
            try {
                assertTrue("WebView context reports light theme in light mode", attrs.getBoolean(0, false))
            } finally {
                attrs.recycle()
            }
        }
        assertEquals(android.R.style.Theme_Material_Light_NoActionBar, signInWebViewThemeRes(isDarkTheme = false))
        assertEquals(android.R.style.Theme_Material_NoActionBar, signInWebViewThemeRes(isDarkTheme = true))
    }

    @Test
    fun routeTransitionDisablesOffscreenAnimationLayerForCloudRelaySignIn() {
        val signIn = AppRoute.CloudRelaySignIn(RELAY_URL)
        assertFalse(shouldAnimateAppRouteTransition(AppRoute.Pairing, signIn, isLaunchCovering = false))
        assertFalse(shouldAnimateAppRouteTransition(signIn, AppRoute.NewConversationHome, isLaunchCovering = false))
        assertFalse(shouldAnimateAppRouteTransition(AppRoute.Pairing, AppRoute.NewConversationHome, isLaunchCovering = true))
        assertTrue(shouldAnimateAppRouteTransition(AppRoute.Pairing, AppRoute.NewConversationHome, isLaunchCovering = false))
        assertTrue(shouldAnimateAppRouteTransition(AppRoute.NewConversationHome, AppRoute.Settings, isLaunchCovering = false))
    }

    @Test
    fun aLoadThatHangsFailsAfter15SecondsAndRetryLoadsAgain() {
        open()
        after(15)
        waitForText("Google can’t be reached")
        composeRule.onNodeWithTag("signin-error-code").assertTextEquals("Code ${WebViewClient.ERROR_TIMEOUT}")
        composeRule.onNodeWithTag("btn-relay-signin-retry").performClick()
        waitForText("Opening Google")
        composeRule.runOnIdle { assertTrue(shadowOf(web).lastLoadedUrl.startsWith(RELAY_URL)) }
    }

    @Test
    fun anErrorOfThePageCoversItAndOneOfAPartDoesNot() {
        open()
        starts(GOOGLE_URL)
        isSeen(GOOGLE_URL)
        val error = MadeUpWebError(WebViewClient.ERROR_HOST_LOOKUP, "net::ERR_NAME_NOT_RESOLVED")
        composeRule.runOnIdle { client.onReceivedError(web, request(GOOGLE_URL, isPage = false), error) }
        assertCovered(false)
        composeRule.runOnIdle { client.onReceivedError(web, request(GOOGLE_URL, isPage = true), error) }
        waitForText("Google can’t be reached")
        composeRule.onNodeWithTag("signin-error-code").assertTextEquals("Code -2")
        // The web view goes on to its own page for the error. The cover stays.
        isSeen(GOOGLE_URL)
        finishes(GOOGLE_URL)
        assertCovered(true)
        waitForText("Google can’t be reached")
    }

    @Test
    fun anotherAccountStartsFromTheBeginning() {
        open()
        addCookie()
        starts(GOOGLE_URL)
        isSeen(GOOGLE_URL)
        assertCovered(false)
        composeRule.onNodeWithTag("btn-relay-signin-menu").performClick()
        composeRule.onNodeWithTag("btn-relay-signin-clear-cookies").performClick()
        waitForText("Opening Google")
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertTrue(shadowOf(web).lastLoadedUrl.startsWith(RELAY_URL))
            assertTrue(CookieManager.getInstance().getCookie(RELAY_URL).isNullOrEmpty())
        }
    }

    @Test
    fun backClosesThePageOnce() {
        open()
        repeat(2) {
            composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
            composeRule.waitForIdle()
        }
        assertEquals(1, cancelled)
    }

    @Test
    fun aSwipeDoesNotCloseIt() {
        open()
        composeRule.onNodeWithText("Sign in with Google")
            .performTouchInput { swipe(center, center + Offset(0f, 700.dp.toPx()), durationMillis = 200) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cloud-relay-signin-screen").assertIsDisplayed()
        assertEquals(0, cancelled)
    }

    private fun request(url: String, isPage: Boolean) = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(url)
        override fun isForMainFrame(): Boolean = isPage
        override fun isRedirect(): Boolean = false
        override fun hasGesture(): Boolean = false
        override fun getMethod(): String = "GET"
        override fun getRequestHeaders(): Map<String, String> = emptyMap()
    }

    private companion object {
        const val RELAY_URL = "https://antigravity.google.com"
        const val OTHER_RELAY_URL = "https://antigravity.dev/r/made-up"
        const val GOOGLE_URL = "https://accounts.google.com/signin"
        const val WAIT_MS = 10_000L
    }
}
