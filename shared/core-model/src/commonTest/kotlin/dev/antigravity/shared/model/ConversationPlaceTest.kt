package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConversationPlaceTest {
    private val now = 1_773_135_000_000L
    private val hour = 3_600_000L

    private fun text(place: ConversationPlace, language: AppLanguage = AppLanguage.ENGLISH) = place.statusText(now, 0, language)

    @Test
    fun online() {
        val here = ConversationPlace(ConversationPlace.State.ONLINE, isCloud = false, lastSeenAtEpochMs = now - hour)
        assertEquals("Online · This computer", text(here))
        assertEquals("在线 · 这台电脑", text(here, AppLanguage.ZH_HANS))
        assertEquals("Online", text(here.copy(isCloud = true)))
        assertFalse(here.showsReconnect)
    }

    @Test
    fun offlineSaysWhenItWasLastSeen() {
        val away = ConversationPlace(ConversationPlace.State.OFFLINE, isCloud = false, lastSeenAtEpochMs = now - 2 * hour)
        assertEquals("Offline · Last seen 2h ago", text(away))
        assertEquals("离线 · 2 小时前在线", text(away, AppLanguage.ZH_HANS))
        assertEquals("Offline · Last seen 2 hours ago", away.statusText(now, 0, AppLanguage.ENGLISH, UeTime.Style.VOICE))
        assertEquals("Offline · Last seen yesterday", text(away.copy(lastSeenAtEpochMs = now - 30 * hour)))
        assertTrue(away.showsReconnect)
    }

    @Test
    fun offlineAloneWhenNobodyKnowsSinceWhen() {
        for (unknown in listOf(null, 0L, now + hour)) {
            val away = ConversationPlace(ConversationPlace.State.OFFLINE, isCloud = false, lastSeenAtEpochMs = unknown)
            assertEquals("Offline", text(away))
            assertEquals("离线", text(away, AppLanguage.ZH_HANS))
        }
    }

    @Test
    fun reconnecting() {
        val place = ConversationPlace(ConversationPlace.State.RECONNECTING, isCloud = false, lastSeenAtEpochMs = now - hour)
        assertEquals("Reconnecting", text(place))
        assertEquals("正在重连", text(place, AppLanguage.ZH_HANS))
        assertTrue(place.showsReconnect)
    }

    @Test
    fun lastSeenIsTheNewestTimeWeKnow() {
        assertEquals(now - hour, ConversationPlace.lastSeen(now, now - 2 * hour, now - hour, null, 0L, now + hour))
        assertNull(ConversationPlace.lastSeen(now, null, 0L))
    }

    @Test
    fun aLongBranchBreaksAndLosesNothing() {
        val branch = "feature/payments-ledger-rate-limiter-with-token-bucket-retry"
        assertEquals(60, branch.length)
        val shown = ConversationPlace.breakable(branch)
        assertEquals(branch, shown.replace("\u200B", ""))
        assertTrue(shown.startsWith("feature/\u200Bpayments-\u200Bledger-\u200B"))
        assertFalse(shown.endsWith("\u200B"))
    }

    @Test
    fun breaksOnlyWhereSomethingFollows() {
        assertEquals("a//\u200Bb", ConversationPlace.breakable("a//b"))
        assertEquals("src/", ConversationPlace.breakable("src/"))
        assertEquals("~\\\u200Bcode\\\u200Bledger", ConversationPlace.breakable("~\\code\\ledger"))
        assertEquals("a- b", ConversationPlace.breakable("a- b"))
        assertEquals("a/\u200Bb", ConversationPlace.breakable("a/\u200Bb"))
        assertEquals("main", ConversationPlace.breakable("main"))
        assertEquals("", ConversationPlace.breakable(""))
    }
}
