package dev.antigravity.android

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.DesktopCompatUpdateGuideSheet
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.protocol.DesktopCompatibilityAction
import dev.antigravity.shared.protocol.DesktopCompatibilityAssessment
import dev.antigravity.shared.protocol.DesktopCompatibilityRange
import dev.antigravity.shared.protocol.HostCapability
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class DesktopCompatUpdateGuideSheetTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val range = DesktopCompatibilityRange(
        minSupportedDesktopVersion = "2.34.0",
    )

    @Test
    fun compatibleStateOmitsCopyStepsAndDesktopUpgradeSteps() {
        var dismissCount = 0
        var retryCount = 0
        val assessment = DesktopCompatibilityAssessment(
            action = DesktopCompatibilityAction.Compatible,
            serverVersion = "2.41.3",
            range = range,
            dismissKey = null,
        )

        composeRule.setContent {
            AntigravityTheme(darkTheme = false) {
                DesktopCompatUpdateGuideSheet(
                    assessment = assessment,
                    hostName = "demo-mac",
                    appVersion = "0.1.0",
                    lang = AppLanguage.ZH_HANS,
                    onRetryCheck = { retryCount += 1 },
                    onDismiss = { dismissCount += 1 },
                )
            }
        }

        composeRule.onNodeWithTag("sheet-desktop-version-compat").assertIsDisplayed()
        composeRule.onNodeWithText("版本").assertIsDisplayed()
        composeRule.onNodeWithText("无需更新", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-sheet-action").assertIsDisplayed()
        composeRule.onAllNodesWithText("完成").assertCountEquals(0)

        // No redundant "Copy steps" action and no irrelevant desktop update steps when compatible.
        composeRule.onAllNodesWithText("复制步骤", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("Copy steps", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("检查更新", substring = true).assertCountEquals(0)

        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals(1, dismissCount)
        assertEquals(0, retryCount)
    }

    @Test
    fun updatePcStateShowsStepsAndCapabilitiesWithoutCopyButton() {
        var dismissCount = 0
        var retryCount = 0
        val assessment = DesktopCompatibilityAssessment(
            action = DesktopCompatibilityAction.RecommendDesktopUpgrade(
                serverVersion = "2.35.0",
                missingCapabilities = listOf(HostCapability.SIDE_QUESTION),
            ),
            serverVersion = "2.35.0",
            range = range,
            dismissKey = "pc-2.35.0",
        )

        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                DesktopCompatUpdateGuideSheet(
                    assessment = assessment,
                    hostName = "demo-mac",
                    appVersion = "0.1.0",
                    lang = AppLanguage.ENGLISH,
                    onRetryCheck = { retryCount += 1 },
                    onDismiss = { dismissCount += 1 },
                )
            }
        }

        composeRule.onNodeWithText("Update Antigravity").assertIsDisplayed()
        composeRule.onNodeWithText("Check for Updates", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Side question").assertIsDisplayed()
        composeRule.onAllNodesWithText("Copy steps", substring = true).assertCountEquals(0)

        composeRule.onNodeWithTag("btn-compat-sheet-copy-diagnostics").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-sheet-action").assertTextEquals("Check again").performClick()
        assertEquals(1, retryCount)
        assertEquals(1, dismissCount)
    }

    @Test
    fun updateAppStateShowsMobileUpdateGuidanceWhenProtocolErrorAndUpdateExist() {
        val assessment = DesktopCompatibilityAssessment(
            action = DesktopCompatibilityAction.RecommendMobileUpgrade(
                serverVersion = "2.45.0",
                latestAppVersion = "0.2.0",
                triggerError = "unknown field in response",
            ),
            serverVersion = "2.45.0",
            range = range,
            dismissKey = "mobile-upgrade:2.45.0:0.2.0",
            activeProtocolError = "unknown field in response",
        )

        composeRule.setContent {
            AntigravityTheme(darkTheme = false) {
                DesktopCompatUpdateGuideSheet(
                    assessment = assessment,
                    hostName = "demo-mac",
                    appVersion = "0.1.0",
                    lang = AppLanguage.ENGLISH,
                    onRetryCheck = {},
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("Update PocketIon").assertIsDisplayed()
        composeRule.onNodeWithText("PocketIon 0.2.0 is available", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Google Play", substring = true).assertIsDisplayed()
        composeRule.onAllNodesWithText("Check for Updates", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("Copy steps", substring = true).assertCountEquals(0)
    }

    private var retries = 0

    /** Nobody knows which side is too old. */
    private fun showUnknown() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val assessment = DesktopCompatibilityAssessment(
            action = DesktopCompatibilityAction.VerifyBothSides(
                serverVersion = "2.45.0",
                errorSummary = "UNIMPLEMENTED",
            ),
            serverVersion = "2.45.0",
            range = range,
            dismissKey = "verify-both:2.45.0",
            activeProtocolError = "UNIMPLEMENTED",
        )
        var isOpen by mutableStateOf(true)
        composeRule.setContent {
            AntigravityTheme(darkTheme = false) {
                AppToastTestHost(coordinator) {
                    Box(Modifier.fillMaxSize())
                    if (isOpen) {
                        DesktopCompatUpdateGuideSheet(
                            assessment = assessment,
                            hostName = "demo-mac",
                            appVersion = "0.1.0",
                            lang = AppLanguage.ENGLISH,
                            onRetryCheck = { retries += 1 },
                            onDismiss = { isOpen = false },
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun anUnknownVersionIsCheckedAgain() {
        showUnknown()
        composeRule.onNodeWithTag("btn-sheet-action").assertTextEquals("Check again").performClick()
        composeRule.waitForIdle()
        assertEquals(1, retries)
        composeRule.onNodeWithTag("sheet-desktop-version-compat").assertDoesNotExist()
    }

    @Test
    fun theDiagnosticsOfAnUnknownVersionAreCopiedAndTheToastSaysSo() {
        showUnknown()
        composeRule.onNodeWithTag("btn-compat-sheet-copy-diagnostics").assertTextEquals("Copy diagnostics").performClick()
        composeRule.waitForIdle()
        val clipboard = ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
        assertEquals(
            "PocketIon Android 0.1.0 | Host demo-mac (2.45.0) | Error: UNIMPLEMENTED",
            clipboard.primaryClip?.getItemAt(0)?.text?.toString(),
        )
        composeRule.onNodeWithTag("sheet-desktop-version-compat").assertDoesNotExist()
        composeRule.onNodeWithTag("action-feedback-snackbar").assertIsDisplayed()
        composeRule.onNodeWithText("Copied").assertIsDisplayed()
    }

    @Test
    fun protocolErrorOnLatestAppBuildShowsDiagnosticsWithoutFakeStoreUpdate() {
        showUnknown()
        composeRule.onNodeWithText("Versions").assertIsDisplayed()
        composeRule.onNodeWithText("latest PocketIon build", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("2.34.0+").assertIsDisplayed()
        composeRule.onAllNodesWithText("Google Play", substring = true).assertCountEquals(0)
    }

    @Test
    fun unpairedStateShowsNotConnectedAdviceAndScanQrActionWithoutDiagnosticsOrSteps() {
        var dismissCount = 0
        var scanQrCount = 0
        var retryCount = 0
        val assessment = DesktopCompatibilityAssessment(
            action = DesktopCompatibilityAction.VerifyBothSides(
                serverVersion = null,
                errorSummary = "",
            ),
            serverVersion = null,
            range = range,
            dismissKey = null,
        )

        composeRule.setContent {
            AntigravityTheme(darkTheme = false) {
                DesktopCompatUpdateGuideSheet(
                    assessment = assessment,
                    hostName = "MacBook Pro",
                    appVersion = "0.1.0",
                    lang = AppLanguage.ENGLISH,
                    onRetryCheck = { retryCount += 1 },
                    onDismiss = { dismissCount += 1 },
                    isUnpaired = true,
                    onScanNewQr = { scanQrCount += 1 },
                )
            }
        }

        composeRule.onNodeWithTag("sheet-desktop-version-compat").assertIsDisplayed()
        composeRule.onNodeWithText("Versions").assertIsDisplayed()
        composeRule.onNodeWithText("Your computer now").assertIsDisplayed()
        composeRule.onAllNodesWithText("MacBook Pro", substring = true).assertCountEquals(0)
        composeRule.onNodeWithText("Not connected").assertIsDisplayed()
        composeRule.onNodeWithText("0.1.0").assertIsDisplayed()
        composeRule.onNodeWithText("2.34.0+").assertIsDisplayed()
        composeRule.onNodeWithText("Pair a computer to check Antigravity version compatibility.").assertIsDisplayed()

        composeRule.onAllNodesWithText("Unknown").assertCountEquals(0)
        composeRule.onAllNodesWithText("Check again").assertCountEquals(0)
        composeRule.onAllNodesWithText("Copy diagnostics").assertCountEquals(0)
        composeRule.onAllNodesWithText("Check for Updates", substring = true).assertCountEquals(0)
        composeRule.onNodeWithTag("btn-compat-sheet-copy-diagnostics").assertDoesNotExist()

        composeRule.onNodeWithTag("btn-sheet-action").assertTextEquals("Scan QR code").performClick()
        assertEquals(1, dismissCount)
        assertEquals(1, scanQrCount)
        assertEquals(0, retryCount)
    }

    @Test
    fun unpairedStateWithoutScanCallbackOmitsPrimaryAction() {
        val assessment = DesktopCompatibilityAssessment(
            action = DesktopCompatibilityAction.VerifyBothSides(
                serverVersion = null,
                errorSummary = "",
            ),
            serverVersion = null,
            range = range,
            dismissKey = null,
        )

        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                DesktopCompatUpdateGuideSheet(
                    assessment = assessment,
                    hostName = "",
                    appVersion = "0.1.0",
                    lang = AppLanguage.ENGLISH,
                    onRetryCheck = {},
                    onDismiss = {},
                    isUnpaired = true,
                    onScanNewQr = null,
                )
            }
        }

        composeRule.onNodeWithText("Not connected").assertIsDisplayed()
        composeRule.onNodeWithText("Pair a computer to check Antigravity version compatibility.").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-sheet-action").assertDoesNotExist()
        composeRule.onAllNodesWithText("Check again").assertCountEquals(0)
    }
}
