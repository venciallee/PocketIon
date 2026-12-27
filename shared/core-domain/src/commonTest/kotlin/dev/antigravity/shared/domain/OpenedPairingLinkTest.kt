package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.PairingScan
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.protocol.ConnectionErrorWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** A pairing link from another app. No page of ours asked for it, so its failure has to be said by the app itself. */
class OpenedPairingLinkTest {
    /** No request goes out for it: the address in it can't be a computer. */
    private val noUse = "pocketion://pair?url=ftp://192.0.2.7&csrf=made-up"

    @Test
    fun besideAPairedComputerAToastSaysWhatThePairingPageWouldSay() = runTest {
        val app = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        app.actionFeedbackAutoDismissEnabled = false
        withContext(Dispatchers.Default) { app.openPairingLink(noUse) }
        val said = assertNotNull(app.currentActionFeedback.value)
        assertEquals(ActionFeedbackTone.ERROR, said.tone)
        assertEquals(PairingScan.Notice.FOREIGN_CODE.text(AppLanguage.ENGLISH), said.textEn)
        assertEquals(PairingScan.Notice.FOREIGN_CODE.text(AppLanguage.ZH_HANS), said.textZh)
        assertNull(said.action, "the same link again changes nothing")
    }

    @Test
    fun withoutAComputerThePairingPageItselfSaysIt() = runTest {
        val app = AntigravityCoreCoordinator(
            secretStore = InMemorySecretStore(),
            projectionStorage = InMemoryProjectionStorage(),
            enableForegroundHeartbeatLoop = false,
        )
        withContext(Dispatchers.Default) { app.openPairingLink(noUse) }
        val connection = app.connectionState.value
        assertEquals(
            PairingScan.Notice.FOREIGN_CODE.text(AppLanguage.ENGLISH),
            ConnectionErrorWords.pairing(connection.errorText, null, connection.isDeviceNetworkReachable, AppLanguage.ENGLISH),
        )
        assertNull(app.currentActionFeedback.value, "said once, not twice")
    }
}
