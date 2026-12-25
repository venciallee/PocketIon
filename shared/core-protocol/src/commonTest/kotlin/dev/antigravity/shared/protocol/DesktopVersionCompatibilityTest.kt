package dev.antigravity.shared.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopVersionCompatibilityTest {

    private val range = DesktopCompatibilityRange(
        minSupportedDesktopVersion = "2.34.0",
    )

    @Test
    fun compatibleAtOrAboveMinimumFloor() {
        val res = DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion = "v2.42.0",
            isHostOffline = false,
            range = range,
        )
        assertEquals(DesktopCompatibilityAction.Compatible, res.action)
        assertFalse(res.isBlocking)
        assertEquals(DesktopVersionSettingsStatus.COMPATIBLE, res.settingsStatus)
        assertFalse(DesktopVersionCompatibilityEvaluator.shouldPresent(res, emptySet()))
    }

    @Test
    fun offlineHostNeverShowsVersionPrompt() {
        val res = DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion = "2.20.0",
            isHostOffline = true,
            recentProtocolError = "UNIMPLEMENTED",
            range = range,
        )
        assertEquals(DesktopCompatibilityAction.Compatible, res.action)
        assertFalse(res.isBlocking)
    }

    @Test
    fun anOfflineHostKeepsTheTrueVersionStateInSettings() {
        fun offline(version: String?) = DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion = version,
            isHostOffline = true,
            range = range,
        )

        val newer = offline("2.43.1-v2")
        assertEquals("2.43.1", newer.serverVersion)
        assertEquals(DesktopVersionSettingsStatus.COMPATIBLE, newer.settingsStatus)
        assertEquals(DesktopVersionSettingsStatus.UPDATE_PC, offline("2.20.0").settingsStatus)
        assertEquals(DesktopVersionSettingsStatus.COMPATIBLE, offline("2.42.0").settingsStatus)
        assertEquals(DesktopVersionSettingsStatus.CHECK_VERSIONS, offline(null).settingsStatus)
        assertFalse(DesktopVersionCompatibilityEvaluator.shouldPresent(newer, emptySet()))
    }

    @Test
    fun aBuildSuffixDoesNotMakeAVersionOlder() {
        val res = DesktopVersionCompatibilityEvaluator.evaluate(serverVersion = "2.34.0-v2", range = range)
        assertEquals(DesktopVersionSettingsStatus.COMPATIBLE, res.settingsStatus)
    }

    @Test
    fun pcOlderThanMinIsNeverHardBlockingAndDismissibleWithoutError() {
        val res = DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion = "2.31.4",
            isHostOffline = false,
            range = range,
        )
        assertEquals(
            DesktopCompatibilityAction.RequireDesktopUpgrade("2.31.4", "2.34.0"),
            res.action,
        )
        assertFalse(res.isBlocking)
        assertEquals(DesktopVersionSettingsStatus.UPDATE_PC, res.settingsStatus)
        val key = res.dismissKey!!
        assertTrue(DesktopVersionCompatibilityEvaluator.shouldPresent(res, emptySet()))
        assertFalse(DesktopVersionCompatibilityEvaluator.shouldPresent(res, setOf(key)))
    }

    @Test
    fun newerDesktopReleasesAreCompatibleWithoutFalseUpdateAppWarning() {
        val res = DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion = "2.50.0",
            isHostOffline = false,
            recentProtocolError = null,
            hasAppUpdateAvailable = false,
            range = range,
        )
        assertEquals(DesktopCompatibilityAction.Compatible, res.action)
        assertFalse(res.isBlocking)
        assertEquals(DesktopVersionSettingsStatus.COMPATIBLE, res.settingsStatus)
        assertFalse(DesktopVersionCompatibilityEvaluator.shouldPresent(res, emptySet()))
    }

    @Test
    fun runtimeProtocolErrorWithoutAppUpdateSuggestsDiagnosticsNotFakeAppUpdate() {
        val res = DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion = "2.46.0",
            isHostOffline = false,
            recentProtocolError = "decode failed",
            hasAppUpdateAvailable = false,
            range = range,
        )
        assertEquals(
            DesktopCompatibilityAction.VerifyBothSides("2.46.0", "decode failed"),
            res.action,
        )
        assertEquals(DesktopVersionSettingsStatus.CHECK_VERSIONS, res.settingsStatus)
        assertFalse(res.isBlocking)
        assertTrue(DesktopVersionCompatibilityEvaluator.shouldPresent(res, emptySet()))
    }

    @Test
    fun runtimeProtocolErrorWithConfirmedAppUpdateRecommendsMobileUpgrade() {
        val res = DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion = "2.46.0",
            isHostOffline = false,
            recentProtocolError = "decode failed",
            hasAppUpdateAvailable = true,
            latestAppVersion = "0.2.0",
            range = range,
        )
        assertEquals(
            DesktopCompatibilityAction.RecommendMobileUpgrade(
                serverVersion = "2.46.0",
                latestAppVersion = "0.2.0",
                triggerError = "decode failed",
            ),
            res.action,
        )
        assertEquals(DesktopVersionSettingsStatus.UPDATE_APP, res.settingsStatus)
        assertFalse(res.isBlocking)
        assertTrue(DesktopVersionCompatibilityEvaluator.shouldPresent(res, emptySet()))
    }

    @Test
    fun handshakeAndRelayInstanceDoNotGuessDefaultServerVersion() {
        val handshake = BackendHandshakeResult(
            latencyMs = 12,
            workspaces = emptyList(),
            summaries = emptyList(),
        )
        assertEquals("", handshake.serverVersion)
        val relay = RelayInstanceInfo(
            uuid = "host-1",
            name = "MacBook Pro",
        )
        assertEquals("", relay.version)
    }
}
