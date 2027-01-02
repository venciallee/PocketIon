package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AppLanguage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Swift twin: `EarlierMessagesStatusTests`. */
class EarlierMessagesStatusTest {
    /** A conversation whose clock the test sets. Starts at 5 s, so that a time of 0 can't pass by accident. */
    private class Load(private var phase: HistoryPaginationPhase, var offersMore: Boolean = false, startedAt: Long? = null) {
        private var clock = EarlierMessagesClock().follow(phase, START, startedAt?.let { START + it })

        fun turnsInto(next: HistoryPaginationPhase, at: Long) {
            phase = next
            clock = clock.follow(next, START + at)
        }

        fun at(ms: Long): EarlierMessagesStatus = clock.status(phase, offersMore, START + ms)

        fun nextChangeAt(ms: Long): Long? = clock.nextChangeInMs(START + ms)?.let { ms + it }
    }

    @Test
    fun aLoadSaysMoreTheLongerItTakes() {
        listOf(HistoryPaginationPhase.LOADING_REMOTE, HistoryPaginationPhase.LOADING_LOCAL_DELAYED).forEach { phase ->
            val load = Load(phase)
            assertEquals(EarlierMessagesStatus.NOTHING, load.at(200))
            assertEquals(EarlierMessagesStatus.RING, load.at(400))
            assertEquals(EarlierMessagesStatus.RING, load.at(1_900))
            assertEquals(EarlierMessagesStatus.GETTING, load.at(2_100))
            assertEquals(EarlierMessagesStatus.GETTING, load.at(9_900))
            assertEquals(EarlierMessagesStatus.SLOW, load.at(10_100))
            assertEquals(EarlierMessagesStatus.SLOW, load.at(60_000))
        }
    }

    @Test
    fun itAsksToBeLookedAtWhenSomethingChanges() {
        val load = Load(HistoryPaginationPhase.LOADING_REMOTE)
        assertEquals(300L, load.nextChangeAt(0))
        assertEquals(2_000L, load.nextChangeAt(300))
        assertEquals(10_000L, load.nextChangeAt(2_000))
        assertNull(load.nextChangeAt(10_000))
        assertNull(Load(HistoryPaginationPhase.IDLE).nextChangeAt(0))
    }

    @Test
    fun aLocalLoadCountsFromItsStartAndGoesOnAsARemoteOne() {
        val load = Load(HistoryPaginationPhase.LOADING_LOCAL_DELAYED, startedAt = -150)
        assertEquals(EarlierMessagesStatus.RING, load.at(150))
        load.turnsInto(HistoryPaginationPhase.LOADING_REMOTE, at = 1_000)
        assertEquals(EarlierMessagesStatus.RING, load.at(1_800))
        assertEquals(EarlierMessagesStatus.GETTING, load.at(1_850))
    }

    @Test
    fun aQuickLoadShowsNoRing() {
        val load = Load(HistoryPaginationPhase.LOADING_REMOTE)
        load.turnsInto(HistoryPaginationPhase.IDLE, at = 250)
        listOf(250L, 400L, 900L).forEach { assertEquals(EarlierMessagesStatus.NOTHING, load.at(it)) }
        assertNull(load.nextChangeAt(250))
    }

    @Test
    fun aRingThatShowsStaysHalfASecond() {
        listOf(
            HistoryPaginationPhase.IDLE to EarlierMessagesStatus.MORE,
            HistoryPaginationPhase.RETRYABLE_ERROR to EarlierMessagesStatus.FAILED,
            HistoryPaginationPhase.OFFLINE_CACHED_ONLY to EarlierMessagesStatus.OFFLINE,
            HistoryPaginationPhase.EXHAUSTED_EARLIEST to EarlierMessagesStatus.BEGINNING,
        ).forEach { (phase, then) ->
            val load = Load(HistoryPaginationPhase.LOADING_REMOTE, offersMore = true)
            load.turnsInto(phase, at = 350)
            assertEquals(EarlierMessagesStatus.RING, load.at(350))
            assertEquals(EarlierMessagesStatus.RING, load.at(799))
            assertEquals(800L, load.nextChangeAt(350))
            assertEquals(then, load.at(800))
        }
    }

    @Test
    fun wordsLeaveAtOnce() {
        val load = Load(HistoryPaginationPhase.LOADING_REMOTE)
        load.turnsInto(HistoryPaginationPhase.RETRYABLE_ERROR, at = 2_050)
        assertEquals(EarlierMessagesStatus.FAILED, load.at(2_050))
        assertNull(load.nextChangeAt(2_050))
    }

    @Test
    fun theNextLoadTakesOverARingThatIsStillThere() {
        val load = Load(HistoryPaginationPhase.LOADING_REMOTE)
        load.turnsInto(HistoryPaginationPhase.IDLE, at = 400)
        load.turnsInto(HistoryPaginationPhase.LOADING_REMOTE, at = 600)
        listOf(600L, 850L, 2_200L).forEach { assertEquals(EarlierMessagesStatus.RING, load.at(it)) }
        assertEquals(EarlierMessagesStatus.GETTING, load.at(2_300))
    }

    @Test
    fun aRetryStartsFromTheBeginning() {
        val load = Load(HistoryPaginationPhase.RETRYABLE_ERROR)
        assertEquals(EarlierMessagesStatus.FAILED, load.at(0))
        load.turnsInto(HistoryPaginationPhase.LOADING_REMOTE, at = 5_000)
        assertEquals(EarlierMessagesStatus.NOTHING, load.at(5_200))
        assertEquals(EarlierMessagesStatus.RING, load.at(5_400))
    }

    @Test
    fun withoutMoreToGetTheIdlePlaceIsEmpty() {
        val load = Load(HistoryPaginationPhase.IDLE)
        assertEquals(EarlierMessagesStatus.NOTHING, load.at(0))
        load.offersMore = true
        assertEquals(EarlierMessagesStatus.MORE, load.at(0))
    }

    @Test
    fun aPhaseIsShownBeforeTheClockHasSeenIt() {
        val clock = EarlierMessagesClock()
        assertEquals(EarlierMessagesStatus.NOTHING, clock.status(HistoryPaginationPhase.LOADING_REMOTE, true, 9_000))
        assertEquals(EarlierMessagesStatus.FAILED, clock.status(HistoryPaginationPhase.RETRYABLE_ERROR, true, 9_000))
    }

    @Test
    fun whatItSays() {
        fun both(status: EarlierMessagesStatus) =
            listOf(AppLanguage.ENGLISH, AppLanguage.ZH_HANS).map { status.words("MacBook Pro", it) }
        assertEquals(listOf<String?>(null, null), both(EarlierMessagesStatus.NOTHING))
        assertEquals(listOf<String?>(null, null), both(EarlierMessagesStatus.RING))
        assertEquals(listOf<String?>("Getting earlier messages", "正在获取更早消息"), both(EarlierMessagesStatus.GETTING))
        assertEquals(listOf<String?>("Slow connection", "网络较慢"), both(EarlierMessagesStatus.SLOW))
        assertEquals(listOf<String?>("Earlier messages", "更早消息"), both(EarlierMessagesStatus.MORE))
        assertEquals(listOf<String?>("Couldn’t load earlier messages", "无法加载更早消息"), both(EarlierMessagesStatus.FAILED))
        assertEquals(
            listOf<String?>("Earlier messages aren’t on this phone", "更早的消息不在这部手机上"),
            both(EarlierMessagesStatus.OFFLINE),
        )
        assertEquals(listOf<String?>("Beginning", "最早的消息"), both(EarlierMessagesStatus.BEGINNING))
        assertEquals("Earlier messages aren’t on this phone", EarlierMessagesStatus.OFFLINE.words(" ", AppLanguage.ENGLISH))
    }

    @Test
    fun whatIsReadAloud() {
        val en = AppLanguage.ENGLISH
        assertNull(EarlierMessagesStatus.NOTHING.voice("", en))
        assertEquals("Getting earlier messages", EarlierMessagesStatus.RING.voice("", en))
        assertEquals("正在获取更早消息", EarlierMessagesStatus.RING.voice("", AppLanguage.ZH_HANS))
        assertEquals("Couldn’t load earlier messages, Retry", EarlierMessagesStatus.FAILED.voice("", en))
        assertEquals("无法加载更早消息，重试", EarlierMessagesStatus.FAILED.voice("", AppLanguage.ZH_HANS))
    }

    private companion object {
        const val START = 5_000L
    }
}
