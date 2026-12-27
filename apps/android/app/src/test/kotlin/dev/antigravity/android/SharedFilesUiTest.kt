package dev.antigravity.android

import android.app.Application
import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import dev.antigravity.android.core.platform.AndroidSharePayloadParser
import dev.antigravity.android.core.platform.SharedIncomingPayload
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.liveprogress.AndroidShareIntakeScreen
import dev.antigravity.android.ui.liveprogress.formatSharedPayloadForDraft
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import java.io.ByteArrayInputStream
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Pictures and files shared from another app: from the intent, through the share page, into the message sent. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-w412dp-h915dp-xxhdpi", application = Application::class)
class SharedFilesUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val hostId = "host-share"
    private val picture: ByteArray = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAQAAAAECAIAAAAmkwkpAAAAEElEQVR4nGM4EWUDRwzEcQBB0hXhQfaA/wAAAABJRU5ErkJggg==",
    )

    /** The computer takes the message only once this is completed, like a slow upload. */
    private val uploadMayFinish = CompletableDeferred<Unit>()
    private val delivered = CopyOnWriteArrayList<JsonObject>()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var coordinator: AntigravityCoreCoordinator

    @Before
    fun setUp() {
        Robolectric.buildContentProvider(DemoGallery::class.java).create(GALLERY)
        coordinator = connectedCoordinator()
    }

    @After
    fun tearDown() {
        uploadMayFinish.complete(Unit)
        appScope.cancel()
        runBlocking { coordinator.close() }
    }

    // region What the other app sends

    @Test
    fun aSharedPictureLeavesNoAddressInTheText() {
        val uri = Uri.parse("content://$GALLERY/Screenshot.png")
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(null, uri)
        }

        val payload = requireNotNull(AndroidSharePayloadParser.parse(context, intent))

        assertEquals(listOf(uri.toString()), payload.uris)
        assertEquals("", payload.text)
        assertEquals("", formatSharedPayloadForDraft(payload))
    }

    @Test
    fun textInTheClipIsStillUsed() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            clipData = ClipData.newPlainText(null, "From the clip")
        }

        assertEquals("From the clip", AndroidSharePayloadParser.parse(context, intent)?.text)
    }

    @Test
    fun anotherAppCannotPointAtFilesOfThisOne() {
        val picture = Uri.parse("content://$GALLERY/a.png")
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(
                Intent.EXTRA_STREAM,
                arrayListOf(
                    Uri.parse("file:///data/data/${context.packageName}/files/secret.json"),
                    Uri.parse("content://${context.packageName}.files/secret.json"),
                    Uri.parse("content://0@${context.packageName}.files/secret.json"),
                    Uri.parse("https://example.com/a.png"),
                    picture,
                ),
            )
        }

        val payload = requireNotNull(AndroidSharePayloadParser.parse(context, intent))

        assertEquals(listOf(picture.toString()), payload.uris)
        assertEquals(4, payload.refusedFileCount)
    }

    @Test
    fun aHugeNumberOfFilesIsCutAndCounted() {
        val uris = (1..25).map { Uri.parse("content://$GALLERY/$it.png") }
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }

        val payload = requireNotNull(AndroidSharePayloadParser.parse(context, intent))

        assertEquals(uris.take(10).map { it.toString() }, payload.uris)
        assertEquals(0, payload.refusedFileCount)
        assertEquals(15, payload.extraFileCount)
    }

    // endregion

    // region The share page

    @Test
    fun theSharedPictureIsShownAndSentAndTheSendOutlivesThePage() {
        val uri = shareable("Screenshot.png", picture)
        coordinator.workspaceStore.addComposerChip(
            ComposerAttachmentChip(
                id = "left-over",
                kind = ComposerAttachmentChip.Kind.FILE_MENTION,
                label = "@left-over.kt",
                targetUri = "file:///demo/left-over.kt",
            ),
        )
        var isOpen by mutableStateOf(true)
        composeRule.setContent {
            if (isOpen) SharePage(listOf(uri), text = "What is wrong here?", onOpenConversation = { isOpen = false })
        }

        waitForSendButton()
        composeRule.onNodeWithContentDescription("Preview Screenshot.png").assertIsDisplayed()
        composeRule.onNodeWithTag("share-btn-send").performClick()
        composeRule.waitUntil(WAIT_MS) { !isOpen }
        composeRule.waitForIdle()
        uploadMayFinish.complete(Unit)
        composeRule.waitUntil("the message to reach the computer", WAIT_MS) { delivered.isNotEmpty() }

        val message = delivered.single()
        val media = (message["media"] as? JsonArray).orEmpty().map { it.toString() }
        assertEquals(1, media.size)
        assertTrue(media.single().contains(Base64.getEncoder().encodeToString(picture)))
        assertTrue(message.toString().contains("What is wrong here?"))
        assertFalse(message.toString().contains("content://"))
        assertFalse(message.toString().contains("left-over"))
        assertEquals(
            "The draft of another conversation keeps its own files",
            listOf("left-over"),
            coordinator.workspaceStore.state.value.attachedComposerChips.map { it.id },
        )
    }

    @Test
    fun aFileThatCannotBeAddedIsNamedAndTheRestStays() {
        val good = shareable("good.png", picture)
        val broken = shareable("broken.png", "not a picture".encodeToByteArray())
        val huge = shareable("huge.zip", ByteArray(8 * 1024 * 1024 + 1))
        composeRule.setContent { SharePage(listOf(good, broken, huge)) }

        waitForSendButton()

        composeRule.onNodeWithContentDescription("Preview good.png").assertIsDisplayed()
        composeRule.onNodeWithTag("share-files-failed").assertIsDisplayed()
        composeRule.onNodeWithTag("share-btn-send").assertIsEnabled()
    }

    @Test
    fun aPictureAddedWhileTheSharedOneIsStillReadKeepsSendOffUntilBothAreThere() {
        val mayBeRead = CountDownLatch(1)
        val slow = Uri.parse("content://$GALLERY/slow.png")
        shadowOf(context.contentResolver).registerInputStreamSupplier(slow) {
            mayBeRead.await(WAIT_MS, TimeUnit.MILLISECONDS)
            ByteArrayInputStream(picture)
        }
        val picker = PickerReturning(listOf(shareable("added.png", picture)))
        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                SharePage(listOf(slow), text = "What is wrong here?")
            }
        }

        composeRule.onNodeWithTag("share-btn-send").assertIsNotEnabled()
        composeRule.onNodeWithTag("share-btn-add-context").performClick()
        composeRule.waitUntil("the added picture to be there", WAIT_MS) {
            composeRule.onAllNodesWithContentDescription("Preview added.png").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("share-btn-send").assertIsNotEnabled()

        mayBeRead.countDown()
        waitForSendButton()
        composeRule.onNodeWithContentDescription("Preview added.png").assertExists()
        composeRule.onNodeWithContentDescription("Preview slow.png").assertExists()
    }

    @Test
    fun withNothingLeftToSendTheButtonStaysOff() {
        composeRule.setContent { SharePage(listOf(shareable("broken.png", "not a picture".encodeToByteArray()))) }

        composeRule.waitUntil(WAIT_MS) {
            composeRule.onAllNodesWithTag("share-files-failed").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("share-btn-send").assertIsNotEnabled()
    }

    @Test
    fun theComposerIsTheOneOfHomeWithEverythingInItsBox() {
        composeRule.setContent { SharePage(emptyList(), text = "What is wrong here?") }
        waitForSendButton()

        val box = composeRule.onNodeWithTag("share-composer-card").getUnclippedBoundsInRoot()
        assertEquals("starts at the page's edge", 16f, box.left.value, 0.6f)
        assertEquals("ends at the page's edge", 412f - 16f, box.right.value, 0.6f)
        val parts = listOf("share-btn-add-context", "share-btn-model", "share-btn-send")
            .map { composeRule.onNodeWithTag(it, useUnmergedTree = true).getUnclippedBoundsInRoot() }
        assertTrue("in the box", parts.all { it.left >= box.left && it.right <= box.right && it.bottom <= box.bottom })
        assertTrue("+, the model, send", parts[0].right <= parts[1].left && parts[1].right <= parts[2].left)

        composeRule.onNodeWithTag("share-btn-model").performClick()
        composeRule.waitUntil(WAIT_MS) {
            composeRule.onAllNodesWithTag("model-picker-sheet", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun withoutAProjectTheChipSaysSo() {
        composeRule.setContent { SharePage(emptyList(), text = "What is wrong here?") }
        composeRule.onNodeWithText("No project", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Recents", useUnmergedTree = true).assertDoesNotExist()
    }

    // endregion

    @androidx.compose.runtime.Composable
    private fun SharePage(uris: List<Uri>, text: String = "", onOpenConversation: (String) -> Unit = {}) {
        AntigravityTheme(darkTheme = true) {
            AndroidShareIntakeScreen(
                coordinator = coordinator,
                payload = androidx.compose.runtime.remember {
                    SharedIncomingPayload(subject = null, text = text, uris = uris.map { it.toString() }, mimeType = "*/*")
                },
                onDismiss = {},
                onOpenConversation = onOpenConversation,
                sendScope = appScope,
            )
        }
    }

    private fun waitForSendButton() {
        composeRule.waitUntil(WAIT_MS) {
            composeRule.onAllNodes(hasTestTag("share-btn-send").and(isEnabled())).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun shareable(name: String, bytes: ByteArray): Uri {
        val uri = Uri.parse("content://$GALLERY/$name")
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) }
        return uri
    }

    private fun connectedCoordinator(): AntigravityCoreCoordinator {
        val headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/ListInstances") ->
                    respond("""[[["$hostId",["Demo-Mac","2.38.0",true],1,[1740000000,0]]],5]""", HttpStatusCode.OK, headers)
                path.endsWith("/ProxyCommand") -> when (request.url.parameters["\$unique"]) {
                    "StartCascade" -> respond(proxied("""{"cascadeId":"srv-share-1"}"""), HttpStatusCode.OK, headers)
                    "SendUserCascadeMessage" -> {
                        uploadMayFinish.await()
                        delivered += innerJson((request.body as OutgoingContent.ByteArrayContent).bytes())
                        respond(proxied("{}"), HttpStatusCode.OK, headers)
                    }
                    else -> respond(proxied("""{"workspaceInfos":[],"trajectorySummaries":{}}"""), HttpStatusCode.OK, headers)
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }
        val created = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
            clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                AntigravityKmpRpcClient(
                    host = host, csrfToken = csrf, sessionCookie = cookie, authUser = authUser, resolvedInstanceUuid = resolvedUuid,
                    relayApiKey = relayApiKey, tlsConfig = tlsConfig, httpClientOverride = HttpClient(engine),
                )
            },
        )
        runBlocking {
            created.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostId",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                strictTargetMatch = false,
                startSummaryStream = false,
            )
            created.connectionStore.selectHostScope(AgentsHostFilterScope.LocalHost(hostId, "Demo-Mac"))
        }
        assertNotNull(created.connectionState.value.activeHost)
        return created
    }

    private fun proxied(json: String): String =
        """["${Base64.getEncoder().encodeToString(json.encodeToByteArray())}",[["content-type","application/json"]]]"""

    private fun innerJson(body: ByteArray): JsonObject {
        val outer = Json.parseToJsonElement(body.decodeToString()) as JsonArray
        val payload = Base64.getDecoder().decode((outer[2] as JsonPrimitive).content)
        return Json.parseToJsonElement(payload.decodeToString()) as JsonObject
    }

    /** The file picker of the phone, in which somebody chose [uris] at once. */
    private class PickerReturning(private val uris: List<Uri>) : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                dispatchResult(requestCode, uris)
            }
        }
    }

    /** Tells the type and the name of a file, like the photo app does. */
    class DemoGallery : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun getType(uri: Uri): String = when (uri.lastPathSegment.orEmpty().substringAfterLast('.')) {
            "png" -> "image/png"
            "pdf" -> "application/pdf"
            else -> "application/octet-stream"
        }

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf(uri.lastPathSegment)) }

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }

    private companion object {
        const val GALLERY = "dev.demo.gallery"
        const val WAIT_MS = 20_000L
    }
}
