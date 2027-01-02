package dev.antigravity.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.chat.CHAT_TOP_END_OF_HISTORY_KEY
import dev.antigravity.android.ui.chat.CHAT_TOP_LOADING_TAG
import dev.antigravity.android.ui.chat.CHAT_TOP_STATUS_SLOT_KEY
import dev.antigravity.android.ui.chat.EarlierMessagesRow
import dev.antigravity.android.ui.chat.EarlierMessagesTimer
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.EarlierMessagesStatus
import dev.antigravity.shared.domain.HistoryPaginationPhase
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.UeSpec
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What stands on top of the oldest message (`v2-ds-top-of-list`), with a clock the test sets. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class EarlierMessagesRowTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var phase by mutableStateOf(HistoryPaginationPhase.IDLE)
    private var offersMore by mutableStateOf(false)
    private var hasHiddenMessages by mutableStateOf(false)
    private var canTap by mutableStateOf(true)
    private var loads = 0
    private var retries = 0
    private lateinit var page: View

    private fun open(language: AppLanguage = AppLanguage.ENGLISH, fontScale: Float = 1f, reducedMotion: Boolean = false) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            page = LocalView.current
            Page(language = language, fontScale = fontScale, reducedMotion = reducedMotion) {
                val timer = remember { EarlierMessagesTimer { composeRule.mainClock.currentTime } }
                LaunchedEffect(phase) { timer.follow(phase) }
                Row(timer)
                Text("cache.ts keeps sessions for 24 hours.", Modifier.testTag(MESSAGE))
            }
        }
        frame()
    }

    @Composable
    private fun Page(
        language: AppLanguage,
        fontScale: Float = 1f,
        reducedMotion: Boolean = false,
        dark: Boolean = true,
        content: @Composable () -> Unit,
    ) {
        AntigravityTheme(darkTheme = dark, language = language, reducedMotionOverride = reducedMotion) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                Column(
                    Modifier
                        .width(412.dp)
                        .background(LocalPocketIonStyle.current.colors.canvasObsidian)
                        .padding(horizontal = 16.dp),
                ) { content() }
            }
        }
    }

    @Composable
    private fun Row(timer: EarlierMessagesTimer) {
        EarlierMessagesRow(
            phase = phase,
            offersMore = offersMore,
            hasHiddenMessages = hasHiddenMessages,
            canTap = canTap,
            computer = "MacBook Pro",
            timer = timer,
            onLoad = { loads += 1 },
            onRetry = { retries += 1 },
        )
    }

    private fun frame() {
        // The clock stands still, so nothing else tells the page that a state has changed.
        Snapshot.sendApplyNotifications()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()
    }

    private fun show(phase: HistoryPaginationPhase, offersMore: Boolean = false) {
        this.phase = phase
        this.offersMore = offersMore
        frame()
    }

    private fun node(tag: String = SERVER) = composeRule.onNodeWithTag(tag)

    @Test
    fun aRingFirstWordsAfterTwoSecondsAndSlowAfterTen() {
        open()
        phase = HistoryPaginationPhase.LOADING_REMOTE
        frame()
        composeRule.mainClock.advanceTimeBy(200)
        node().assertDoesNotExist()

        composeRule.mainClock.advanceTimeBy(200)
        node().assertContentDescriptionEquals("Getting earlier messages").assertWidthIsEqualTo(RING_ALONE)
        composeRule.onNodeWithTag(CHAT_TOP_LOADING_TAG, useUnmergedTree = true).assertWidthIsEqualTo(UeSpec.Top.RING.dp)

        composeRule.mainClock.advanceTimeBy(1_700)
        node().assertContentDescriptionEquals("Getting earlier messages").assertWidthIsAtLeast(120.dp)

        composeRule.mainClock.advanceTimeBy(8_000)
        node().assertContentDescriptionEquals("Slow connection").assertHasNoClickAction()
    }

    @Test
    fun aQuickLoadShowsNothingAndARingThatShowedStaysAMoment() {
        open()
        show(HistoryPaginationPhase.LOADING_REMOTE)
        composeRule.mainClock.advanceTimeBy(150)
        show(HistoryPaginationPhase.IDLE, offersMore = true)
        node().assertContentDescriptionEquals("Earlier messages")

        show(HistoryPaginationPhase.LOADING_REMOTE)
        composeRule.mainClock.advanceTimeBy(400)
        show(HistoryPaginationPhase.IDLE, offersMore = true)
        node().assertContentDescriptionEquals("Getting earlier messages").assertHasNoClickAction()
        composeRule.mainClock.advanceTimeBy(500)
        node().assertContentDescriptionEquals("Earlier messages").assertHasClickAction()
    }

    @Test
    fun theMessageUnderItStaysWhereItIsInEveryState() = everyStateIsAsHigh(AppLanguage.ENGLISH, 1f)

    @Test
    fun theMessageStaysWhereItIsInChineseToo() = everyStateIsAsHigh(AppLanguage.ZH_HANS, 1f)

    @Test
    fun theMessageStaysWhereItIsWithTextTwiceAsLarge() = everyStateIsAsHigh(AppLanguage.ENGLISH, 2f)

    private fun everyStateIsAsHigh(language: AppLanguage, fontScale: Float) {
        open(language, fontScale)
        val tops = mutableMapOf<String, Float>()
        fun note(what: String, status: EarlierMessagesStatus) {
            val shown = composeRule.onAllNodes(SPEAKS).fetchSemanticsNodes()
                .flatMap { it.config[SemanticsProperties.ContentDescription] }
            assertEquals("$what must be on the screen", listOfNotNull(status.voice("MacBook Pro", language)), shown)
            tops[what] = composeRule.onNodeWithTag(MESSAGE).getUnclippedBoundsInRoot().top.value
        }
        note("nothing", EarlierMessagesStatus.NOTHING)
        show(HistoryPaginationPhase.IDLE, offersMore = true)
        note("more", EarlierMessagesStatus.MORE)
        show(HistoryPaginationPhase.RETRYABLE_ERROR)
        note("failed", EarlierMessagesStatus.FAILED)
        show(HistoryPaginationPhase.OFFLINE_CACHED_ONLY)
        note("offline", EarlierMessagesStatus.OFFLINE)
        show(HistoryPaginationPhase.EXHAUSTED_EARLIEST)
        note("beginning", EarlierMessagesStatus.BEGINNING)
        show(HistoryPaginationPhase.LOADING_REMOTE)
        for ((what, wait, status) in LOADING) {
            composeRule.mainClock.advanceTimeBy(wait)
            note(what, status)
        }
        assertEquals("$tops", 9, tops.size)
        assertEquals("$tops", tops.values.min(), tops.values.max(), 0.5f)
        if (fontScale == 1f) assertEquals("$tops", UeSpec.Top.PLACE.toFloat(), tops.values.max(), 0.5f)
    }

    @Test
    fun whatCanBeDoneIsAButton() {
        open()
        show(HistoryPaginationPhase.IDLE, offersMore = true)
        node().assertHeightIsEqualTo(UeSpec.Top.CAPSULE.dp).assertTouchHeightIsEqualTo(48.dp).performClick()
        assertEquals(1, loads)

        show(HistoryPaginationPhase.RETRYABLE_ERROR)
        node().assertContentDescriptionEquals("Couldn’t load earlier messages, Retry").assertTouchHeightIsEqualTo(48.dp).performClick()
        assertEquals(1, retries)

        canTap = false
        frame()
        node().assertIsNotEnabled()

        show(HistoryPaginationPhase.OFFLINE_CACHED_ONLY)
        node().assertContentDescriptionEquals("Earlier messages aren’t on this phone").assertHasNoClickAction()

        show(HistoryPaginationPhase.EXHAUSTED_EARLIEST)
        node().assertDoesNotExist()
        node(CHAT_TOP_END_OF_HISTORY_KEY).assertContentDescriptionEquals("Beginning").assertHasNoClickAction()
    }

    @Test
    fun aPageThatIsOnThePhoneCanBeTappedWithoutAButton() {
        open()
        hasHiddenMessages = true
        frame()
        node(LOCAL).assertContentDescriptionEquals("Earlier messages").performClick()
        assertEquals(1, loads)

        show(HistoryPaginationPhase.LOADING_LOCAL_DELAYED)
        composeRule.mainClock.advanceTimeBy(400)
        node(LOCAL).assertHasNoClickAction()
    }

    /** One node speaks, politely, and it speaks Chinese to those who read Chinese. */
    @Test
    fun eachStateIsSaidOnce() {
        open(AppLanguage.ZH_HANS)
        fun assertSays(words: String) {
            composeRule.onNode(SPEAKS).assertContentDescriptionEquals(words)
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
            composeRule.onNodeWithTag(CHAT_TOP_STATUS_SLOT_KEY).assertExists()
        }
        composeRule.onNode(SPEAKS).assertDoesNotExist()
        show(HistoryPaginationPhase.IDLE, offersMore = true)
        assertSays("更早消息")
        show(HistoryPaginationPhase.RETRYABLE_ERROR)
        assertSays("无法加载更早消息，重试")
        show(HistoryPaginationPhase.OFFLINE_CACHED_ONLY)
        assertSays("更早的消息不在这部手机上")
        show(HistoryPaginationPhase.EXHAUSTED_EARLIEST)
        assertSays("最早的消息")
        show(HistoryPaginationPhase.LOADING_REMOTE)
        composeRule.mainClock.advanceTimeBy(400)
        assertSays("正在获取更早消息")
        composeRule.mainClock.advanceTimeBy(2_000)
        assertSays("正在获取更早消息")
        composeRule.mainClock.advanceTimeBy(8_000)
        assertSays("网络较慢")
    }

    @Test
    fun theLineAtTheEndKeepsItsHeightInEveryState() {
        val now = dev.antigravity.android.ui.time.PageNow(1_760_000_000_000L, utcOffsetSeconds = 0)
        var status by mutableStateOf(dev.antigravity.shared.domain.HostStatusShown(dev.antigravity.shared.domain.HostShown.ONLINE))
        var retryClicks = 0
        var signInClicks = 0
        composeRule.setContent {
            Page(AppLanguage.ENGLISH, fontScale = 1f) {
                CompositionLocalProvider(dev.antigravity.android.ui.time.LocalPageNow provides now) {
                    Text("All 214 tests pass.", Modifier.testTag("end-message-above"))
                    dev.antigravity.android.ui.chat.OfflineReconnectingLiveLine(
                        hostStatus = status,
                        hostLabel = "MacBook Pro",
                        lastSyncedAtMs = now.nowMs - 3_600_000L,
                        animated = false,
                        onRetry = { retryClicks += 1 },
                        onSignIn = { signInClicks += 1 },
                    )
                    Text("composer-anchor", Modifier.testTag("end-anchor-below"))
                }
            }
        }
        val states = listOf(
            "online" to dev.antigravity.shared.domain.HostStatusShown(dev.antigravity.shared.domain.HostShown.ONLINE),
            "trying" to dev.antigravity.shared.domain.HostStatusShown(dev.antigravity.shared.domain.HostShown.TRYING, dev.antigravity.shared.domain.HostStatusReason.RECONNECTING),
            "offline" to dev.antigravity.shared.domain.HostStatusShown(dev.antigravity.shared.domain.HostShown.OFFLINE),
            "syncing" to dev.antigravity.shared.domain.HostStatusShown(dev.antigravity.shared.domain.HostShown.SYNCING),
            "slow" to dev.antigravity.shared.domain.HostStatusShown(dev.antigravity.shared.domain.HostShown.DELAYED),
            "no-internet" to dev.antigravity.shared.domain.HostStatusShown(dev.antigravity.shared.domain.HostShown.OFFLINE, dev.antigravity.shared.domain.HostStatusReason.NO_NETWORK),
            "sign-in" to dev.antigravity.shared.domain.HostStatusShown(dev.antigravity.shared.domain.HostShown.OFFLINE, dev.antigravity.shared.domain.HostStatusReason.SIGN_IN),
        )
        val anchorTops = mutableMapOf<String, Float>()
        for ((name, hostStatus) in states) {
            composeRule.runOnIdle { status = hostStatus }
            composeRule.waitForIdle()
            val aboveBottom = composeRule.onNodeWithTag("end-message-above").getUnclippedBoundsInRoot().bottom.value
            val belowTop = composeRule.onNodeWithTag("end-anchor-below").getUnclippedBoundsInRoot().top.value
            anchorTops[name] = belowTop - aboveBottom
            if (name == "slow") {
                composeRule.onNodeWithTag("chat-offline-live-line")
                    .assertContentDescriptionEquals("Slow connection, Retry")
                    .performClick()
            } else if (name == "sign-in") {
                composeRule.onNodeWithTag("chat-offline-live-line")
                    .assertContentDescriptionEquals("Sign in needed, Sign in to Google")
                    .performClick()
            }
        }
        assertEquals(7, anchorTops.size)
        assertEquals("$anchorTops", anchorTops.values.min(), anchorTops.values.max(), 0.5f)
        assertEquals("$anchorTops", UeSpec.Top.END.toFloat(), anchorTops.values.max(), 0.5f)
        assertEquals(1, retryClicks)
        assertEquals(1, signInClicks)
    }

    @Test
    fun theRingGoesOnTurningUnderReduceMotion() {
        open(reducedMotion = true)
        show(HistoryPaginationPhase.LOADING_REMOTE)
        composeRule.mainClock.advanceTimeBy(500)
        fun pixels(): IntArray = composeRule.runOnIdle {
            val picture = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
            page.draw(Canvas(picture))
            IntArray(page.width * page.height).also { picture.getPixels(it, 0, page.width, 0, 0, page.width, page.height) }
        }
        val before = pixels()
        composeRule.mainClock.advanceTimeBy(400)
        assertFalse("the ring stands still", before.contentEquals(pixels()))
    }

    /** The same steps as `emulatorTheTopOfAChatKeepsItsPlace`, which runs on a device. */
    @Test
    fun theChatPageHasThePlaceOnTopOfTheOldestMessage() {
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator(),
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }
        composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag(CHAT_TOP_STATUS_SLOT_KEY))
        node(CHAT_TOP_STATUS_SLOT_KEY).assertIsDisplayed().assertHeightIsEqualTo(UeSpec.Top.PLACE.dp)
        composeRule.onNodeWithTag(CHAT_TOP_LOADING_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w412dp-h1600dp-xxhdpi")
    fun picturesOfEveryState() {
        composeRule.mainClock.autoAdvance = false
        var shown by mutableStateOf(Triple(AppLanguage.ENGLISH, 1f, true))
        composeRule.setContent {
            val (language, fontScale, dark) = shown
            Page(language, fontScale, dark = dark) {
                for ((phase, more, waitedMs) in STATES) {
                    val timer = remember { EarlierMessagesTimer { waitedMs } }
                    // One look, then the clock stands still for the picture.
                    LaunchedEffect(Unit) {
                        launch(start = CoroutineStart.UNDISPATCHED) { timer.follow(phase, startedAtMs = 0L) }.cancel()
                    }
                    EarlierMessagesRow(phase, more, false, true, "MacBook Pro", timer, {}, {})
                    Text(
                        "cache.ts keeps sessions for 24 hours.",
                        Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        color = LocalPocketIonStyle.current.colors.inkReading,
                    )
                }
            }
        }
        for (language in AppLanguage.entries) for (fontScale in listOf(1f, 2f)) for (dark in listOf(true, false)) {
            shown = Triple(language, fontScale, dark)
            Snapshot.sendApplyNotifications()
            composeRule.mainClock.advanceTimeBy(700)
            val name = "TOP_OF_LIST_${language.name}_${if (dark) "DARK" else "LIGHT"}${if (fontScale > 1f) "_LARGE" else ""}"
            composeRule.onRoot().captureRoboImage("build/outputs/android_ue/$name.png")
        }
    }

    private companion object {
        const val MESSAGE = "message"
        const val LOCAL = "btn-load-earlier-messages"
        const val SERVER = "btn-load-earlier-server-history"
        val SPEAKS = SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription)
        val RING_ALONE = (UeSpec.Top.RING + 2 * 12).dp
        val LOADING = listOf(
            Triple("just begun", 200L, EarlierMessagesStatus.NOTHING),
            Triple("ring", 200L, EarlierMessagesStatus.RING),
            Triple("getting", 1_700L, EarlierMessagesStatus.GETTING),
            Triple("slow", 8_000L, EarlierMessagesStatus.SLOW),
        )
        val STATES = listOf(
            Triple(HistoryPaginationPhase.LOADING_REMOTE, false, 200L),
            Triple(HistoryPaginationPhase.LOADING_REMOTE, false, 400L),
            Triple(HistoryPaginationPhase.LOADING_REMOTE, false, 2_100L),
            Triple(HistoryPaginationPhase.LOADING_REMOTE, false, 10_100L),
            Triple(HistoryPaginationPhase.IDLE, true, 0L),
            Triple(HistoryPaginationPhase.RETRYABLE_ERROR, false, 0L),
            Triple(HistoryPaginationPhase.OFFLINE_CACHED_ONLY, false, 0L),
            Triple(HistoryPaginationPhase.EXHAUSTED_EARLIEST, false, 0L),
        )
    }
}
