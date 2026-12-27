package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.PairingScan
import dev.antigravity.shared.model.UeWords
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConnectionErrorWordsTest {
    private val en = AppLanguage.ENGLISH
    private val zh = AppLanguage.ZH_HANS

    private fun pairing(note: String?, language: AppLanguage = en, computer: String? = "MacBook Pro", isOnline: Boolean = true) =
        ConnectionErrorWords.pairing(note, computer, isOnline, language)

    private fun reason(note: String?, language: AppLanguage = en) = ConnectionErrorWords.reason(
        note = note,
        isDeviceNetworkReachable = true,
        requiresCloudSignIn = false,
        language = language,
    )

    @Test
    fun aFailedPairingSaysWhichComputerAndWhy() {
        val cases = mapOf(
            "Failed to connect to /192.0.2.7:9222: Connection refused" to UeWords.pairingNoAnswer(en),
            "Request timed out (504). Tap Retry to try again." to UeWords.pairingNoAnswer(en),
            "Authentication rejected (401/403). Please re-authenticate." to UeWords.pairingRefused(en),
            "HTTP 400: instance not registered" to UeWords.pairingOffline(en),
            "HTTP 503: No reachable Antigravity Desktop instances online" to UeWords.pairingOffline(en),
            "HTTP 503: upstream connect error" to UeWords.relayUnavailable(en),
        )
        for ((note, why) in cases) assertEquals("Couldn’t connect to MacBook Pro · $why", pairing(note), note)
        assertEquals("无法连接 MacBook Pro · 它没有回应。请确认已开启 Remote Control，然后重试。", pairing("Connect timeout", zh))
        assertEquals("无法连接你的电脑 · 无网络连接", pairing("Connect timeout", zh, computer = "Desktop", isOnline = false))
        assertEquals("Couldn’t connect to your computer", pairing("Something else", computer = null))
    }

    @Test
    fun nobodySpeaksOfARetryThatIsNotUnderWay() {
        val notes = listOf("Connection refused", "HTTP 503", "HTTP 500: boom", "Connection failed", "")
        for (note in notes) for (language in AppLanguage.entries) {
            val said = pairing(note, language)
            listOf("interrupted", "正在自动重试", "等待网络恢复", "HTTP", "50").forEach { assertFalse(it in said, "$note -> $said") }
        }
    }

    @Test
    fun aMissingSignInIsNoFailureOfTheComputer() {
        val note = "Google Sign-In required to pair via Cloud Relay."
        assertTrue(ConnectionErrorWords.isSignInMissing(note))
        assertFalse(ConnectionErrorWords.isSignInMissing("Google session unauthorized: please sign in again."))
        assertEquals("Sign in to Google to connect", pairing(note))
        assertEquals("登录 Google 后才能连接", pairing(note, zh))
    }

    @Test
    fun aForeignCodeIsCalledOneAndItsLinkStaysOffTheScreen() {
        for (note in listOf("Invalid endpoint URL: ftp://example.org/x", "Invalid Remote Control link: hello", "Invalid endpoint: hello")) {
            for (language in AppLanguage.entries) {
                val foreign = PairingScan.Notice.FOREIGN_CODE.text(language)
                assertEquals(foreign, pairing(note, language))
                assertEquals(foreign, reason(note, language))
            }
        }
    }

    @Test
    fun aPairedComputerKeepsItsReason() {
        assertEquals("Couldn’t refresh Cloud", reason("Antigravity Cloud state sync failed after retrying. Pull to refresh to retry."))
        assertEquals("无法刷新云端", reason("Cloud state sync failed", zh))
        assertEquals("Computer offline or Remote Control off", reason("instance not registered"))
    }
}
