package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Swift twin: `OfflineHostRemovalTests.swift`. */
class HostRemovalFeedbackTest {
    private fun feedback(failure: HostRemovalFailure, hostName: String = "demo-pc") =
        ActionFeedback.failedHostRemoval(id = "1", hostName = hostName, failure = failure)

    @Test
    fun retryIsOfferedOnlyWhenTheSameRequestCanSucceed() {
        assertEquals("Try again", feedback(HostRemovalFailure.Unreachable).action?.labelEn)
        assertEquals("重试", feedback(HostRemovalFailure.ServerError(500)).action?.labelZh)
        assertNull(feedback(HostRemovalFailure.HostOnline).action)
        assertNull(feedback(HostRemovalFailure.HostInUse).action)
        assertNull(feedback(HostRemovalFailure.SignInExpired).action)
    }

    @Test
    fun messageNamesTheComputerAndTheReason() {
        assertEquals("Couldn't remove demo-pc · Couldn't reach Google", feedback(HostRemovalFailure.Unreachable).textEn)
        assertEquals("移除 demo-pc 失败 · 无法连接 Google", feedback(HostRemovalFailure.Unreachable).textZh)
        assertEquals(
            "Couldn't remove this computer · Google sign-in expired",
            feedback(HostRemovalFailure.SignInExpired, hostName = "").textEn,
        )
        assertEquals("移除这台电脑失败 · Google 登录已过期", feedback(HostRemovalFailure.SignInExpired, hostName = "").textZh)
    }
}
