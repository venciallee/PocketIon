package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AppLanguage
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
}
