package dev.antigravity.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dev.antigravity.android.core.ui.components.SheetContentState
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AndroidShowcaseScene
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.automations.AutomationLiveHost
import dev.antigravity.android.ui.chat.AddContextSheetScreen
import dev.antigravity.android.ui.chat.ApprovalCommandDetailBottomSheet
import dev.antigravity.android.ui.chat.ChatLocationSheet
import dev.antigravity.android.ui.chat.ConversationActivitySheet
import dev.antigravity.android.ui.chat.PermissionsPresetOverlayScreen
import dev.antigravity.android.ui.chat.sampleCommand
import dev.antigravity.android.ui.chat.sampleLocation
import dev.antigravity.android.ui.chat.seedSampleTasks
import dev.antigravity.android.ui.home.DisplayOptionsSheet
import dev.antigravity.android.ui.review.ArtifactsSheet
import dev.antigravity.android.ui.review.openSampleConversation
import dev.antigravity.android.ui.review.storeSampleArtifacts
import dev.antigravity.android.ui.time.ProvidePageNow
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.EsddVerificationFixtures
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ConversationPlace
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pictures of the sheets at the size of their boards (`docs/ue/android/v2-and-*.png`, 412x915 at 2x), in both themes. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class AndroidUeSheetsTest(private val theme: String) {

    @get:Rule
    val composeRule = createComposeRule()

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(name: String) {
        composeRule.waitForIdle()
        captureScreenRoboImage("build/outputs/android_ue_sheets/$name-$theme.png")
    }

    private fun show(language: AppLanguage = AppLanguage.ENGLISH, fontScale: Float = 1f, sheet: @Composable () -> Unit) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AntigravityTheme(darkTheme = theme == DARK, language = language) {
                    ProvidePageNow(clock = { EsddVerificationFixtures.BASE_NOW_EPOCH_MS }) { sheet() }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun demo(prepare: AntigravityCoreCoordinator.() -> Unit = {}) =
        AntigravityCoreCoordinator.createEsddVerificationCoordinator().apply(prepare)

    private fun waitFor(tag: String) = composeRule.waitUntil("no $tag", 20_000) {
        composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun scrollUp() {
        composeRule.onNodeWithTag("sheet-list").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
    }

    private fun withHost(language: AppLanguage = AppLanguage.ENGLISH, prepare: AutomationLiveHost.() -> Unit, then: () -> Unit) {
        val host = AutomationLiveHost(name = "MacBook Pro")
        try {
            host.openSampleConversation()
            host.prepare()
            show(language) { ArtifactsSheet(coordinator = host.coordinator, onDismiss = {}) }
            then()
        } finally {
            host.close()
        }
    }

    @Test
    fun artifacts() {
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator(),
                initialShowcaseScene = AndroidShowcaseScene.CONVERSATION_OVERVIEW,
                darkThemeOverride = theme == DARK,
            )
        }
        capture("artifacts")
        scrollUp()
        capture("artifacts-full")
    }

    @Test
    fun artifactsLoading() {
        val answer = CompletableDeferred<Unit>()
        withHost(prepare = { gate = answer }) {
            capture("artifacts-loading")
            answer.complete(Unit)
        }
    }

    @Test
    fun artifactsFailed() = withHost(prepare = { failsWith = HttpStatusCode.GatewayTimeout }) {
        waitFor("artifacts-failed")
        composeRule.mainClock.advanceTimeBy(1_000)
        capture("artifacts-failed")
    }

    @Test
    fun artifactsFailedInChinese() = withHost(AppLanguage.ZH_HANS, prepare = { failsWith = HttpStatusCode.GatewayTimeout }) {
        waitFor("artifacts-failed")
        composeRule.mainClock.advanceTimeBy(1_000)
        capture("artifacts-failed-zh")
    }

    @Test
    fun artifactsEmpty() = withHost(prepare = {}) {
        waitFor("overview-empty-state")
        composeRule.mainClock.advanceTimeBy(1_000)
        capture("artifacts-empty")
    }

    @Test
    fun artifactsOffline() = withHost(
        prepare = {
            storeSampleArtifacts()
            failsWith = HttpStatusCode.GatewayTimeout
            coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
        },
    ) {
        scrollUp()
        scrollUp()
        capture("artifacts-offline")
    }

    private fun pick(
        name: String,
        scene: AndroidShowcaseScene,
        language: AppLanguage = AppLanguage.ENGLISH,
        fontScale: Float = 1f,
    ) {
        show(language, fontScale) { SamplePickSheet(scene) }
        capture(name)
    }

    @Test
    fun search() {
        show { SampleSearchSheet(onDismiss = {}) }
        capture("search")
    }

    @Test
    fun searchInChinese() {
        show(AppLanguage.ZH_HANS) { SampleSearchSheet(onDismiss = {}) }
        capture("search-zh")
    }

    @Test
    fun searchWithLargeText() {
        show(fontScale = 2f) { SampleSearchSheet(onDismiss = {}) }
        capture("search-200")
    }

    @Test
    fun searchFindsProjectsAndConversations() {
        show { SampleSearchSheet(onDismiss = {}, typed = "ledger") }
        capture("search-found")
    }

    @Test
    fun searchFindsNothing() = pick("search-empty", AndroidShowcaseScene.PICK_SEARCH_NO_MATCHES)

    @Test
    fun branch() = pick("branch", AndroidShowcaseScene.PICK_BRANCH)

    @Test
    fun branchInChinese() = pick("branch-zh", AndroidShowcaseScene.PICK_BRANCH, AppLanguage.ZH_HANS)

    @Test
    fun branchWithLargeText() = pick("branch-200", AndroidShowcaseScene.PICK_BRANCH, fontScale = 2f)

    @Test
    fun branchLoading() = pick("branch-loading", AndroidShowcaseScene.PICK_BRANCH_LOADING)

    @Test
    fun branchFailed() = pick("branch-failed", AndroidShowcaseScene.PICK_BRANCH_FAILED)

    @Test
    fun branchOffline() = pick("branch-offline", AndroidShowcaseScene.PICK_BRANCH_OFFLINE)

    @Test
    fun project() = pick("project", AndroidShowcaseScene.PICK_PROJECT)

    @Test
    fun projectInChinese() = pick("project-zh", AndroidShowcaseScene.PICK_PROJECT, AppLanguage.ZH_HANS)

    @Test
    fun projectWithLargeText() = pick("project-200", AndroidShowcaseScene.PICK_PROJECT, fontScale = 2f)

    @Test
    fun newProject() {
        show { SamplePickSheet(AndroidShowcaseScene.PICK_PROJECT) }
        composeRule.onNodeWithTag("btn-new-project").performClick()
        capture("project-new")
    }

    @Test
    fun model() = pick("model", AndroidShowcaseScene.PICK_MODEL)

    @Test
    fun modelInChinese() = pick("model-zh", AndroidShowcaseScene.PICK_MODEL, AppLanguage.ZH_HANS)

    @Test
    fun modelWithLargeText() = pick("model-200", AndroidShowcaseScene.PICK_MODEL, fontScale = 2f)

    @Test
    fun modelLocked() = pick("model-locked", AndroidShowcaseScene.PICK_MODEL_LOCKED)

    @Test
    fun activity() {
        val coordinator = demo(AntigravityCoreCoordinator::seedSampleTasks)
        show { ConversationActivitySheet(coordinator = coordinator, onDismiss = {}) }
        capture("activity")
        scrollUp()
        capture("activity-full")
    }

    @Test
    fun activityInChineseWithLargeText() {
        val coordinator = demo(AntigravityCoreCoordinator::seedSampleTasks)
        show(AppLanguage.ZH_HANS, fontScale = 2f) { ConversationActivitySheet(coordinator = coordinator, onDismiss = {}) }
        capture("activity-zh-200")
    }

    @Test
    fun activityOffline() {
        val host = AutomationLiveHost(name = "MacBook Pro")
        try {
            host.openSampleConversation()
            host.coordinator.seedSampleTasks()
            host.failsWith = HttpStatusCode.GatewayTimeout
            host.coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
            show { ConversationActivitySheet(coordinator = host.coordinator, onDismiss = {}) }
            scrollUp()
            capture("activity-offline")
        } finally {
            host.close()
        }
    }

    @Test
    fun chatLocation() {
        val coordinator = demo()
        show { ChatLocationSheet(coordinator, sampleLocation(), onReconnect = {}, onDismiss = {}) }
        capture("chat-location")
    }

    @Test
    fun chatLocationOfflineInChinese() {
        val coordinator = demo()
        val away = sampleLocation(ConversationPlace.State.OFFLINE)
        show(AppLanguage.ZH_HANS) { ChatLocationSheet(coordinator, away, onReconnect = {}, onDismiss = {}) }
        capture("chat-location-offline-zh")
    }

    @Test
    fun chatLocationWithLargeText() {
        val coordinator = demo()
        show(fontScale = 2f) { ChatLocationSheet(coordinator, sampleLocation(), onReconnect = {}, onDismiss = {}) }
        capture("chat-location-200")
    }

    @Test
    fun addContext() {
        val coordinator = demo()
        show { AddContextSheetScreen(coordinator = coordinator, onDismiss = {}, showHomeBackdrop = false) }
        capture("add-context")
    }

    @Test
    fun addContextInChineseWithLargeText() {
        val coordinator = demo()
        show(AppLanguage.ZH_HANS, fontScale = 2f) {
            AddContextSheetScreen(coordinator = coordinator, onDismiss = {}, showHomeBackdrop = false)
        }
        capture("add-context-zh-200")
    }

    @Test
    fun permissions() {
        val coordinator = demo()
        show { PermissionsPresetOverlayScreen(coordinator = coordinator, onDismiss = {}, showHomeBackdrop = false) }
        capture("permissions")
    }

    @Test
    fun displayOptions() {
        val coordinator = demo()
        show { DisplayOptionsSheet(coordinator = coordinator, onDismiss = {}) }
        capture("display-options")
    }

    @Test
    fun commandDetail() {
        show { ApprovalCommandDetailBottomSheet(preview = sampleCommand, onDismiss = {}) }
        capture("command-detail")
    }

    @Test
    fun searchList() {
        show { SampleBranchesSheet(onDismiss = {}) }
        capture("list")
        composeRule.onNodeWithTag("sheet-search-field").performClick()
        capture("list-searching")
    }

    @Test
    fun searchListLoading() {
        show { SampleBranchesSheet(onDismiss = {}, state = SheetContentState.Loading) }
        capture("list-loading")
    }

    @Test
    fun shortSheet() {
        show { SamplePermissionsSheet(onDismiss = {}) }
        capture("short")
    }

    @Test
    fun formWithText() {
        show { SampleFormSheet(onDismiss = {}) }
        capture("form")
    }

    @Test
    fun largeText() {
        show(AppLanguage.ZH_HANS, fontScale = 2f) { SamplePermissionsSheet(onDismiss = {}, onBack = {}) }
        capture("short-200")
    }

    @Test
    fun listWithLargeText() {
        show(fontScale = 2f) { SampleBranchesSheet(onDismiss = {}) }
        capture("list-200")
    }

    companion object {
        private const val DARK = "dark"

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes(): List<Array<Any>> = listOf(arrayOf(DARK), arrayOf("light"))
    }
}
