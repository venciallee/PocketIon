package dev.antigravity.android

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.pairing.SettingsAndCustomizationsScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.EsddVerificationFixtures
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class SettingsUnpairedStateTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun unpairedCoordinator(): AntigravityCoreCoordinator = AntigravityCoreCoordinator(
        autoPreloadConversations = false,
        enableForegroundHeartbeatLoop = false,
    ).apply {
        isVerificationMode = false
    }

    private fun pairedOfflineCoordinator(): AntigravityCoreCoordinator = AntigravityCoreCoordinator(
        autoPreloadConversations = false,
        enableForegroundHeartbeatLoop = false,
    ).apply {
        val macHost = EsddVerificationFixtures.macHost.copy(version = "2.41.3")
        connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 42ms",
        )
        isVerificationMode = false
        connectionStore.markInstanceOffline(
            instanceUuid = macHost.instanceId,
            errorMessage = "MacBook Pro is offline",
        )
    }

    /** Reads the explicit alpha value from a node's graphicsLayer modifier, or null if un-dimmed. */
    private fun SemanticsNode.explicitAlpha(): Float? {
        val alphaRegex = Regex("""alpha=([0-9.]+)""")
        for (info in layoutInfo.getModifierInfo()) {
            val match = alphaRegex.find(info.modifier.toString()) ?: continue
            val value = match.groupValues[1].toFloatOrNull() ?: continue
            if (value < 1f) return value
        }
        return null
    }

    @Test
    fun unpairedSettingsRootDimsPermissionsAndVersionsWithNotConnectedCopy() {
        val coordinator = unpairedCoordinator()
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                SettingsAndCustomizationsScreen(
                    coordinator = coordinator,
                    onOpenPairing = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Permissions row: dimmed, clickable, shows "Not connected" instead of "Request Review"
        val permissionsRow = composeRule.onNodeWithTag("row-settings-permissions")
        permissionsRow.performScrollTo().assertIsDisplayed().assertHasClickAction()
        val permissionsAlpha = permissionsRow.fetchSemanticsNode().explicitAlpha()
        assertNotNull("Expected Permissions row to be dimmed when unpaired", permissionsAlpha)
        assertTrue("Expected alpha < 1f, got $permissionsAlpha", permissionsAlpha!! < 1f)
        composeRule.onAllNodesWithText("Request Review", useUnmergedTree = true).assertCountEquals(0)

        // Versions row: dimmed, clickable, shows "Not connected" without "Check versions" or "unknown"
        val versionsRow = composeRule.onNodeWithTag("row-settings-versions")
        versionsRow.performScrollTo().assertIsDisplayed().assertHasClickAction()
        val versionsAlpha = versionsRow.fetchSemanticsNode().explicitAlpha()
        assertNotNull("Expected Versions row to be dimmed when unpaired", versionsAlpha)
        assertTrue("Expected alpha < 1f, got $versionsAlpha", versionsAlpha!! < 1f)
        composeRule.onAllNodesWithText("Antigravity version unknown", useUnmergedTree = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("Check versions", useUnmergedTree = true).assertCountEquals(0)

        // Non-computer-dependent rows stay un-dimmed
        assertNull(
            "Appearance row should not be dimmed",
            composeRule.onNodeWithTag("row-settings-appearance").performScrollTo().fetchSemanticsNode().explicitAlpha(),
        )
        assertNull(
            "Mid-turn row should not be dimmed",
            composeRule.onNodeWithTag("row-settings-midturn").performScrollTo().fetchSemanticsNode().explicitAlpha(),
        )
        assertNull(
            "Computers row should not be dimmed",
            composeRule.onNodeWithTag("row-settings-hosts").performScrollTo().fetchSemanticsNode().explicitAlpha(),
        )
        assertNull(
            "About row should not be dimmed",
            composeRule.onNodeWithTag("row-settings-about").performScrollTo().fetchSemanticsNode().explicitAlpha(),
        )
    }

    @Test
    fun tappingPermissionsWhenUnpairedShowsStateCardAndTriggersScanQr() {
        val coordinator = unpairedCoordinator()
        var scanQrClicks = 0
        composeRule.setContent {
            AntigravityTheme(darkTheme = false) {
                SettingsAndCustomizationsScreen(
                    coordinator = coordinator,
                    onOpenPairing = {},
                    onScanNewQr = { scanQrClicks += 1 },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("row-settings-permissions").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings-subpage-permissions").assertIsDisplayed()
        composeRule.onNodeWithTag("settings-permissions-unpaired-card").assertIsDisplayed()
        composeRule.onNodeWithText(UeWords.notConnected(AppLanguage.ENGLISH), useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText(UeWords.permissionsNeedPairing(AppLanguage.ENGLISH), useUnmergedTree = true).assertIsDisplayed()

        // Must NOT show fake synced caption, scope selector, or editable permission presets
        composeRule.onAllNodesWithText("Synced with", substring = true, useUnmergedTree = true).assertCountEquals(0)
        composeRule.onNodeWithTag("settings-permissions-scope-local").assertDoesNotExist()
        composeRule.onNodeWithTag("permission-preset-request_review").assertDoesNotExist()

        composeRule.onNodeWithTag("btn-permissions-scan-qr")
            .assertIsDisplayed()
            .assertTextEquals(UeWords.scanQrCode(AppLanguage.ENGLISH))
            .performClick()
        assertEquals(1, scanQrClicks)
    }

    @Test
    fun tappingVersionsWhenUnpairedOpensGuideSheetWithScanQrAndNoDiagnostics() {
        val coordinator = unpairedCoordinator()
        var scanQrClicks = 0
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                SettingsAndCustomizationsScreen(
                    coordinator = coordinator,
                    onOpenPairing = {},
                    onScanNewQr = { scanQrClicks += 1 },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("row-settings-versions").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sheet-desktop-version-compat").assertIsDisplayed()
        composeRule.onNodeWithText(UeWords.versionsNeedPairing(AppLanguage.ENGLISH), useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("PocketIon app", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Minimum Antigravity version", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onAllNodesWithText("Check again", useUnmergedTree = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("Copy diagnostics", useUnmergedTree = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("Check for Updates", substring = true, useUnmergedTree = true).assertCountEquals(0)
        composeRule.onNodeWithTag("btn-compat-sheet-copy-diagnostics").assertDoesNotExist()

        composeRule.onNodeWithTag("btn-sheet-action")
            .assertTextEquals(UeWords.scanQrCode(AppLanguage.ENGLISH))
            .performClick()
        composeRule.waitForIdle()
        assertEquals(1, scanQrClicks)
        composeRule.onNodeWithTag("sheet-desktop-version-compat").assertDoesNotExist()
    }

    @Test
    fun pairedOfflineSettingsKeepsExistingPermissionsAndVersionsBehavior() {
        val coordinator = pairedOfflineCoordinator()
        composeRule.setContent {
            AntigravityTheme(darkTheme = false) {
                SettingsAndCustomizationsScreen(
                    coordinator = coordinator,
                    onOpenPairing = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Root rows remain un-dimmed and show cached preset & host version
        val permissionsRow = composeRule.onNodeWithTag("row-settings-permissions").performScrollTo()
        assertNull("Paired-offline Permissions row should not be dimmed", permissionsRow.fetchSemanticsNode().explicitAlpha())
        composeRule.onNodeWithText("Request Review", useUnmergedTree = true).assertIsDisplayed()

        val versionsRow = composeRule.onNodeWithTag("row-settings-versions").performScrollTo()
        assertNull("Paired-offline Versions row should not be dimmed", versionsRow.fetchSemanticsNode().explicitAlpha())
        composeRule.onNodeWithText("Antigravity 2.41.3", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Compatible", useUnmergedTree = true).assertIsDisplayed()

        // Permissions subpage keeps paired-offline UX (offline subtitle + scope + preset rows, no unpaired state card)
        permissionsRow.performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings-permissions-unpaired-card").assertDoesNotExist()
        composeRule.onNodeWithText("MacBook Pro is offline · Connect to sync", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("settings-permissions-scope-local").assertIsDisplayed()
        composeRule.onNodeWithTag("permission-preset-request_review").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun demoModeSettingsKeepsInteractivePermissionsAndVersionsBehavior() {
        val coordinator = unpairedCoordinator()
        coordinator.enterInteractiveDemoMode()
        composeRule.setContent {
            AntigravityTheme(darkTheme = false) {
                SettingsAndCustomizationsScreen(
                    coordinator = coordinator,
                    onOpenPairing = {},
                )
            }
        }
        composeRule.waitForIdle()

        val permissionsRow = composeRule.onNodeWithTag("row-settings-permissions").performScrollTo()
        assertNull("Demo-mode Permissions row should not be dimmed", permissionsRow.fetchSemanticsNode().explicitAlpha())
        val versionsRow = composeRule.onNodeWithTag("row-settings-versions").performScrollTo()
        assertNull("Demo-mode Versions row should not be dimmed", versionsRow.fetchSemanticsNode().explicitAlpha())

        permissionsRow.performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings-permissions-unpaired-card").assertDoesNotExist()
        composeRule.onNodeWithTag("settings-permissions-scope-local").assertIsDisplayed()
        composeRule.onNodeWithTag("permission-preset-auto").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            coordinator.settingsStore.state.value.localPermissionPreset == AgentPermissionPreset.AUTO
        }
        assertEquals(AgentPermissionPreset.AUTO, coordinator.settingsStore.state.value.localPermissionPreset)
    }
}
