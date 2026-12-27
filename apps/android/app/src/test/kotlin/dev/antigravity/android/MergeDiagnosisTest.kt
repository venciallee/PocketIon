package dev.antigravity.android

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.height
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonSkeletonRow
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.PendingDraftConversation
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Temporary: says in the log of GitHub what three red tests don't say. Goes with the next commit. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class MergeDiagnosisTest {

    @get:Rule
    val composeRule = createComposeRule()

    // region The crash of atc65: which composable, and which step

    /** By reflection, because the name of the switch depends on the version of Compose. */
    private fun turnOnTraces(): String = runCatching {
        val companion = checkNotNull(Class.forName("androidx.compose.runtime.Composer").getField("Companion").get(null))
        val switch = companion.javaClass.methods.first { it.name.startsWith("setDiagnosticStackTrace") }
        switch.invoke(companion, true)
        switch.name
    }.getOrElse { "no traces: $it" }

    private fun Throwable.told(): String = generateSequence(this) { it.cause }.take(6).joinToString("\n") { error ->
        error.toString().take(200) + error.suppressedExceptions.joinToString("") { "\nSUPPRESSED " + it.toString().take(6_000) }
    }

    private fun crash(name: String, steps: (AntigravityCoreCoordinator) -> Unit) {
        val traces = turnOnTraces()
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent { AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME) }
        composeRule.onNodeWithTag("home-composer-input").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/plan /grill-me verify auth")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-home-send").performClick()
        composeRule.waitForIdle()
        val end = runCatching { steps(coordinator) }.exceptionOrNull()
        fail("REPORT crash, $name ($traces): " + (end?.told() ?: "none"))
    }

    private fun AntigravityCoreCoordinator.openDraft(text: String) {
        chatStore.setPendingDraftConversation(
            draft = PendingDraftConversation(
                projectId = "ledger-svc",
                projectName = "ledger-svc",
                workspaceUri = "file:///Users/dev/code/ledger-svc",
                title = "Draft Chat",
            ),
            workflowCommand = null,
            draftText = text,
        )
        composeRule.waitForIdle()
    }

    private fun AntigravityCoreCoordinator.openConversation(text: String?) {
        chatStore.setPendingDraftConversation(null)
        chatStore.setActiveCascade("cas-rate-limiter")
        if (text != null) chatStore.setDraftInputText(text)
        composeRule.waitForIdle()
    }

    @Test
    fun crashWithSheetAndSuggestions() = crash("draft, sheet, conversation with /new") {
        it.openDraft("/mode")
        composeRule.onNodeWithTag("composer-btn-send").performClick()
        composeRule.waitForIdle()
        composeRule.closeSheetWithBack("model-picker-sheet")
        it.openConversation("/new")
    }

    @Test
    fun crashWithSuggestions() = crash("draft, conversation with /new") {
        it.openDraft("/mode")
        it.openConversation("/new")
    }

    @Test
    fun crashWithoutSuggestions() = crash("draft, conversation") {
        it.openDraft("")
        it.openConversation(null)
    }

    @Test
    fun crashWithoutDraft() = crash("conversation, conversation") { it.openConversation(null) }

    @Test
    fun crashInSteps() = crash("draft, no draft, conversation") {
        it.openDraft("")
        it.chatStore.setPendingDraftConversation(null)
        composeRule.waitForIdle()
        it.openConversation(null)
    }

    // endregion

    // region How high a real row is with large text

    @Composable
    private fun Rows(place: String) = Column {
        PocketIonListRow(title = "main", modifier = Modifier.testTag("$place-real-one"))
        PocketIonSkeletonRow(modifier = Modifier.testTag("$place-grey-one"), showsIcon = false, showsSecondLine = false, animated = false)
        PocketIonListRow(title = "GitHub", subtitle = "Repo tools", modifier = Modifier.testTag("$place-real-two"))
        PocketIonSkeletonRow(modifier = Modifier.testTag("$place-grey-two"), animated = false)
    }

    private fun heights(fontScale: Float) {
        composeRule.setContent {
            AntigravityTheme(darkTheme = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Rows("page")
                    PocketIonModalSheet(
                        kind = SheetKind.Form,
                        header = SheetHeader.Title("Rows"),
                        onDismiss = {},
                        page = { Rows("sheet") },
                    ) {}
                }
            }
        }
        composeRule.waitForIdle()
        val report = listOf("page", "sheet").flatMap { place -> listOf("real-one", "grey-one", "real-two", "grey-two").map { "$place-$it" } }
            .joinToString { "$it=${composeRule.onNodeWithTag(it).getUnclippedBoundsInRoot().height}" }
        fail("REPORT rows at $fontScale: $report")
    }

    @Test
    fun rowsAtNormalSize() = heights(1f)

    @Test
    fun rowsAtDoubleSize() = heights(2f)

    // endregion

    // region What the plugins page is told while its computer is marked offline

    private fun answerFor(path: String): Pair<String, String> = when {
        path.endsWith("/GetWorkspaceInfos") -> "200 OK" to """{"workspaceInfos":[]}"""
        path.endsWith("/GetAllCascadeTrajectories") -> "200 OK" to """{"trajectorySummaries":{}}"""
        path.endsWith("/GetAllPlugins") -> "503 Service Unavailable" to """{"code":"unavailable","message":"Host offline"}"""
        path.endsWith("/GetAllCustomAgentConfigs") -> "200 OK" to """{"configs":[]}"""
        else -> "200 OK" to "{}"
    }

    private fun serve(server: ServerSocket, asked: (String) -> Unit) = thread(isDaemon = true) {
        while (!server.isClosed) {
            val socket = runCatching { server.accept() }.getOrNull() ?: break
            thread(isDaemon = true) {
                runCatching {
                    socket.use {
                        val input = it.getInputStream()
                        val head = StringBuilder()
                        while (!head.endsWith("\r\n\r\n")) {
                            val next = input.read()
                            if (next < 0) return@use
                            head.append(next.toChar())
                        }
                        val length = Regex("(?i)content-length: *(\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
                        repeat(length) { input.read() }
                        val path = head.split(" ")[1].substringBefore('?')
                        asked(path.substringAfterLast('/'))
                        val (status, body) = answerFor(path)
                        val text = "HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
                        it.getOutputStream().apply { write(text.toByteArray()); flush() }
                    }
                }
            }
        }
    }

    private fun pluginsRun(isBusy: Boolean): String {
        val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val start = System.nanoTime()
        val events = CopyOnWriteArrayList<String>()
        fun note(text: String) { events += "${(System.nanoTime() - start) / 1_000_000}ms $text" }
        serve(server) { note("asked $it") }
        val stopBusy = AtomicBoolean(!isBusy)
        repeat(if (isBusy) 12 else 0) { thread(isDaemon = true) { while (!stopBusy.get()) Math.sqrt(System.nanoTime().toDouble()) } }
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false, enableForegroundHeartbeatLoop = false)
        val page = CoroutineScope(Dispatchers.Default)
        try {
            coordinator.isVerificationMode = false
            runBlocking {
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:${server.localPort}",
                    csrfToken = "test-csrf",
                    hostName = "Mac Studio",
                    startSummaryStream = false,
                )
            }
            coordinator.connectionStore.markAllChannelHostsOffline(errorMessage = "Mac Studio offline", preserveCloudOnline = false)
            coordinator.settingsStore.resetCustomizations()
            note("MARKED OFFLINE")
            page.launch(Dispatchers.Unconfined) {
                combine(coordinator.settingsStore.state, coordinator.connectionState) { settings, connection ->
                    "${settings.customizationsLoadPhase} '${settings.customizationsErrorMessage}' online=${connection.activeHost?.isOnline} " +
                        "connected=${connection.isConnected} key=${connection.customizationsConnectivityKey("global")}"
                }.distinctUntilChanged().collect { note(it) }
            }
            page.launch {
                coordinator.connectionState.map { it.customizationsConnectivityKey("global") }.distinctUntilChanged().collectLatest {
                    coordinator.refreshCustomizations(workspaceUri = null, instanceUuidOverride = null, isCloudProject = false)
                }
            }
            runBlocking { delay(4_000) }
        } finally {
            page.cancel()
            stopBusy.set(true)
            server.close()
            runBlocking { coordinator.close() }
        }
        return events.joinToString("\n  ")
    }

    @Test
    fun plugins() {
        val runs = listOf(false, true, true, true).map { isBusy -> "busy=$isBusy\n  " + pluginsRun(isBusy) }
        fail("REPORT plugins\n" + runs.joinToString("\n"))
    }

    // endregion
}
