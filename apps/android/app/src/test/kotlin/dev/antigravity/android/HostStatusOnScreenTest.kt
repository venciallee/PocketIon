package dev.antigravity.android

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.EsddVerificationFixtures
import dev.antigravity.shared.domain.HostShown
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a screen says about a computer follows what is shown of it, not every check behind it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class HostStatusOnScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val host = EsddVerificationFixtures.macHost
    private val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false, enableForegroundHeartbeatLoop = false)

    @Before
    fun connect() {
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = host,
            knownHosts = listOf(host),
            statusText = "Connected · MacBook Pro · 42ms",
            isCloudOnline = false,
        )
        coordinator.isVerificationMode = false
        coordinator.hostSyncHealthTracker.recordSummaryVerified(host.instanceId)
    }

    @After
    fun close() = runBlocking { coordinator.close() }

    private fun shownOfAll() = coordinator.hostStatuses.value["all"]?.state
    private fun has(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitForPill(state: String) = composeRule.waitUntil(5_000L) {
        composeRule.onAllNodes(hasTestTag("host-switcher-pill") and hasStateDescription(state)).fetchSemanticsNodes().isNotEmpty()
    }

    /** While a conversation runs, a check finds the computer behind for a moment every few seconds. */
    @Test
    fun theCapsuleStaysCalmWhileChecksFindTheComputerBehindForAMoment() {
        composeRule.setContent {
            AntigravityTheme(darkTheme = false) {
                AgentsHomeScreen(coordinator = coordinator, onOpenSidebar = {}, onOpenConversation = {})
            }
        }
        waitForPill("Online")

        val checks = AtomicInteger()
        val checking = Thread {
            repeat(CHECKS) {
                coordinator.hostSyncHealthTracker.recordSyncStarted(host.instanceId)
                Thread.sleep(700)
                coordinator.hostSyncHealthTracker.recordSummaryVerified(host.instanceId)
                checks.incrementAndGet()
                Thread.sleep(3_300)
            }
        }.apply { isDaemon = true }
        checking.start()

        val seen = mutableListOf<Pair<String?, Boolean>>()
        while (checking.isAlive) {
            composeRule.waitForIdle()
            val state = composeRule.onNodeWithTag("host-switcher-pill").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
            val now = state to (has("host-switcher-word") || has("host-switcher-halo") || has("host-switcher-loading-indicator"))
            if (seen.lastOrNull() != now) seen += now
            Thread.sleep(50)
        }
        assertEquals(CHECKS, checks.get())
        assertEquals("one state for all of the time, and nothing next to the name", listOf<Pair<String?, Boolean>>("Online" to false), seen.toList())
    }

    @Test
    fun settingsSaysNothingOfALostNetworkBeforeTheCapsuleDoes() {
        composeRule.setContent { AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = null) }
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.onNodeWithTag("drawer-settings").performClick()
        composeRule.waitUntil(5_000L) { shownOfAll() == HostShown.ONLINE }

        // Nothing is shown anew while the app counts as away, so the wait before "Offline" lasts as long as needed here.
        coordinator.setAppForeground(false)
        coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
        composeRule.waitForIdle()
        assertFalse(coordinator.connectionState.value.isDeviceNetworkReachable)
        assertEquals(HostShown.ONLINE, shownOfAll())
        assertFalse("a loss that may be over in a moment needs no banner", has("banner-settings-connection-alert"))

        coordinator.setAppForeground(true)
        composeRule.waitUntil(5_000L) { shownOfAll() == HostShown.OFFLINE }
        composeRule.waitUntil(5_000L) { has("banner-settings-connection-alert") }
        composeRule.onNodeWithTag("banner-settings-connection-alert").assertIsDisplayed()
    }

    private companion object {
        const val CHECKS = 4
    }
}
