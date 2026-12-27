package dev.antigravity.android.ui.pairing

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import dev.antigravity.android.AppGraph
import dev.antigravity.android.MainActivity
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.InMemoryProjectionStorage
import dev.antigravity.shared.platform.InMemorySecretStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The app is opened by a pairing link of another app. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-w412dp-h915dp-xhdpi")
class PairingLinkDialogUiTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val coordinator = AntigravityCoreCoordinator(
        secretStore = InMemorySecretStore(),
        projectionStorage = InMemoryProjectionStorage(),
        autoPreloadConversations = false,
        enableForegroundHeartbeatLoop = false,
        enablePostConnectHydration = false,
    )

    private fun useCoordinator(value: AntigravityCoreCoordinator?) {
        // The app of the test makes its own in the background: if that ended after ours is in, it would take ours out again.
        if (value != null) AppGraph.coordinator(context)
        AppGraph::class.java.getDeclaredField("coordinatorInstance").apply { isAccessible = true }.set(AppGraph, value)
    }

    @After
    fun tearDown() {
        useCoordinator(null)
        runBlocking { coordinator.close() }
    }

    @Test
    fun itAsksWithTheRealAddressAndCancelLeavesEverythingAsItWas() {
        useCoordinator(coordinator)
        val before = coordinator.connectionState.value
        val link = Uri.parse("pocketion://pair?url=https%3A%2F%2F192.0.2.7%3A8443&csrf=made-up&name=MacBook%20Pro")
        val intent = Intent(Intent.ACTION_VIEW, link)
            .setClass(context, MainActivity::class.java)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            composeRule.waitUntil(10_000) { coordinator.pairingLinkQuestion.value != null }
            composeRule.onNodeWithText("Connect to 192.0.2.7:8443?").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-pairing-link-connect").assertIsDisplayed()
            assertFalse(coordinator.connectionState.value.isConnecting)

            composeRule.onNodeWithTag("btn-pairing-link-cancel").performClick()
            composeRule.waitForIdle()
            composeRule.onAllNodesWithTag("dialog-pairing-link").assertCountEquals(0)
            assertNull(coordinator.connectionState.value.activeHost)
            assertFalse(coordinator.connectionState.value.isConnecting)
            assertEquals(before.knownHosts, coordinator.connectionState.value.knownHosts)

            // The page is made again with the same intent, which has its answer.
            scenario.recreate()
            composeRule.waitForIdle()
            composeRule.onAllNodesWithTag("dialog-pairing-link").assertCountEquals(0)
        }
    }
}
