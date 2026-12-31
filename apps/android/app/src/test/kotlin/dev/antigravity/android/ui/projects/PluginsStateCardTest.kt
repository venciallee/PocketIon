package dev.antigravity.android.ui.projects

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.LocalGoogleSignIn
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CustomizationsLoadPhase
import dev.antigravity.shared.model.PluginWords
import dev.antigravity.shared.model.SheetListFailure
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Why no plugins are listed, with advice that helps. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class PluginsStateCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var retries = 0
    private var signIns = 0

    private fun show(
        phase: CustomizationsLoadPhase,
        failure: SheetListFailure? = null,
        language: AppLanguage = AppLanguage.ENGLISH,
        computer: String = "MacBook Pro",
        errorMessage: String? = null,
    ) = composeRule.setContent {
        AntigravityTheme(language = language) {
            CompositionLocalProvider(LocalGoogleSignIn provides { signIns += 1 }) {
                CustomizationsStateCard(phase, computer, failure, errorMessage, isRetrying = false, onRetry = { retries += 1 })
            }
        }
    }

    @Test
    fun `an expired Google sign-in leads to the sign-in, also when the computer looks offline`() {
        show(CustomizationsLoadPhase.DISCONNECTED, REFUSED.copy(isHostRefusal = false))
        composeRule.onNodeWithText("Couldn’t load plugins").assertIsDisplayed()
        composeRule.onNodeWithText("Your Google sign-in has expired. Sign in again, then retry.").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in to Google").performClick()
        assertEquals(1, signIns)
        assertEquals(0, retries)
    }

    @Test
    fun `a computer that refused is where to sign in`() {
        show(CustomizationsLoadPhase.ERROR, REFUSED)
        composeRule.onNodeWithText("MacBook Pro refused access").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in again on MacBook Pro, then retry.").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-retry-customizations").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun `an error is said in words`() {
        show(CustomizationsLoadPhase.ERROR, SheetListFailure(SheetListFailure.Kind.OTHER, "HTTP 500"))
        composeRule.onNodeWithText("MacBook Pro answered with an error.").assertIsDisplayed()
    }

    @Test
    fun `a computer that is offline is named and can be tried again`() {
        show(CustomizationsLoadPhase.DISCONNECTED, errorMessage = PluginWords.computerOffline(AppLanguage.ENGLISH))
        composeRule.onNodeWithText("MacBook Pro is offline").assertIsDisplayed()
        composeRule.onNodeWithText("Connect it to see its plugins.").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-retry-customizations").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun `a project in the cloud says where its plugins are, without a Retry that can't help`() {
        show(CustomizationsLoadPhase.DISCONNECTED, computer = "Cloud", errorMessage = PluginWords.cloudProject(AppLanguage.ENGLISH))
        composeRule.onNodeWithText("Plugins live on your computers").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-retry-customizations").assertDoesNotExist()
    }

    @Test
    fun `a computer without a name is not called by one`() {
        show(CustomizationsLoadPhase.ERROR, computer = "", language = AppLanguage.ZH_HANS)
        composeRule.onNodeWithText("无法加载插件").assertIsDisplayed()
        composeRule.onNodeWithText("你的电脑没有回应。").assertIsDisplayed()
    }

    @Test
    fun `without plugins it says where they are added`() {
        show(CustomizationsLoadPhase.LOADED, language = AppLanguage.ZH_HANS)
        composeRule.onNodeWithText("还没有插件").assertIsDisplayed()
        composeRule.onNodeWithText("请在 MacBook Pro 的 Antigravity 中添加。").assertIsDisplayed()
    }

    @Test
    fun `global Cloud disconnected card prompts Google sign-in instead of computer offline`() {
        composeRule.setContent {
            AntigravityTheme(language = AppLanguage.ENGLISH) {
                CompositionLocalProvider(LocalGoogleSignIn provides { signIns += 1 }) {
                    CustomizationsStateCard(
                        phase = CustomizationsLoadPhase.DISCONNECTED,
                        computerName = "Cloud",
                        failure = null,
                        errorMessage = PluginWords.cloudRequiresSignIn(AppLanguage.ENGLISH),
                        isRetrying = false,
                        isCloudGlobal = true,
                        onRetry = { retries += 1 },
                    )
                }
            }
        }
        composeRule.onNodeWithText("Sign in to use Cloud plugins").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in to Google to see Cloud plugins.").assertIsDisplayed()
    }

    @Test
    fun `cloud global plugins shows Installed and Browse tabs with Connected, Connect, and Installed states`() {
        var openedUri: String? = null
        val plugins = listOf(
            dev.antigravity.shared.model.PluginCatalogItem(
                id = "github",
                name = "GitHub",
                summary = "Access and clone GitHub repositories.",
                isInstalled = true,
                isEnabled = true,
                scope = "Cloud",
                accountSignedIn = true,
                authRequired = true,
                connectedAccount = "octocat",
            ),
            dev.antigravity.shared.model.PluginCatalogItem(
                id = "google-cloud-agy-remote-beta",
                name = "Google Cloud: Antigravity Apps",
                summary = "Build and deploy on Google Cloud.",
                isInstalled = true,
                isEnabled = false,
                scope = "Cloud",
                accountSignedIn = false,
                authRequired = true,
                authorizeUri = "https://accounts.example.com/oauth/gcp",
            ),
            dev.antigravity.shared.model.PluginCatalogItem(
                id = "android-cli-plugin",
                name = "Android CLI",
                summary = "Core Android CLI tools.",
                isInstalled = true,
                isEnabled = true,
                scope = "Cloud",
            ),
            dev.antigravity.shared.model.PluginCatalogItem(
                id = "gmail",
                name = "Gmail",
                summary = "Read and send emails.",
                isInstalled = false,
                isEnabled = false,
                scope = "Cloud",
                authRequired = true,
                authorizeUri = "https://accounts.example.com/oauth/gmail",
            ),
        )
        composeRule.setContent {
            var tab by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(1) }
            AntigravityTheme(language = AppLanguage.ENGLISH) {
                CloudGlobalPluginsBody(
                    allPlugins = plugins,
                    filteredPlugins = plugins,
                    selectedTabIndex = tab,
                    onSelectTab = { tab = it },
                    searchQuery = "",
                    onClearSearch = {},
                    onOpenAuthorizeUri = { openedUri = it },
                )
            }
        }
        // Installed tab is selected by default: shows GitHub (Connected), Google Cloud (Connect), Android CLI (Installed); hides Browse-only Gmail
        composeRule.onNodeWithText("GitHub").assertIsDisplayed()
        composeRule.onNodeWithText("Connected").assertIsDisplayed()
        composeRule.onNodeWithText("Google Cloud: Antigravity Apps").assertIsDisplayed()
        composeRule.onNodeWithText("Android CLI").assertIsDisplayed()
        composeRule.onNodeWithTag("plugin-row-gmail").assertDoesNotExist()

        composeRule.onNodeWithTag("btn-connect-plugin-google-cloud-agy-remote-beta").performClick()
        assertEquals("https://accounts.example.com/oauth/gcp", openedUri)

        // Switching to Browse reveals Browse-only Gmail
        composeRule.onNodeWithTag("cloud-plugins-tab-browse").performClick()
        composeRule.onNodeWithText("Gmail").assertIsDisplayed()
    }

    private companion object {
        val REFUSED = SheetListFailure(SheetListFailure.Kind.SIGN_IN)
    }
}
