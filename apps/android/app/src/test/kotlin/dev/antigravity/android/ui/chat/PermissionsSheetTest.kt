package dev.antigravity.android.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.antigravity.android.HapticsSpy
import dev.antigravity.android.core.ui.haptics.LocalAntigravityHaptics
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.automations.AutomationLiveHost
import dev.antigravity.android.ui.pairing.SettingsAndCustomizationsScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import io.ktor.http.HttpStatusCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Permissions: a tap is the choice. What couldn't be saved is taken back and said. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class PermissionsSheetTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var dismissed = 0
    private val haptics = HapticsSpy()

    private fun show(content: @Composable () -> Unit) {
        composeRule.setContent {
            CompositionLocalProvider(LocalAntigravityHaptics provides haptics) {
                AntigravityTheme(darkTheme = true, content = content)
            }
        }
        composeRule.waitForIdle()
    }

    private fun open(coordinator: AntigravityCoreCoordinator, isRemote: Boolean = false) = show {
        PermissionsPresetOverlayScreen(
            coordinator = coordinator,
            onDismiss = { dismissed += 1 },
            isGlobalSettings = true,
            isRemote = isRemote,
            showHomeBackdrop = false,
        )
    }

    private fun assertFelt(vararg expected: String) {
        composeRule.waitForIdle()
        assertEquals(expected.toList(), haptics.felt)
    }

    private fun retry() = composeRule.onNodeWithTag("btn-sheet-last-row-retry", useUnmergedTree = true).performClick()

    private fun AntigravityCoreCoordinator.preset() = settingsStore.state.value.permissionPresetFor(isRemote = false)

    private fun waitForError() = composeRule.waitUntil("nothing says that it failed", WAIT_MS) {
        runCatching { composeRule.onNodeWithTag("permissions-sheet-sync-error").fetchSemanticsNode() }.isSuccess
    }

    @Test
    fun `a tap applies at once and closes, without Done`() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        open(coordinator)
        composeRule.onNodeWithText("Done").assertDoesNotExist()
        val other = listOf(AgentPermissionPreset.TURBO, AgentPermissionPreset.REQUEST_REVIEW).first { it != coordinator.preset() }
        composeRule.onNodeWithTag("preset-option-${other.name.lowercase()}").performClick()
        composeRule.waitUntil("it stays open", WAIT_MS) { dismissed == 1 }
        assertEquals(other, coordinator.preset())
    }

    @Test
    fun `without the computer the old choice stays and the sheet says why`() = withHost { host ->
        host.coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
        assertRefused(host)
        composeRule.onNodeWithText("Your computer is offline. Connect it to change the permissions.").assertIsDisplayed()
        assertFelt("changed")
    }

    @Test
    fun `with Turbo the note says what it skips`() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.settingsStore.selectPermissionPreset(AgentPermissionPreset.TURBO)
        open(coordinator)
        composeRule.onNodeWithText("Permissions").assertIsDisplayed()
        composeRule.onNodeWithText("Turbo skips command confirmations everywhere on this computer.").assertIsDisplayed()
        composeRule.onNodeWithText("Default for new conversations.", substring = true).assertDoesNotExist()
    }

    @Test
    fun `Cloud has a title of its own`() {
        open(AntigravityCoreCoordinator.createEsddVerificationCoordinator(), isRemote = true)
        composeRule.onNodeWithText("Cloud permissions").assertIsDisplayed()
        composeRule.onNodeWithText("Cloud conversations", substring = true).assertIsDisplayed()
    }

    @Test
    fun `what the computer refuses is taken back, and Retry saves it`() = withHost { host ->
        host.failsWith = HttpStatusCode.InternalServerError
        val other = assertRefused(host)
        composeRule.onNodeWithText("Couldn’t save the permissions on the computer.").assertIsDisplayed()
        assertFelt("changed", "failed")
        retry()
        waitForError()
        assertFelt("changed", "failed")

        host.failsWith = null
        retry()
        composeRule.waitUntil("Retry didn't save it", WAIT_MS) { dismissed == 1 }
        assertEquals(other, host.coordinator.preset())
        assertFelt("changed", "failed")
    }

    @Test
    fun `what the computer refuses in Settings is felt once`() = withHost { host ->
        show { SettingsAndCustomizationsScreen(coordinator = host.coordinator, onOpenPairing = {}) }
        composeRule.onNodeWithTag("row-settings-permissions").performScrollTo().performClick()
        composeRule.waitForIdle()
        host.failsWith = HttpStatusCode.InternalServerError
        composeRule.onNodeWithTag("permission-preset-${anotherPreset(host).rawValue}").performScrollTo().performClick()
        composeRule.waitUntil("nobody feels that it failed", WAIT_MS) { "failed" in haptics.felt }
        assertFelt("changed", "failed")
    }

    private fun anotherPreset(host: AutomationLiveHost): AgentPermissionPreset =
        listOf(AgentPermissionPreset.TURBO, AgentPermissionPreset.REQUEST_REVIEW).first { it != host.coordinator.preset() }

    private fun assertRefused(host: AutomationLiveHost): AgentPermissionPreset {
        val before = host.coordinator.preset()
        val other = anotherPreset(host)
        assertNotEquals(before, other)
        open(host.coordinator)
        composeRule.onNodeWithTag("preset-option-${other.name.lowercase()}").performClick()
        waitForError()
        assertEquals(before, host.coordinator.preset())
        assertEquals("closed, as if it was saved", 0, dismissed)
        composeRule.onNodeWithTag("permissions-preset-popover").assertIsDisplayed()
        composeRule.onNodeWithTag("preset-option-${before.name.lowercase()}").assertIsSelected()
        return other
    }

    private fun withHost(then: (AutomationLiveHost) -> Unit) {
        val host = AutomationLiveHost(name = "MacBook Pro")
        try {
            then(host)
        } finally {
            host.close()
        }
    }

    private companion object {
        const val WAIT_MS = 20_000L
    }
}
