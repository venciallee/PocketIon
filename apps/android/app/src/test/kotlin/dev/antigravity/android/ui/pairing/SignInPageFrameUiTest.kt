package dev.antigravity.android.ui.pairing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import dev.antigravity.android.core.ui.components.PAGE_BAR_TITLE_TAG
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CloudRelaySignInPage
import dev.antigravity.shared.model.CloudRelaySignInPage.Event
import dev.antigravity.shared.model.CloudRelaySignInPage.Stage
import dev.antigravity.shared.model.UeSpec
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The sign-in page without a web view: what stands for Google's page is drawn, what happens to it comes as events, and
 * the clock is moved by hand. Nothing is loaded and nobody signs in. One dp is one pixel here.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-mdpi")
class SignInPageFrameUiTest {

    /** What the system's animator scale is, 0 with animations off. */
    private object AnimatorScale : MotionDurationScale {
        override var scaleFactor: Float = 1f
    }

    @get:Rule
    val composeRule = createComposeRule(effectContext = AnimatorScale)

    private lateinit var view: View
    private var stage by mutableStateOf(Stage.OPENING)
    private var language by mutableStateOf(AppLanguage.ENGLISH)
    private var address by mutableStateOf(RELAY)
    private var computer by mutableStateOf<String?>("MacBook Pro")
    private var failureCode by mutableStateOf<String?>(null)
    private var progress by mutableFloatStateOf(0.35f)
    private var isLoading by mutableStateOf(true)
    private val done = mutableListOf<String>()
    /** A field that isn't Compose's, as on a web page. */
    private var field: EditText? = null

    private val actions = SignInPageActions(
        close = { done += "close" },
        reload = { done += "reload" },
        useAnotherAccount = { done += "another account" },
        goOn = { done += "continue" },
        retry = { done += "retry" },
    )

    private fun show(
        fontScale: Float = 1f,
        reducedMotion: Boolean = false,
        darkTheme: Boolean = true,
        page: (() -> CloudRelaySignInPage)? = null,
        clock: () -> Long = { 0L },
        insets: WindowInsetsCompat? = null,
        withField: Boolean = false,
    ) {
        AnimatorScale.scaleFactor = if (reducedMotion) 0f else 1f
        composeRule.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AntigravityTheme(darkTheme = darkTheme, language = language, reducedMotionOverride = reducedMotion) {
                    val frame = @androidx.compose.runtime.Composable {
                        val now = page?.invoke()
                        SignInPageFrame(
                            stage = now?.let { rememberSignInStage(it, clock) } ?: stage,
                            address = now?.address ?: address,
                            progress = progress,
                            isLoading = isLoading,
                            computer = computer,
                            failureCode = if (now != null) now.failure?.code else failureCode,
                            actions = actions,
                        ) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .background(Color.White)
                                    .testTag("page")
                                    .clickable { done += "page" },
                            ) {
                                Text(GOOGLES_PAGE)
                                if (withField) AndroidView(factory = { EditText(it).also { made -> field = made } })
                            }
                        }
                    }
                    if (insets == null) {
                        frame()
                    } else {
                        DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(insets)) { frame() }
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun turnTo(next: Stage) {
        composeRule.runOnIdle {
            stage = next
            failureCode = if (next == Stage.UNREACHABLE) "-2" else null
        }
        composeRule.waitForIdle()
    }

    private fun picture(): Bitmap = composeRule.runOnIdle {
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    }

    private fun bounds(tag: String): DpRect = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun assertDp(what: String, expected: Dp, actual: Dp, tolerance: Float = 1f) =
        assertEquals(what, expected.value, actual.value, tolerance)

    /** The words of the cover are one thing for TalkBack, one line after the other, and the button that came with them. */
    private fun assertWords(headline: String?, line: String, button: String? = null) {
        val said = listOfNotNull(headline, line, button).joinToString("\n")
        composeRule.onNodeWithText(said).assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    private fun assertGone(vararg tags: String) =
        tags.forEach { composeRule.onNodeWithTag(it, useUnmergedTree = true).assertDoesNotExist() }

    /** Everything that can be read or heard. */
    private fun everythingSaid(): String {
        fun of(node: SemanticsNode): List<String> =
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        return composeRule.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true)
            .fetchSemanticsNodes().flatMap(::of).joinToString("\n")
    }

    // What each stage shows

    @Test
    fun openingSaysSoAndWhatBecomesOfThePassword() {
        show()
        composeRule.onNodeWithText("Sign in with Google").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        assertWords("Opening Google", "This can take a few seconds.")
        composeRule.onNodeWithText(NOTE).assertIsDisplayed()
        turnTo(Stage.STILL_OPENING)
        assertWords("Still opening", "Check your network or your VPN.")
        composeRule.onNodeWithText(NOTE).assertIsDisplayed()
        assertGone("btn-relay-use-session", "btn-relay-signin-retry", "signin-error-code")
    }

    @Test
    fun theOtherStagesInEnglish() {
        show()
        turnTo(Stage.RETURNING)
        assertWords(null, "Connecting to MacBook Pro")
        assertGone("btn-relay-use-session", "btn-relay-signin-retry", "signin-error-code")
        composeRule.onNodeWithText(NOTE).assertDoesNotExist()

        turnTo(Stage.SIGNED_IN)
        assertWords("Signed in", "Connecting to MacBook Pro")
        assertGone("btn-relay-use-session", "btn-relay-signin-retry", "signin-error-code")

        turnTo(Stage.SIGNED_IN_CONTINUE)
        assertWords("Signed in", "Connecting to MacBook Pro", "Continue")
        composeRule.onNodeWithTag("btn-relay-use-session").assertIsDisplayed().assert(hasTextExactly("Continue"))
        assertGone("btn-relay-signin-retry", "signin-error-code")

        turnTo(Stage.UNREACHABLE)
        assertWords("Google can’t be reached", "Check your network or your VPN. It tries again by itself when the network is back.", "Retry")
        composeRule.onNodeWithTag("btn-relay-signin-retry").assertIsDisplayed().assert(hasTextExactly("Retry"))
        composeRule.onNodeWithTag("signin-error-code").assertTextEquals("Code -2")
        assertGone("btn-relay-use-session")
        composeRule.onNodeWithText(NOTE).assertDoesNotExist()

        turnTo(Stage.PAGE)
        assertGone("signin-cover", "btn-relay-use-session", "btn-relay-signin-retry", "signin-error-code")
        composeRule.onNodeWithText(GOOGLES_PAGE).assertIsDisplayed()
    }

    @Test
    fun allOfItInChinese() {
        language = AppLanguage.ZH_HANS
        show()
        composeRule.onNodeWithText("使用 Google 登录").assertIsDisplayed()
        composeRule.onNodeWithTag("signin-address").assertContentDescriptionEquals("地址 $RELAY")
        composeRule.onNodeWithTag("btn-relay-signin-cancel").assertContentDescriptionEquals("关闭")
        assertWords("正在打开 Google", "可能需要几秒")
        composeRule.onNodeWithText("密码在 Google 的页面上输入，PocketIon 只在本机保存 Google 返回的登录状态。").assertIsDisplayed()
        turnTo(Stage.STILL_OPENING)
        assertWords("还在打开", "请检查网络或 VPN")
        turnTo(Stage.RETURNING)
        assertWords(null, "正在连接 MacBook Pro")
        turnTo(Stage.SIGNED_IN_CONTINUE)
        assertWords("已登录", "正在连接 MacBook Pro", "继续")
        composeRule.onNodeWithTag("btn-relay-use-session").assert(hasTextExactly("继续"))
        turnTo(Stage.UNREACHABLE)
        assertWords("无法打开 Google", "请检查网络或 VPN，网络恢复后会自动重试", "重试")
        composeRule.onNodeWithTag("btn-relay-signin-retry").assert(hasTextExactly("重试"))
        composeRule.onNodeWithTag("signin-error-code").assertTextEquals("错误码 -2")
    }

    /** TalkBack reads the words again when they change where they are. Of a button that comes it says nothing. */
    @Test
    fun continueIsReadOutWhenItComes() {
        show()
        fun words() = composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)).fetchSemanticsNode()
        fun SemanticsNode.said() = config[SemanticsProperties.Text].single().text
        turnTo(Stage.SIGNED_IN)
        val before = words()
        assertEquals("Signed in\nConnecting to MacBook Pro", before.said())
        turnTo(Stage.SIGNED_IN_CONTINUE)
        assertEquals("Signed in\nConnecting to MacBook Pro\nContinue", words().said())
        assertEquals("the same thing", before.id, words().id)
    }

    @Test
    fun withoutACodeThereIsNone() {
        show()
        turnTo(Stage.UNREACHABLE)
        composeRule.runOnIdle { failureCode = null }
        composeRule.waitForIdle()
        assertGone("signin-error-code")
        // A code from before doesn't stay when it tries again.
        composeRule.runOnIdle {
            stage = Stage.OPENING
            failureCode = "-2"
        }
        composeRule.waitForIdle()
        assertGone("signin-error-code")
    }

    @Test
    fun aComputerWithoutANameIsYours() {
        computer = "0f0f0f0f-1a1a-2b2b-3c3c-4d4d4d4d4d4d"
        show()
        turnTo(Stage.SIGNED_IN)
        assertWords("Signed in", "Connecting to your computer")
    }

    @Test
    fun noWordsFromTheInside() {
        computer = "Antigravity Desktop"
        show()
        for (lang in listOf(AppLanguage.ENGLISH, AppLanguage.ZH_HANS)) {
            composeRule.runOnIdle { language = lang }
            Stage.entries.forEach { next ->
                turnTo(next)
                val said = everythingSaid().lowercase()
                listOf("step 1", "of 3", "api key", "session", "cookie", "redirect", "desktop", "第 1", "会话", "密钥")
                    .forEach { assertFalse("$lang, $next says “$it”: $said", it in said) }
            }
        }
    }

    // The bar

    @Test
    fun theAddressIsTheOneItIsGiven() {
        show()
        composeRule.onNodeWithTag("signin-address").assertContentDescriptionEquals("Address $RELAY")
        composeRule.runOnIdle { address = GOOGLE }
        composeRule.onNodeWithTag("signin-address").assertContentDescriptionEquals("Address $GOOGLE")
    }

    @Test
    fun aLongAddressStaysOnOneLineBesideTheMenu() {
        address = "a-very-long-name-of-a-department.sign-in.of-a-company-with-a-long-name.example.com"
        show()
        val line = bounds("signin-address")
        assertTrue("one line: ${line.bottom - line.top}", line.bottom - line.top <= 21.dp)
        assertTrue(line.right <= bounds("btn-relay-signin-menu").left)
    }

    /** Anybody can put a known name in front of their own host. Whose page it is stands at the end. */
    @Test
    fun aLongAddressKeepsItsEnd() {
        show()
        fun drawn(host: String): List<Int> {
            composeRule.runOnIdle { address = host }
            composeRule.waitForIdle()
            return picture().lineAt(bounds("signin-address"))
        }
        val middle = ".sign-in.of-a-company-with-a-very-long-name.and-many-departments"
        val one = drawn("first$middle.example.com")
        assertTrue("only what is cut off differs", one == drawn("another$middle.example.com"))
        assertFalse("the end can be read", one == drawn("first$middle.example.net"))
    }

    @Test
    fun theMenuHasTwoEntries() {
        show()
        fun open() = composeRule.onNodeWithTag("btn-relay-signin-menu").assertContentDescriptionEquals("More options").performClick()
        open()
        composeRule.onAllNodes(hasClickAction() and hasAnyAncestor(isPopup())).assertCountEquals(2)
        composeRule.onNodeWithText("Reload").assertIsDisplayed()
        composeRule.onNodeWithText("Use another account").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-relay-signin-reload").performClick()
        composeRule.waitForIdle()
        assertGone("btn-relay-signin-reload")
        open()
        composeRule.onNodeWithTag("btn-relay-signin-clear-cookies").performClick()
        composeRule.onNodeWithTag("btn-relay-signin-cancel").assertContentDescriptionEquals("Close").performClick()
        composeRule.runOnIdle { assertEquals(listOf("reload", "another account", "close"), done) }
    }

    @Test
    fun theLineIsAsWideAsTheShareThatHasLoaded() {
        show()
        fun width() = bounds("signin-progress").let { it.right - it.left }
        assertDp("35 %", 412.dp * 0.35f, width())
        composeRule.runOnIdle { progress = 0.7f }
        assertDp("70 %", 412.dp * 0.7f, width())
        val line = bounds("signin-progress")
        assertDp("from the left", 0.dp, line.left)
        assertDp("how high", UeSpec.SignIn.LINE.dp, line.bottom - line.top, 0.1f)
        assertDp("at the lower edge of the bar", bounds("page").top, line.bottom, 0.1f)

        Stage.entries.filter { it != Stage.UNREACHABLE }.forEach {
            turnTo(it)
            composeRule.onNodeWithTag("signin-progress").assertExists("$it")
        }
        turnTo(Stage.UNREACHABLE)
        assertGone("signin-progress")
        turnTo(Stage.PAGE)
        composeRule.runOnIdle { isLoading = false }
        composeRule.waitForIdle()
        assertGone("signin-progress")
    }

    @Test
    fun everythingToTapIsLargeEnough() {
        show()
        fun assertTarget(tag: String) {
            val target = composeRule.onNodeWithTag(tag).assertHasClickAction().fetchSemanticsNode().touchBoundsInRoot
            assertTrue("$tag: $target", target.width >= 48f && target.height >= 48f)
        }
        assertTarget("btn-relay-signin-cancel")
        assertTarget("btn-relay-signin-menu")
        turnTo(Stage.SIGNED_IN_CONTINUE)
        assertTarget("btn-relay-use-session")
        turnTo(Stage.UNREACHABLE)
        assertTarget("btn-relay-signin-retry")
        composeRule.onNodeWithTag("btn-relay-signin-menu").performClick()
        assertTarget("btn-relay-signin-reload")
        assertTarget("btn-relay-signin-clear-cookies")
    }

    // The page and the cover

    @Test
    fun thePageFillsAllUnderTheBarAlsoWhenItIsCovered() {
        show()
        Stage.entries.forEach {
            turnTo(it)
            val page = bounds("page")
            assertDp("$it, left", 0.dp, page.left, 0.1f)
            assertDp("$it, right", 412.dp, page.right, 0.1f)
            assertDp("$it, bottom", 915.dp, page.bottom, 0.1f)
        }
    }

    @Test
    fun theCoverTakesTheTouchesAndThePageGetsThemWithoutIt() {
        show()
        fun touch() {
            // Beside the words, on them, and near the bottom.
            listOf(Offset(20f, 200f), Offset(206f, 420f), Offset(206f, 880f)).forEach { at ->
                composeRule.onRoot().performTouchInput { click(at) }
            }
            composeRule.waitForIdle()
        }
        Stage.entries.filter { it.hasCover }.forEach {
            turnTo(it)
            done.clear()
            touch()
            assertFalse("$it lets touches through", "page" in done)
        }
        turnTo(Stage.PAGE)
        done.clear()
        touch()
        assertEquals(List(3) { "page" }, done)
    }

    @Test
    fun underTheCoverThePageIsSilent() {
        show()
        composeRule.onNodeWithText(GOOGLES_PAGE).assertDoesNotExist()
        turnTo(Stage.PAGE)
        composeRule.onNodeWithText(GOOGLES_PAGE).assertIsDisplayed()
        turnTo(Stage.SIGNED_IN)
        composeRule.onNodeWithText(GOOGLES_PAGE).assertDoesNotExist()
    }

    @Test
    fun theCoverPutsTheKeyboardAway() {
        stage = Stage.PAGE
        show(withField = true)
        val keyboard = view.context.getSystemService(InputMethodManager::class.java)
        composeRule.runOnIdle {
            assertTrue(field!!.requestFocus())
            keyboard.showSoftInput(field, 0)
        }
        composeRule.runOnIdle { assertTrue("open on the page", shadowOf(keyboard).isSoftInputVisible) }
        turnTo(Stage.RETURNING)
        composeRule.runOnIdle { assertFalse("away under the cover", shadowOf(keyboard).isSoftInputVisible) }
    }

    /** A real finger moves a little between down and up. */
    @Test
    fun theButtonsOfTheCoverDoWhatTheySay() {
        show()
        fun tap(tag: String) = composeRule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(1f, 1f))
            up()
        }
        turnTo(Stage.SIGNED_IN_CONTINUE)
        tap("btn-relay-use-session")
        turnTo(Stage.UNREACHABLE)
        tap("btn-relay-signin-retry")
        composeRule.runOnIdle { assertEquals(listOf("continue", "retry"), done) }
    }

    /** The ring of the mark, found by its colour: everything above the words that isn't the cover. */
    private fun ring(words: DpRect): Rect {
        val picture = picture()
        val cover = AntigravityDesignTokens.extendedColors(darkTheme = true).canvasObsidian.toArgb()
        val found = Rect(Int.MAX_VALUE, Int.MAX_VALUE, 0, 0)
        for (y in bounds("signin-cover").top.value.toInt() + 2 until words.top.value.toInt()) {
            for (x in 0 until picture.width) {
                if (listOf(16, 8, 0).any { abs((picture.getPixel(x, y) shr it and 0xFF) - (cover shr it and 0xFF)) > 24 }) {
                    found.set(minOf(found.left, x), minOf(found.top, y), maxOf(found.right, x + 1), maxOf(found.bottom, y + 1))
                }
            }
        }
        return found
    }

    private fun words(said: String): DpRect = composeRule.onNodeWithText(said).getUnclippedBoundsInRoot()

    @Test
    fun theMarkAndTheWordsStandWhereTheStandardSays() {
        show()
        val cover = bounds("signin-cover")
        val middle = (cover.top + cover.bottom) / 2 - UeSpec.SignIn.HIGHER.dp
        val words = words("Opening Google\nThis can take a few seconds.")
        val ring = ring(words)
        assertEquals("across", UeSpec.SignIn.MARK.toFloat(), ring.width().toFloat(), 1.5f)
        assertEquals("in the middle", 206f, ring.exactCenterX(), 1f)
        assertDp("under the ring", UeSpec.SignIn.UNDER_MARK.dp, words.top - ring.bottom.dp, 1.5f)
        assertDp("its middle", middle, (ring.top.dp + words.bottom) / 2, 1.5f)
        assertDp("two lines and 4 between", (24 + 4 + 20).dp, words.bottom - words.top)
        val note = words(NOTE)
        assertDp("the note", cover.bottom - UeSpec.SignIn.BOTTOM.dp, note.bottom)
        assertTrue(note.left >= UeSpec.SignIn.SIDES.dp && note.right <= 412.dp - UeSpec.SignIn.SIDES.dp)

        turnTo(Stage.RETURNING)
        assertDp("the room of the first line stays", words.top, words("Connecting to MacBook Pro").top, 0.1f)
    }

    @Test
    fun theButtonStandsUnderTheWords() {
        show()
        turnTo(Stage.SIGNED_IN_CONTINUE)
        val button = bounds("btn-relay-use-session")
        val label = composeRule.onNodeWithText("Continue", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertDp("high", 56.dp, button.bottom - button.top, 0.1f)
        assertDp("beside the text", UeSpec.SignIn.BUTTON_SIDES.dp, label.left - button.left)
        assertDp("in the middle", 206.dp, (button.left + button.right) / 2)
        val words = words("Signed in\nConnecting to MacBook Pro\nContinue")
        assertDp("under the words", UeSpec.SignIn.UNDER_MARK.dp, button.top - words.bottom)
        val cover = bounds("signin-cover")
        val top = words.top - (UeSpec.SignIn.UNDER_MARK + UeSpec.SignIn.MARK).dp
        assertDp("all of it", (cover.top + cover.bottom) / 2 - UeSpec.SignIn.HIGHER.dp, (top + button.bottom) / 2)

        turnTo(Stage.UNREACHABLE)
        val code = bounds("signin-error-code")
        assertDp("the code", cover.bottom - UeSpec.SignIn.BOTTOM.dp, code.bottom)
        val error = words("Google can’t be reached\nCheck your network or your VPN. It tries again by itself when the network is back.\nRetry")
        val sign = ring(error)
        assertTrue("the triangle: ${sign.width()}", sign.width() in 30..UeSpec.SignIn.WARNING)
    }

    // Large text

    @Test
    @Config(qualifiers = "w360dp-h640dp-mdpi")
    fun largeTextGrowsAndNothingLiesOverAnotherThing() {
        show(fontScale = 2f)
        val bar = bounds("signin-cover").top
        assertTrue("the bar grows: $bar", bar > 64.dp)
        turnTo(Stage.OPENING)
        val opening = words("Opening Google\nThis can take a few seconds.")
        assertTrue(composeRule.onNodeWithText(NOTE).performScrollTo().getUnclippedBoundsInRoot().top > words("Opening Google\nThis can take a few seconds.").bottom)
        assertTrue(opening.bottom > opening.top)

        turnTo(Stage.UNREACHABLE)
        composeRule.onNodeWithTag("btn-relay-signin-retry").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("signin-error-code").performScrollTo().assertIsDisplayed()
        assertTrue(bounds("signin-error-code").top >= bounds("btn-relay-signin-retry").bottom)
        val address = bounds("signin-address")
        assertTrue(composeRule.onNodeWithText("Sign in with Google").getUnclippedBoundsInRoot().bottom <= address.top + 1.dp)
        assertTrue(address.bottom <= bounds("signin-cover").top)
    }

    /** The largest text that keeps the title in the bar, on the narrowest phone. */
    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi")
    fun theTitleGetsSmallerInTheBarAndIsNotCut() {
        show(fontScale = 1.3f)
        val title = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithTag(PAGE_BAR_TITLE_TAG, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(title) }
        assertEquals("Sign in with Google", title.single().layoutInput.text.text)
        assertFalse(title.single().isLineEllipsized(0))
        assertTrue(bounds(PAGE_BAR_TITLE_TAG).right <= bounds("btn-relay-signin-menu").left)
    }

    // Motion

    private fun isWhite(picture: Bitmap): Boolean = picture.getPixel(20, 850) == Color.White.toArgb()

    /** With the clock stopped nobody else says that the state has changed. */
    private fun turnToWithoutWaiting(next: Stage) {
        composeRule.runOnUiThread {
            stage = next
            Snapshot.sendApplyNotifications()
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()
    }

    private fun assertFadesIn200Ms() {
        composeRule.mainClock.autoAdvance = false
        val cover = AntigravityDesignTokens.extendedColors(darkTheme = true).canvasObsidian.toArgb()
        turnToWithoutWaiting(Stage.PAGE)
        composeRule.mainClock.advanceTimeBy(100)
        val half = picture()
        assertFalse("half way it isn't gone", isWhite(half))
        assertFalse("half way it isn't whole", half.getPixel(20, 850) == cover)
        composeRule.mainClock.advanceTimeBy(150)
        assertTrue("after 200 ms", isWhite(picture()))
        assertGone("signin-cover")

        turnToWithoutWaiting(Stage.SIGNED_IN)
        composeRule.mainClock.advanceTimeBy(100)
        val back = picture().getPixel(20, 850)
        assertFalse("it comes back the same way", back == cover || back == Color.White.toArgb())
        composeRule.mainClock.advanceTimeBy(150)
        assertEquals("opaque", cover, picture().getPixel(20, 850))
    }

    @Test
    fun theCoverFadesIn200Ms() {
        show()
        assertFalse("there from the first frame", isWhite(picture()))
        assertFadesIn200Ms()
    }

    @Test
    fun theCoverFadesAlsoWithAnimationsOff() {
        show(reducedMotion = true)
        assertFadesIn200Ms()
    }

    private fun Bitmap.lineAt(area: DpRect): List<Int> {
        val pixels = IntArray((area.bottom - area.top).value.toInt() * width)
        getPixels(pixels, 0, width, 0, area.top.value.toInt(), width, pixels.size / width)
        return pixels.toList()
    }

    @Test
    fun betweenTwoCoversTheWordsFadeIntoEachOther() {
        show()
        val area = words("Opening Google\nThis can take a few seconds.")
        val before = picture().lineAt(area)
        composeRule.mainClock.autoAdvance = false
        turnToWithoutWaiting(Stage.STILL_OPENING)
        assertWords("Still opening", "Check your network or your VPN.")
        composeRule.mainClock.advanceTimeBy(100)
        val half = picture().lineAt(area)
        composeRule.mainClock.advanceTimeBy(150)
        val after = picture().lineAt(area)
        composeRule.mainClock.advanceTimeBy(500)
        assertFalse("half way it is on its way", half == before || half == after)
        assertFalse("the words are others", after == before)
        assertEquals("done after 200 ms", after, picture().lineAt(area))
    }

    @Test
    fun withReducedMotionTheUsualRingStandsUnderTheMark() {
        show(reducedMotion = true)
        val words = words("Opening Google\nThis can take a few seconds.")
        val ring = bounds("ring-under-still-mark")
        assertDp("above the words", UeSpec.SignIn.UNDER_MARK.dp, words.top - ring.bottom)
        turnTo(Stage.UNREACHABLE)
        assertGone("ring-under-still-mark")
    }

    @Test
    fun withoutReducedMotionThereIsOneRing() {
        show()
        assertGone("ring-under-still-mark")
    }

    // The room at the bottom

    private fun pageBottom(tappable: Int, keyboard: Int): Dp {
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 48))
            .setInsets(WindowInsetsCompat.Type.tappableElement(), Insets.of(0, 0, 0, tappable))
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, keyboard))
            .build()
        stage = Stage.PAGE
        show(insets = insets)
        return bounds("page").bottom
    }

    @Test
    fun withGesturesThePageReachesTheEdge() = assertDp("bottom", 915.dp, pageBottom(tappable = 0, keyboard = 0))

    @Test
    fun threeButtonsHaveTheirRoom() = assertDp("bottom", (915 - 48).dp, pageBottom(tappable = 48, keyboard = 0))

    @Test
    fun theKeyboardCountsOnce() = assertDp("bottom", (915 - 300).dp, pageBottom(tappable = 48, keyboard = 300))

    @Test
    fun lightThemeTitleBarAndBottomInsetStayLightCanvasWhileLoadingAndAfterReveal() {
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 24, 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 48))
            .setInsets(WindowInsetsCompat.Type.tappableElement(), Insets.of(0, 0, 0, 48))
            .build()
        val lightCanvas = AntigravityDesignTokens.extendedColors(darkTheme = false).canvasObsidian.toArgb()
        show(darkTheme = false, insets = insets)

        val duringLoading = picture()
        assertEquals("status/title bar ground stays light canvas while loading", lightCanvas, duringLoading.getPixel(206, 8))
        assertEquals("bottom nav inset stays light canvas while loading", lightCanvas, duringLoading.getPixel(206, 900))
        assertEquals("cover ground stays light canvas while loading", lightCanvas, duringLoading.getPixel(20, 760))

        turnTo(Stage.PAGE)
        val afterReveal = picture()
        assertEquals("status/title bar ground stays light canvas after reveal", lightCanvas, afterReveal.getPixel(206, 8))
        assertEquals("bottom nav inset stays light canvas after reveal", lightCanvas, afterReveal.getPixel(206, 900))
        assertEquals("middle page is visible after reveal", Color.White.toArgb(), afterReveal.getPixel(20, 760))
    }

    // Held sideways

    @Test
    @Config(qualifiers = "w915dp-h412dp-land-mdpi")
    fun theCameraAndTheThreeButtonsHaveTheirRoomAtTheSides() {
        stage = Stage.PAGE
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(40, 0, 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 48, 0))
            .build()
        show(insets = insets)
        val page = bounds("page")
        assertDp("the camera", 40.dp, page.left)
        assertDp("the buttons", (915 - 48).dp, page.right)
        assertTrue(bounds("btn-relay-signin-cancel").left >= 40.dp)
        assertTrue(bounds("btn-relay-signin-menu").right <= (915 - 48).dp)
        val canvas = AntigravityDesignTokens.extendedColors(darkTheme = true).canvasObsidian.toArgb()
        val picture = picture()
        listOf(5, 910).forEach { assertEquals("beside the page", canvas, picture.getPixel(it, 200)) }
    }

    // From start to end, driven by events

    private var page by mutableStateOf(CloudRelaySignInPage.start(RELAY, 0))
    private var now = 0L

    private fun after(ms: Long, vararg events: Event) {
        now += ms
        composeRule.mainClock.advanceTimeBy(ms)
        composeRule.runOnIdle { events.forEach { page = page.on(it, now) } }
        composeRule.waitForIdle()
    }

    @Test
    fun theWayThroughASignIn() {
        show(page = { page }, clock = { now })
        after(100, Event.Started(RELAY))
        assertWords("Opening Google", "This can take a few seconds.")
        composeRule.onNodeWithTag("signin-address").assertContentDescriptionEquals("Address $RELAY")
        after(4_900)
        assertWords("Still opening", "Check your network or your VPN.")

        after(500, Event.Started(GOOGLE))
        composeRule.onNodeWithTag("signin-address").assertContentDescriptionEquals("Address $GOOGLE")
        after(500, Event.Committed(GOOGLE))
        assertGone("signin-cover")
        composeRule.onNodeWithText(GOOGLES_PAGE).assertIsDisplayed()

        after(20_000, Event.Started(RELAY))
        assertWords(null, "Connecting to MacBook Pro")
        after(100, Event.Cookies(true))
        assertWords("Signed in", "Connecting to MacBook Pro")
        after(500, Event.Committed(RELAY), Event.Loaded(RELAY))
        composeRule.onNodeWithTag("signin-address").assertContentDescriptionEquals("Address $RELAY")
        after(5_000)
        assertGone("btn-relay-use-session")
        after(600)
        composeRule.onNodeWithTag("btn-relay-use-session").assertIsDisplayed()
    }

    @Test
    fun withoutASignInTheRelaysPageShowsAfter3Seconds() {
        show(page = { page }, clock = { now })
        after(100, Event.Started(RELAY))
        after(500, Event.Committed(RELAY), Event.Cookies(false), Event.Loaded(RELAY))
        after(2_900)
        assertWords("Opening Google", "This can take a few seconds.")
        after(200)
        assertGone("signin-cover")
    }

    @Test
    fun anErrorThenRetryOpensAgain() {
        show(page = { page }, clock = { now })
        after(100, Event.Started(RELAY))
        after(15_000, Event.Failed("-8"))
        composeRule.onNodeWithTag("signin-error-code").assertTextEquals("Code -8")
        assertGone("signin-progress")
        after(60_000)
        composeRule.onNodeWithTag("btn-relay-signin-retry").assertIsDisplayed()
        after(0, Event.Retry)
        assertWords("Opening Google", "This can take a few seconds.")
        assertEquals(0, composeRule.onAllNodesWithTag("btn-relay-signin-retry").fetchSemanticsNodes().size)
    }

    private fun hasTextExactly(text: String) = SemanticsMatcher("says “$text”") { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } == listOf(text)
    }

    private companion object {
        const val RELAY = "antigravity.google.com"
        const val GOOGLE = "accounts.google.com"
        const val GOOGLES_PAGE = "Google’s own page"
        const val NOTE = "You type your password on Google’s page. PocketIon keeps only what Google gives back, on this phone."
    }
}
