package dev.antigravity.android

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Base64
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ApplicationProvider
import dev.antigravity.android.core.ui.components.FullScreenImagePreviewDialog
import dev.antigravity.android.core.ui.components.ImagePreviewItem
import dev.antigravity.android.core.ui.components.PocketIonMarkdownContentView
import dev.antigravity.android.core.ui.haptics.LocalAntigravityHaptics
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.pairing.AboutPocketIonScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import dev.antigravity.shared.protocol.AppReleaseUpdateChecker
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What didn't work and isn't on the screen is said by the one toast, on whatever is in front. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class FailureToastUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val coordinator = AntigravityCoreCoordinator(
        autoPreloadConversations = false,
        enableForegroundHeartbeatLoop = false,
        enablePostConnectHydration = false,
    )

    private val haptics = HapticsSpy()

    private fun assertFelt(vararg expected: String) {
        composeRule.waitForIdle()
        assertEquals(expected.toList(), haptics.felt)
    }

    @Before
    fun attachProvider() = attachArtifactPreviewProvider()

    private fun show(language: AppLanguage = AppLanguage.ENGLISH, content: @Composable () -> Unit) {
        composeRule.setContent {
            CompositionLocalProvider(LocalAntigravityHaptics provides haptics) {
                AntigravityTheme(language = language) {
                    AppToastTestHost(coordinator) { Box(Modifier.fillMaxSize()) { content() } }
                }
            }
        }
        composeRule.waitForIdle()
    }

    /** No app on this phone takes what is shared. */
    private fun refuseEveryShare() =
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).checkActivities(true)

    private fun awaitToast(text: String) {
        composeRule.waitUntil(WAIT_MS) {
            composeRule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithTag(TOAST).assertCountEquals(1)
        composeRule.onNodeWithText(text).assertIsDisplayed()
    }

    // region About

    private var isAboutOpen by mutableStateOf(true)

    private fun openAbout(language: AppLanguage = AppLanguage.ENGLISH): AtomicInteger {
        val asked = AtomicInteger()
        val offline = MockEngine {
            asked.incrementAndGet()
            respondError(HttpStatusCode.ServiceUnavailable)
        }
        // Only the shared module can set it, and without it the test would ask GitHub.
        AntigravityCoreCoordinator::class.java.getDeclaredField("appReleaseUpdateCheckerOverride")
            .apply { isAccessible = true }
            .set(coordinator, AppReleaseUpdateChecker(httpClientOverride = HttpClient(offline)))
        show(language) { if (isAboutOpen) AboutPocketIonScreen(coordinator = coordinator, onBack = {}) }
        return asked
    }

    @Test
    fun `an update check that fails says so with Retry, and Retry asks again`() {
        val asked = openAbout()
        composeRule.onNodeWithTag("row-about-check-update").performScrollTo().performClick()
        awaitToast(CHECK_FAILED)
        val first = asked.get()
        assertTrue(first > 0)
        assertFelt("failed")

        composeRule.onNodeWithTag(ACTION).assertTextEquals("Retry").performClick()
        composeRule.waitUntil(WAIT_MS) { asked.get() > first }
        awaitToast(CHECK_FAILED)
        assertFelt("failed")
    }

    @Test
    fun `without a network an update check only says why it can't work`() {
        coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
        openAbout()
        composeRule.onNodeWithTag("row-about-check-update").performScrollTo().performClick()
        awaitToast(CHECK_FAILED)
        assertFelt()
    }

    @Test
    fun `it says so in Chinese, and leaves with the page`() {
        openAbout(AppLanguage.ZH_HANS)
        composeRule.onNodeWithTag("row-about-check-update").performScrollTo().performClick()
        awaitToast("无法检查更新，请检查网络连接。")
        composeRule.runOnIdle { isAboutOpen = false }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TOAST).assertDoesNotExist()
    }

    @Test
    fun `the version is copied with the same toast, in Chinese too`() {
        openAbout(AppLanguage.ZH_HANS)
        composeRule.onNodeWithTag("btn-about-copy-version").performClick()
        awaitToast("已复制 PocketIon v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        composeRule.onNodeWithTag(ACTION).assertDoesNotExist()
    }

    // endregion

    // region Share and copy

    @Test
    fun `a table that cannot be shared says so on the table`() {
        refuseEveryShare()
        show { PocketIonMarkdownContentView(markdown = WIDE_TABLE) }
        composeRule.onNodeWithText("Expand").performClick()
        composeRule.onNodeWithTag("markdown-table-share").performClick()
        awaitToast("Couldn’t share this table")
        composeRule.onNode(hasTestTag(TOAST) and hasAnyAncestor(isDialog())).assertIsDisplayed()

        composeRule.onNodeWithTag(ACTION).assertTextEquals("Retry").performClick()
        awaitToast("Couldn’t share this table")
        assertFelt("failed")
    }

    private val picture = SemanticsMatcher("a picture in a reply") {
        it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("markdown-image-thumb-") == true
    }

    @Test
    fun `a copied picture says so`() {
        show { PocketIonMarkdownContentView(markdown = "![Load test](data:image/png;base64,$PIXEL)") }
        composeRule.waitUntil(WAIT_MS) { composeRule.onAllNodes(picture).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNode(picture).performTouchInput { longClick() }
        composeRule.onNodeWithText("Copy image").performClick()
        awaitToast("Image copied")
        composeRule.onNodeWithTag(ACTION).assertDoesNotExist()
    }

    @Test
    fun `a picture that cannot be copied or shared says so`() {
        refuseEveryShare()
        // No file can have a name this long, so the copy for other apps can't be written.
        show { PocketIonMarkdownContentView(markdown = "![${"Load test ".repeat(40)}](data:image/png;base64,$PIXEL)") }
        composeRule.waitUntil(WAIT_MS) { composeRule.onAllNodes(picture).fetchSemanticsNodes().isNotEmpty() }

        composeRule.onNode(picture).performTouchInput { longClick() }
        composeRule.onNodeWithText("Copy image").performClick()
        awaitToast("Couldn’t copy this picture")

        composeRule.onNode(picture).performTouchInput { longClick() }
        composeRule.onNodeWithText("Share").performClick()
        awaitToast("Couldn’t share this picture")
    }

    @Test
    fun `saving a picture from the lightbox writes original bytes to Photos and says so`() {
        val provider = registerFakeMediaStoreProvider()
        val rawPng = Base64.decode(PIXEL, Base64.DEFAULT)
        show {
            FullScreenImagePreviewDialog(
                items = listOf(
                    ImagePreviewItem(
                        id = "save-img-1",
                        title = "pier-mecha-scene.png",
                        mimeType = "image/png",
                        binaryData = rawPng,
                    ),
                ),
                onDismiss = {},
            )
        }
        composeRule.waitUntil(WAIT_MS) {
            composeRule.onAllNodesWithTag("image-preview-more").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("image-preview-more").performClick()
        composeRule.onNodeWithTag("image-preview-save").assertIsDisplayed().performClick()

        awaitToast("Saved to Photos")
        composeRule.onNode(hasTestTag(TOAST) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        composeRule.onNodeWithTag(ACTION).assertDoesNotExist()
        assertEquals("pier-mecha-scene.png", provider.lastInsertedValues?.getAsString(MediaStore.Images.Media.DISPLAY_NAME))
        assertEquals("image/png", provider.lastInsertedValues?.getAsString(MediaStore.Images.Media.MIME_TYPE))
        assertEquals("${Environment.DIRECTORY_PICTURES}/PocketIon", provider.lastInsertedValues?.getAsString(MediaStore.Images.Media.RELATIVE_PATH))
        assertEquals(0, provider.lastUpdatedValues?.getAsInteger(MediaStore.Images.Media.IS_PENDING))
        assertArrayEquals(rawPng, provider.writtenFile?.readBytes())
    }

    @Test
    fun `a picture that cannot be saved says so with Retry and recovers when retried`() {
        val provider = registerFakeMediaStoreProvider(failNextInsert = true)
        val rawPng = Base64.decode(PIXEL, Base64.DEFAULT)
        show {
            FullScreenImagePreviewDialog(
                items = listOf(
                    ImagePreviewItem(
                        id = "save-img-fail",
                        title = "chart.png",
                        mimeType = "image/png",
                        binaryData = rawPng,
                    ),
                ),
                onDismiss = {},
            )
        }
        composeRule.waitUntil(WAIT_MS) {
            composeRule.onAllNodesWithTag("image-preview-more").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("image-preview-more").performClick()
        composeRule.onNodeWithTag("image-preview-save").performClick()

        awaitToast("Couldn’t save this picture")
        assertFelt("failed")

        provider.failInsert = false
        composeRule.onNodeWithTag(ACTION).assertTextEquals("Retry").performClick()
        awaitToast("Saved to Photos")
        assertArrayEquals(rawPng, provider.writtenFile?.readBytes())
    }

    private fun registerFakeMediaStoreProvider(failNextInsert: Boolean = false): FakeMediaStoreProvider {
        val provider = Robolectric.setupContentProvider(FakeMediaStoreProvider::class.java, MediaStore.AUTHORITY)
        provider.failInsert = failNextInsert
        return provider
    }

    // endregion

    private class FakeMediaStoreProvider : ContentProvider() {
        var failInsert: Boolean = false
        var lastInsertedValues: ContentValues? = null
        var lastUpdatedValues: ContentValues? = null
        var writtenFile: File? = null

        override fun onCreate(): Boolean = true

        override fun insert(uri: Uri, values: ContentValues?): Uri? {
            if (failInsert) return null
            lastInsertedValues = values?.let { ContentValues(it) }
            val file = File.createTempFile("pocketion-saved-", ".bin", context?.cacheDir)
            writtenFile = file
            return Uri.withAppendedPath(uri, "1")
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val file = writtenFile ?: File.createTempFile("pocketion-saved-", ".bin", context?.cacheDir).also { writtenFile = it }
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_TRUNCATE)
        }

        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
            lastUpdatedValues = values?.let { ContentValues(it) }
            return 1
        }

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            writtenFile?.delete()
            return 1
        }

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor? = null

        override fun getType(uri: Uri): String? = null
    }

    private companion object {
        const val TOAST = "action-feedback-snackbar"
        const val ACTION = "action-feedback-snackbar-action"
        const val WAIT_MS = 5_000L
        const val CHECK_FAILED = "Couldn’t check for updates. Check your connection."
        const val PIXEL =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="
        val WIDE_TABLE = """
            | Endpoint | Requests | Errors | Slowest | Fastest | Median | Owner | Region |
            | --- | --- | --- | --- | --- | --- | --- | --- |
            | POST /transfers | 120000 | 12 | 48 ms | 3 ms | 9 ms | payments | eu-west |
            | GET /balances/history | 98000 | 3 | 31 ms | 2 ms | 6 ms | ledger | us-east |
        """.trimIndent()
    }
}
