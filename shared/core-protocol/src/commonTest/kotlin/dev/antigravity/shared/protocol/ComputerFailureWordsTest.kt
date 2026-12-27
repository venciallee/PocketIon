package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AppNotes
import dev.antigravity.shared.model.UeWords
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Swift twin: `PocketIonComputerFailureWordsTests.swift`. */
class ComputerFailureWordsTest {
    private fun en(error: Throwable, computer: String? = "MacBook Pro", isCloudRelay: Boolean = false) =
        ComputerFailureWords.sentence(error, computer, AppLanguage.ENGLISH, isCloudRelay)

    private fun zh(error: Throwable, computer: String? = "MacBook Pro") =
        ComputerFailureWords.sentence(error, computer, AppLanguage.ZH_HANS)

    @Test
    fun aRefusalIsAlwaysCalledOne() {
        val expired = AntigravityRpcError.Unauthorized()
        assertEquals("Your Google sign-in has expired. Sign in again, then retry.", en(expired, isCloudRelay = true))
        assertEquals("MacBook Pro refused this device. Check the pairing token or pair again.", en(expired))
        assertEquals("你的电脑拒绝了这台设备。请检查配对令牌或重新配对。", zh(expired, computer = null))
        assertEquals("MacBook Pro refused access", en(AntigravityRpcError.HttpError(403, "forbidden")))
        assertEquals("MacBook Pro 拒绝了访问", zh(AntigravityRpcError.HttpError(401, "")))
        assertEquals("MacBook Pro refused this action", en(AntigravityRpcError.InteractionRejected(" ")))
    }

    @Test
    fun saysThatTheComputerIsOfflineOrDidntAnswer() {
        assertEquals("MacBook Pro is offline", en(AntigravityRpcError.HttpError(503, "Selected Antigravity Desktop host is offline")))
        assertEquals("MacBook Pro 已离线", zh(AntigravityRpcError.HttpError(400, """[9,"instance not registered"]""")))
        assertEquals("MacBook Pro didn’t answer.", en(AntigravityRpcError.HttpError(504, "deadline exceeded")))
        assertEquals("Your computer answered with an error.", en(AntigravityRpcError.HttpError(500, ""), computer = "Desktop"))
        assertEquals("你的电脑返回了错误。", zh(AntigravityRpcError.HttpError(502, "<html>Bad gateway</html>"), computer = null))
        assertEquals("MacBook Pro didn’t answer.", en(IllegalStateException("Connection reset by peer")))
        assertEquals("暂时无法连接 MacBook Pro", zh(AntigravityRpcError.InvalidEndpoint("x")))
        assertEquals("暂时无法连接你的电脑", zh(AntigravityRpcError.InvalidEndpoint("x"), computer = null))
    }

    @Test
    fun passesOnWhatTheComputerSaidWithoutTheCode() {
        assertEquals("Sidecar is disabled", en(AntigravityRpcError.InteractionRejected("Sidecar is disabled")))
        assertEquals(UeWords.requestChanged(AppLanguage.ENGLISH), en(AntigravityRpcError.InteractionRejected(AppNotes.REQUEST_CHANGED)))
        assertEquals("disk is full", en(AntigravityRpcError.HttpError(500, """{"message":"disk is full"}""")))
        assertEquals("Plan is empty", en(IllegalStateException("Plan is empty")))
        assertNull(ComputerFailureWords.computersOwnWords(AntigravityRpcError.HttpError(502, "<html>Bad gateway</html>")))
        assertNull(ComputerFailureWords.computersOwnWords(AntigravityRpcError.HttpError(500, """[2,"Unknown Error."]""")))
        assertNull(ComputerFailureWords.computersOwnWords(AntigravityRpcError.Unauthorized("HTTP 403 [GetTurnDiff]")))
        assertNull(ComputerFailureWords.computersOwnWords(AntigravityRpcError.Unauthorized("HTTP 401 [GetTurnDiff]: ")))
        assertNull(ComputerFailureWords.computersOwnWords(AntigravityRpcError.Unauthorized("ProxyCommand/GetTurnDiff: unauthorized")))
        assertEquals(
            "The token was revoked",
            ComputerFailureWords.computersOwnWords(
                AntigravityRpcError.Unauthorized("""HTTP 401 [ListPlugins u=0 key=none ck=-]: [16,"The token was revoked"]"""),
            ),
        )
    }

    @Test
    fun leavesOutTheNameOfTheErrorAndRawJson() {
        assertEquals("disk is full", en(AntigravityRpcError.HttpError(500, """{"code":"internal","message":"disk is full"}""")))
        assertEquals("disk is full", en(AntigravityRpcError.HttpError(500, """[13,"internal: disk is full"]""")))
        assertEquals("[Errno 28] No space left", en(AntigravityRpcError.HttpError(500, "[Errno 28] No space left")))
        assertEquals("MacBook Pro answered with an error.", en(AntigravityRpcError.HttpError(500, """{"code":"internal"}""")))
        assertNull(ComputerFailureWords.computersOwnWords(AntigravityRpcError.HttpError(500, """{"code":"internal"}""")))
        assertNull(ComputerFailureWords.computersOwnWords(AntigravityRpcError.HttpError(500, "[13]")))
    }

    @Test
    fun neverPassesOnWhatTheAppWroteForItself() {
        val circuitOpen = AntigravityRpcError.HttpError(503, "CIRCUIT_OPEN: GetTurnDiff retry in 4s")
        assertNull(ComputerFailureWords.computersOwnWords(circuitOpen))
        assertEquals("MacBook Pro can’t be reached right now", en(circuitOpen))
        assertEquals("暂时无法连接 MacBook Pro", zh(circuitOpen))
        listOf(
            AntigravityRpcError.HttpError(408, "ListInstances timed out"),
            AntigravityRpcError.HttpError(503, "Deferred non-critical metadata RPC (GetUserStatus) during weak-network recovery"),
            AntigravityRpcError.HttpError(503, "Host not connected."),
            AntigravityRpcError.HttpError(503, "No active backend connection"),
        ).forEach { assertEquals("MacBook Pro can’t be reached right now", en(it), it.body) }
        assertEquals("MacBook Pro didn’t answer.", en(AntigravityRpcError.HttpError(504, "Client timeout: GetTurnDiff")))
    }

    @Test
    fun saysWhenThePhoneHasNoConnectionAndWhenAnActionMayHaveWorked() {
        val silent = AntigravityRpcError.PHONE_PATH_SILENT_MARKER
        val notSent = AntigravityRpcError.HttpError(504, "Not sent: ProxyCommand/RunTrigger $silent")
        val lost = AntigravityRpcError.HttpError(504, "ProxyCommand/RunTrigger $silent")
        assertEquals("This phone has no working connection. Check your network, then retry.", en(notSent))
        assertEquals("手机目前没有可用的网络连接。请检查网络，然后重试。", zh(notSent))
        assertEquals("The connection was lost before an answer arrived. Check whether it worked, then retry.", en(lost))
        assertEquals("连接在收到回应前断开。请先确认是否已生效，再重试。", zh(lost))
    }

    @Test
    fun namesTheActionThatFailedUnlessItMayHaveWorked() {
        fun couldnt(error: Throwable, language: AppLanguage = AppLanguage.ENGLISH) =
            ComputerFailureWords.couldnt(language.t("run the automation", "运行自动化"), error, "MacBook Pro", language)
        val silent = AntigravityRpcError.HttpError(504, "deadline exceeded")
        assertEquals("Couldn’t run the automation · MacBook Pro didn’t answer.", couldnt(silent))
        assertEquals("无法运行自动化 · MacBook Pro 没有回应。", couldnt(silent, AppLanguage.ZH_HANS))
        assertEquals(
            "The connection was lost before an answer arrived. Check whether it worked, then retry.",
            couldnt(AntigravityRpcError.HttpError(504, "ProxyCommand/RunTrigger ${AntigravityRpcError.PHONE_PATH_SILENT_MARKER}")),
        )
    }

    @Test
    fun saysWhenAnApprovalMovedOnAndGoesByTheGoogleSignInInCloud() {
        assertEquals(
            "This approval has changed. Refresh the conversation, then retry.",
            ComputerFailureWords.sentence(
                AntigravityRpcError.HttpError(409, "Approval owner changed before the answer was sent"), "MacBook Pro", AppLanguage.ENGLISH,
            ),
        )
        assertEquals(
            UeWords.googleSignInExpired(AppLanguage.ENGLISH),
            ComputerFailureWords.sentence(AntigravityRpcError.Unauthorized(), "Cloud", AppLanguage.ENGLISH),
        )
    }
}
