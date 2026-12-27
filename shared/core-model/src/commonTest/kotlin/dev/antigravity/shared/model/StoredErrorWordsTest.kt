package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Swift twin: `PocketIonStoredErrorWordsTests`. */
class StoredErrorWordsTest {
    private val en = AppLanguage.ENGLISH
    private val zh = AppLanguage.ZH_HANS

    private fun why(note: String?, language: AppLanguage = en, computer: String? = "MacBook Pro", isCloudRelay: Boolean = false) =
        StoredErrorWords.why(note, computer, language, isCloudRelay)

    private fun line(note: String?, language: AppLanguage = en, computer: String? = "MacBook Pro") =
        StoredErrorWords.line(note, computer, language)

    @Test
    fun aReasonNamesTheComputer() {
        assertEquals("MacBook Pro is offline", why("Host is offline"))
        assertEquals("MacBook Pro 已离线", why("Host is offline", zh))
        assertEquals("MacBook Pro is offline", why("HTTP 503: Selected Antigravity Desktop host is offline"))
        assertEquals("你的电脑已离线", why("Antigravity Desktop is offline or disconnected. Ensure it is open.", zh, computer = null))
        assertEquals("MacBook Pro is offline", why("Host offline (failed after 5 retries)"))
        // The note knows which computer was asked.
        assertEquals("dev-mac is offline", why("dev-mac is offline"))
        assertEquals("MacBook Pro didn’t answer", why("Request timed out (504). Check whether it arrived before retrying."))
        assertEquals("MacBook Pro 没有回应", why("HTTP 504", zh))
        assertEquals("dev-mac is offline", why("dev-mac is offline. Your decision was not sent."))
        assertEquals("dev-mac 已离线", why("dev-mac is currently offline.", zh))
        assertEquals("你的电脑已离线", why("Your computer is offline. Your decision was not sent.", zh, computer = null))
        assertEquals(
            "MacBook Pro is offline",
            why("All paired Antigravity Desktop hosts are currently offline and this conversation has not been cached on this device yet."),
        )
    }

    @Test
    fun aRefusalStaysARefusal() {
        for (code in listOf(401, 403)) {
            assertEquals("MacBook Pro refused access", why("HTTP $code"))
            assertEquals("MacBook Pro 拒绝了访问", why("HTTP $code: forbidden", zh))
            assertEquals(UeWords.googleSignInExpired(en), why("HTTP $code", computer = "Cloud"))
        }
        assertEquals("MacBook Pro refused access", why("Unauthorized (401/403)"))
        assertEquals(UeWords.googleSignInExpired(en), why("Antigravity Cloud denied access (403) while loading: no", computer = "Cloud"))
    }

    @Test
    fun overTheRelayItIsTheGoogleSignInThatRanOut() {
        for (language in AppLanguage.entries) for (note in listOf("HTTP 401", "HTTP 401: Unauthorized", "Unauthorized (401/403)")) {
            assertEquals(UeWords.googleSignInExpired(language), why(note, language, isCloudRelay = true), note)
        }
        assertEquals(
            "Couldn’t answer the request · ${UeWords.googleSignInExpired(en)}",
            StoredErrorWords.line("Approval failed: HTTP 401", "MacBook Pro", en, isCloudRelay = true),
        )
    }

    @Test
    fun everyNoteOfTheAppIsSaidInTheWordsOfTheScreen() {
        for (note in AppNotes.all) for (language in AppLanguage.entries) {
            for (whole in listOf(note, "Approval failed: $note", "Failed to send message. $note")) {
                val said = line(whole, language)
                assertFalse(said.isEmpty() || note in said, "$whole -> $said")
                listOf("host", "server", "verify", "pending").forEach { assertFalse(it in said, "$whole -> $said") }
            }
        }
        assertEquals("Couldn’t answer the request · It no longer waits for an answer", line("Approval failed: ${AppNotes.REQUEST_IS_OVER}"))
        assertEquals("无法回应这条请求 · 请求已变化，请查看后再决定。", line("Approval failed: ${AppNotes.REQUEST_CHANGED}", zh))
        assertEquals("Reconnect, then answer it", why("Cannot submit this approval. Reconnect or review it on Desktop."))
        assertEquals("正在确认是否已送达，然后再重新发送", why("${AppNotes.CHECKING_ARRIVAL} on server before retrying", zh))
        assertEquals("It no longer waits for an answer", why("Step 12 not found in 11111111-2222-4333-8444-555555555555"))
        assertNull(why(AppNotes.NOT_COMPLETED))
    }

    @Test
    fun theLineIsNeverEmptyWhenSomethingFailed() {
        for (note in listOf("Unknown error", "Forbidden", AppNotes.NOT_COMPLETED, AppNotes.STEPS_NOT_LOADED)) {
            assertEquals("Couldn’t load the messages", line(note), note)
        }
        assertEquals("无法加载消息", line("Could not load conversation from Antigravity Cloud (HTTP 500). Tap Retry to reload.", zh))
        assertEquals("", line(" "))
    }

    @Test
    fun noCodeAndNoHostReachesTheScreen() {
        val notes = listOf(
            "HTTP 500", "HTTP 500: Unknown error", "HTTP 404: This conversation was not found on this host (session not found).",
            "This conversation was not found on this host. Tap Retry or start a new chat.", "HTTP 409: The approval changed. Review the current request on Desktop.",
            "HTTP 409: Approval host changed", "Could not verify the pending command (host timed out). Tap Allow to retry.", "This approval was already resolved on Desktop.",
        )
        for (note in notes) for (language in AppLanguage.entries) {
            val said = why(note, language).orEmpty()
            listOf("HTTP", "host", "Desktop", "session", "chat").forEach { assertFalse(it in said, "$note -> $said") }
            assertFalse(said.isEmpty(), note)
        }
        assertEquals("MacBook Pro 上已经没有这个对话", why(notes[2], zh))
        assertEquals("Already answered on MacBook Pro", why(notes.last()))
    }

    @Test
    fun whatTheComputerWroteStays() {
        assertEquals("disk is full", why("HTTP 500: disk is full"))
        assertEquals("disk is full", why("disk is full", zh))
        // Only the app's own notes about a computer are put into words again.
        val database = "The database is offline, run the migration first"
        for (language in AppLanguage.entries) assertEquals(database, why("HTTP 500: $database", language))
        // A sentence that is made for the screen already.
        assertEquals("Couldn’t fork the conversation · MacBook Pro is offline", line("Couldn’t fork the conversation · MacBook Pro is offline"))
        assertNull(why(null))
        assertNull(why("Message dispatch failed"))
        assertNull(why("Could not approve pending action"))
    }

    @Test
    fun theLineSaysWhatDidntWork() {
        assertEquals("Couldn’t send · No internet connection", line("Failed to send message: No internet connection"))
        assertEquals("无法发送 · 无网络连接", line("Failed to send message: No internet connection", zh))
        assertEquals("Couldn’t send", line("Failed to send message."))
        assertEquals("Couldn’t answer the request · disk is full", line("Approval failed: disk is full"))
        assertEquals("无法回应这条请求 · MacBook Pro 没有回应", line("Approval failed: HTTP 504", zh))
        // The request itself keeps its line when nobody knows a reason.
        assertEquals("Couldn’t answer the request", StoredErrorWords.unanswered("Could not approve pending action", "MacBook Pro", en))
        assertEquals("无法回应这条请求 · MacBook Pro 已离线", StoredErrorWords.unanswered("Host is offline", "MacBook Pro", zh))
        assertEquals("Couldn’t load the messages", line("Could not load trajectory steps. Tap retry to reload."))
        assertEquals("无法加载消息", line("Could not load trajectory steps. Tap Retry to reload.", zh))
    }

    @Test
    fun onlyThatTheComputerIsAwayIsSaidOnce() {
        listOf("Could not load trajectory steps. Tap Retry to reload.", "MacBook Pro is offline").forEach {
            assertTrue(StoredErrorWords.saysOnlyThatTheComputerIsAway(it), it)
        }
        listOf(
            null, "", "HTTP 401: Unauthorized", "disk is full",
            "Approval failed: MacBook Pro is offline",
            "Failed to send message: MacBook Pro is offline",
            "MacBook Pro is offline. Your decision was not sent.",
        ).forEach { assertFalse(StoredErrorWords.saysOnlyThatTheComputerIsAway(it), it) }
    }
}
