package dev.antigravity.android.ui.pairing

import dev.antigravity.shared.model.CloudRelaySignInPage
import dev.antigravity.shared.model.CloudRelaySignInPage.Event
import dev.antigravity.shared.model.CloudRelaySignInPage.Stage
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the page is told when a web view says that a load has ended. */
class SignInPageEventsTest {

    private fun afterLoad(hasPage: Boolean, finished: String?, there: String?, isComplete: Boolean = true) =
        signInEventsAfterLoad(hasPage = hasPage, finishedHost = finished, hostThere = there, isComplete = isComplete)

    private fun opening() = CloudRelaySignInPage.start(RELAY, 0).on(Event.Started(RELAY), 0)

    @Test
    fun aPageThatHasLoadedIsLoaded() {
        assertEquals(listOf(Event.Loaded(GOOGLE)), afterLoad(hasPage = true, finished = GOOGLE, there = GOOGLE))
    }

    @Test
    fun aPageThatWasNeverReportedAsSeenIsThereWhenItHasLoaded() {
        val events = afterLoad(hasPage = false, finished = GOOGLE, there = GOOGLE)
        assertEquals(listOf(Event.Committed(GOOGLE), Event.Loaded(GOOGLE)), events)
        assertEquals(Stage.PAGE, events.fold(opening()) { page, event -> page.on(event, 100) }.stage(100))
    }

    /** Reload stops the load before it: the web view reports its end while the next one has begun. */
    @Test
    fun aLoadThatWasStoppedShowsNoPage() {
        val events = afterLoad(hasPage = false, finished = RELAY, there = RELAY, isComplete = false)
        assertEquals(Stage.OPENING, events.fold(opening()) { page, event -> page.on(event, 100) }.stage(100))
    }

    @Test
    fun whenTheLoadLedNowhereThePageFromBeforeIsBack() {
        val events = afterLoad(hasPage = true, finished = RELAY, there = GOOGLE)
        assertEquals(listOf(Event.Loaded(GOOGLE), Event.Stopped), events)
        val onGoogle = opening().on(Event.Committed(GOOGLE), 100).on(Event.Loaded(GOOGLE), 200)
        val leaving = onGoogle.on(Event.Started(RELAY), 300)
        assertEquals(Stage.RETURNING, leaving.stage(300))
        val back = events.fold(leaving) { page, event -> page.on(event, 400) }
        assertEquals(Stage.PAGE, back.stage(400))
        assertEquals(GOOGLE, back.address)
    }

    @Test
    fun theCodeIsTheNumberElseTheNameElseErr() {
        assertEquals("-2", cloudRelayErrorCode(-2, "net::ERR_NAME_NOT_RESOLVED"))
        assertEquals("net::ERR_FAILED", cloudRelayErrorCode(null, " net::ERR_FAILED "))
        assertEquals("ERR", cloudRelayErrorCode(null, " "))
        assertEquals("ERR", cloudRelayErrorCode(null, null))
    }

    @Test
    fun renderProcessGonePolicyAutoRecreatesOnceOnReclaimAndSurfacesErrorOnCrash() {
        assertEquals(
            RenderProcessGoneAction.AUTO_RECREATE,
            decideRenderProcessGoneAction(didCrash = false, reclaimRecoveriesSoFar = 0),
        )
        assertEquals(
            RenderProcessGoneAction.SHOW_UNREACHABLE_AND_REQUIRE_RECREATION,
            decideRenderProcessGoneAction(didCrash = false, reclaimRecoveriesSoFar = 1),
        )
        assertEquals(
            RenderProcessGoneAction.SHOW_UNREACHABLE_AND_REQUIRE_RECREATION,
            decideRenderProcessGoneAction(didCrash = true, reclaimRecoveriesSoFar = 0),
        )
        assertEquals(
            RenderProcessGoneAction.SHOW_UNREACHABLE_AND_REQUIRE_RECREATION,
            decideRenderProcessGoneAction(didCrash = null, reclaimRecoveriesSoFar = 0),
        )
    }

    private companion object {
        const val RELAY = "antigravity.google.com"
        const val GOOGLE = "accounts.google.com"
    }
}
