package dev.antigravity.shared.model

import dev.antigravity.shared.model.CloudRelaySignInPage.Event
import dev.antigravity.shared.model.CloudRelaySignInPage.Stage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Events only: no web view, no network, nobody signs in. */
class CloudRelaySignInPageTest {
    private val relay = "antigravity.google.com"
    private val google = "accounts.google.com"

    /** Plays events, each at its time. */
    private fun after(vararg events: Pair<Long, Event>): CloudRelaySignInPage =
        events.fold(CloudRelaySignInPage.start(relay, 0)) { page, (at, event) -> page.on(event, at) }

    private val onGoogle = arrayOf(
        100L to Event.Started(relay),
        200L to Event.Started(google),
        900L to Event.Committed(google),
        1_200L to Event.Loaded(google),
    )

    @Test
    fun opensThenSaysThatItIsStillOpening() {
        val page = after(100L to Event.Started(relay))
        assertEquals(Stage.OPENING, page.stage(0))
        assertEquals(5_000L, page.nextChangeAtMs(100))
        assertEquals(Stage.OPENING, page.stage(4_999))
        assertEquals(Stage.STILL_OPENING, page.stage(5_000))
        assertNull(page.nextChangeAtMs(5_000))
    }

    @Test
    fun aRestartWithoutAnErrorKeepsTheClock() {
        val page = after(100L to Event.Started(relay), 3_000L to Event.Stopped, 3_100L to Event.Started(relay))
        assertEquals(Stage.STILL_OPENING, page.stage(5_000))
    }

    @Test
    fun googleAndACompanysOwnSignInAreThePage() {
        assertEquals(Stage.PAGE, after(*onGoogle).stage(1_200))
        val company = after(*onGoogle, 9_000L to Event.Started("login.example.com"), 9_400L to Event.Committed("login.example.com"))
        assertEquals(Stage.PAGE, company.stage(9_400))
        assertNull(company.nextChangeAtMs(9_400))
    }

    @Test
    fun aReloadOfThePageKeepsIt() {
        val page = after(*onGoogle, 9_000L to Event.Started(google))
        assertEquals(Stage.PAGE, page.stage(9_000))
        assertEquals(Stage.PAGE, page.stage(60_000))
    }

    @Test
    fun signedInAsSoonAsTheWayBackBeginsAndLaterWithContinue() {
        val page = after(*onGoogle, 20_000L to Event.Cookies(true), 20_100L to Event.Started(relay))
        assertEquals(Stage.SIGNED_IN, page.stage(20_100))
        assertEquals(26_100L, page.nextChangeAtMs(20_100))

        val there = page.on(Event.Committed(relay), 20_600).on(Event.Loaded(relay), 21_000).on(Event.Cookies(true), 21_100)
        assertEquals(Stage.SIGNED_IN, there.stage(26_099))
        assertEquals(Stage.SIGNED_IN_CONTINUE, there.stage(26_100))
        assertNull(there.nextChangeAtMs(26_100))
    }

    @Test
    fun cookiesCountOnlyOnTheRelay() {
        assertEquals(Stage.PAGE, after(*onGoogle, 2_000L to Event.Cookies(true)).stage(60_000))
        assertEquals(Stage.OPENING, after(100L to Event.Cookies(true), 200L to Event.Started(relay)).stage(200))
    }

    @Test
    fun oldCookiesAreForgottenWhenGoogleAsks() {
        val onRelay = after(100L to Event.Started(relay), 500L to Event.Committed(relay), 600L to Event.Cookies(true))
        assertEquals(Stage.SIGNED_IN, onRelay.stage(600))
        val leaving = onRelay.on(Event.Started(google), 700)
        assertEquals(Stage.OPENING, leaving.stage(700))
        val asked = leaving.on(Event.Committed(google), 900)
        assertEquals(Stage.PAGE, asked.stage(900))
        assertEquals(Stage.RETURNING, asked.on(Event.Started(relay), 30_000).stage(30_000))
    }

    @Test
    fun theComputersPageShowsOnlyWhenNothingElseHelps() {
        val page = after(100L to Event.Started(relay), 500L to Event.Committed(relay))
        assertEquals(Stage.OPENING, page.stage(3_600))
        val loaded = page.on(Event.Loaded(relay), 1_000)
        assertEquals(4_000L, loaded.nextChangeAtMs(1_000))
        assertEquals(Stage.OPENING, loaded.stage(3_999))
        assertEquals(Stage.PAGE, loaded.stage(4_000))
        // Cookies that come after all take over.
        assertEquals(Stage.SIGNED_IN, loaded.on(Event.Cookies(true), 8_000).stage(8_000))
    }

    @Test
    fun stuckCountsFromTheEndOfTheLoadAlsoWhenItIsStillOpening() {
        val page = after(100L to Event.Started(relay), 4_000L to Event.Committed(relay), 4_500L to Event.Loaded(relay))
        assertEquals(5_000L, page.nextChangeAtMs(4_500))
        assertEquals(Stage.STILL_OPENING, page.stage(5_000))
        assertEquals(7_500L, page.nextChangeAtMs(5_000))
        assertEquals(Stage.PAGE, page.stage(7_500))
    }

    @Test
    fun theWayToGoogleStaysCoveredUntilItIsThere() {
        val shown = after(100L to Event.Started(relay), 500L to Event.Committed(relay), 1_000L to Event.Loaded(relay))
        assertEquals(Stage.PAGE, shown.stage(9_000))
        val leaving = shown.on(Event.Started(google), 9_000)
        assertEquals(Stage.OPENING, leaving.stage(9_000))
        // The cover came back, so it waits anew.
        assertEquals(14_000L, leaving.nextChangeAtMs(9_000))
        assertEquals(Stage.PAGE, leaving.on(Event.Committed(google), 9_500).stage(9_500))
    }

    @Test
    fun backFromGoogleItDoesntSayOpeningGoogle() {
        val back = after(*onGoogle, 30_000L to Event.Started(relay))
        assertEquals(Stage.RETURNING, back.stage(30_000))
        assertEquals(Stage.STILL_OPENING, back.stage(35_000))
        assertEquals(Stage.PAGE, back.on(Event.Stopped, 30_500).stage(30_500))
    }

    @Test
    fun anErrorThenRetry() {
        val page = after(100L to Event.Started(relay), 15_000L to Event.Failed(" -1001 "))
        assertEquals(Stage.UNREACHABLE, page.stage(60_000))
        assertEquals("-1001", page.failure?.code)
        assertNull(page.nextChangeAtMs(15_000))

        val again = page.on(Event.Retry, 60_000)
        assertEquals(Stage.OPENING, again.stage(60_000))
        assertEquals(65_000L, again.nextChangeAtMs(60_000))
        assertNull(again.failure)
    }

    @Test
    fun itTriesAgainByItself() {
        val page = after(*onGoogle, 2_000L to Event.Started(google), 9_000L to Event.Failed("ERR_CONNECTION_RESET"))
        assertEquals("ERR_CONNECTION_RESET", page.failure?.code)
        val again = page.on(Event.Started(google), 20_000)
        assertEquals(Stage.OPENING, again.stage(20_000))
        assertEquals(Stage.PAGE, again.on(Event.Committed(google), 20_500).stage(20_500))
    }

    @Test
    fun theBrowsersOwnErrorPageIsNeverShown() {
        val page = after(100L to Event.Started(relay), 500L to Event.Failed("-2"), 510L to Event.Committed(google), 520L to Event.Loaded(google))
        assertEquals(Stage.UNREACHABLE, page.stage(600))
        assertEquals(relay, page.address)
    }

    @Test
    fun anEmptyPageIsNoPage() {
        val page = after(100L to Event.Committed(null), 200L to Event.Committed(" "), 300L to Event.Loaded(null))
        assertEquals(Stage.OPENING, page.stage(300))
    }

    @Test
    fun continueWithoutCookiesShowsTheRelaysPage() {
        val page = after(*onGoogle, 20_000L to Event.Cookies(true), 20_100L to Event.Committed(relay), 27_000L to Event.NothingToContinue)
        assertEquals(Stage.PAGE, page.stage(27_000))
        assertEquals(Stage.SIGNED_IN, page.on(Event.Cookies(true), 28_000).stage(28_000))
        assertEquals(Stage.RETURNING, page.on(Event.Started(relay), 28_000).stage(28_000))
    }

    @Test
    fun anotherAccountStartsFromTheBeginning() {
        val page = after(*onGoogle, 5_000L to Event.Cookies(true), 6_000L to Event.Reset)
        assertEquals(CloudRelaySignInPage.start(relay, 6_000), page)
        assertEquals(Stage.OPENING, page.stage(6_000))
    }

    @Test
    fun theAddressIsThePages() {
        assertEquals("g.co", CloudRelaySignInPage.start("G.co", 0).address)
        assertEquals(relay, after(100L to Event.Started(relay)).address)
        val page = after(*onGoogle)
        assertEquals(google, page.address)
        // Not where a link leads: what stands there is still Google's page.
        val leaving = page.on(Event.Started("login.example.com"), 9_000)
        assertEquals(google, leaving.address)
        assertEquals("login.example.com", leaving.on(Event.Committed("Login.Example.com"), 9_100).address)
    }

    @Test
    fun theAddressIsThatOfThePageThatFailed() {
        val failed = after(100L to Event.Started(relay), 200L to Event.Started(google), 900L to Event.Failed("-2"))
        assertEquals(google, failed.address)
        // The web view also reports that the load has ended.
        assertEquals(google, failed.on(Event.Stopped, 910).address)
        val again = failed.on(Event.Retry, 5_000).on(Event.Started(google), 5_000)
        assertEquals(google, again.address)
        assertEquals(Stage.OPENING, again.stage(5_000))
    }

    @Test
    fun cookiesAreLookedForOnlyAtTheRelay() {
        assertFalse(CloudRelaySignInPage.start(relay, 0).isAtRelay, "nothing has begun")
        assertTrue(after(100L to Event.Started(relay)).isAtRelay)
        assertFalse(after(*onGoogle).isAtRelay)
        val back = after(*onGoogle, 20_000L to Event.Started("antigravity.dev"))
        assertTrue(back.isAtRelay)
        assertTrue(back.on(Event.Committed("antigravity.dev"), 20_500).isAtRelay)
        assertFalse(back.on(Event.Failed("-2"), 20_500).isAtRelay)
    }

    @Test
    fun everythingButThePageHasACover() {
        assertEquals(listOf(Stage.PAGE), Stage.entries.filterNot { it.hasCover })
    }

    @Test
    fun words() {
        val en = AppLanguage.ENGLISH
        val zh = AppLanguage.ZH_HANS
        val w = CloudRelaySignInWords
        assertEquals("Opening Google", w.headline(Stage.OPENING, en))
        assertEquals("可能需要几秒", w.line(Stage.OPENING, null, zh))
        assertEquals("还在打开", w.headline(Stage.STILL_OPENING, zh))
        assertEquals("Check your network or your VPN.", w.line(Stage.STILL_OPENING, null, en))
        assertEquals("Signed in", w.headline(Stage.SIGNED_IN, en))
        assertEquals("Connecting to MacBook Pro", w.line(Stage.SIGNED_IN, "MacBook Pro", en))
        assertEquals("正在连接 MacBook Pro", w.line(Stage.SIGNED_IN_CONTINUE, "MacBook Pro", zh))
        assertNull(w.headline(Stage.RETURNING, en))
        assertEquals("Connecting to MacBook Pro", w.line(Stage.RETURNING, "MacBook Pro", en))
        assertEquals("Google can’t be reached", w.headline(Stage.UNREACHABLE, en))
        assertEquals("请检查网络或 VPN，网络恢复后会自动重试", w.line(Stage.UNREACHABLE, null, zh))
        assertEquals("Code -1001", w.code("-1001", en))

        assertEquals(mapOf(Stage.SIGNED_IN_CONTINUE to "Continue", Stage.UNREACHABLE to "Retry"), Stage.entries.mapNotNull { s -> w.button(s, en)?.let { s to it } }.toMap())
        assertEquals(listOf(Stage.OPENING, Stage.STILL_OPENING), Stage.entries.filter { w.note(it, en) != null })
        assertTrue(Stage.entries.filter { it.hasCover }.all { w.line(it, null, en) != null && w.line(it, null, zh) != null })
    }

    @Test
    fun theComputerHasItsNameOrIsYours() {
        val w = CloudRelaySignInWords
        assertEquals("Office iMac", w.computerName(" Office iMac "))
        listOf(null, "", " ", "auto", "unpaired", "Desktop", "cloud", "Antigravity", "Antigravity Desktop", UUID, "$UUID-v2")
            .forEach { assertNull(w.computerName(it), "$it is no name") }
        assertEquals("Connecting to your computer", w.connectingTo(UUID, AppLanguage.ENGLISH))
        assertEquals("正在连接你的电脑", w.connectingTo(null, AppLanguage.ZH_HANS))
        assertFalse(w.connectingTo("Antigravity Desktop", AppLanguage.ENGLISH).contains("Antigravity"))
    }

    private companion object {
        const val UUID = "0f0f0f0f-1a1a-2b2b-3c3c-4d4d4d4d4d4d"
    }
}
