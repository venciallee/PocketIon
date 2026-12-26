package dev.antigravity.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dev.antigravity.android.core.ui.components.FullScreenImagePreviewDialog
import dev.antigravity.android.core.ui.components.ImagePreviewItem
import dev.antigravity.android.core.ui.components.PocketIonBannerTone
import dev.antigravity.android.core.ui.components.PocketIonMarkdownContentView
import dev.antigravity.android.core.ui.components.PocketIonStatusBanner
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.chat.CommandOutputFullScreenDialog
import dev.antigravity.android.ui.chat.CommandOutputFullScreenPreview
import dev.antigravity.android.ui.chat.LongTextViewerOverlay
import dev.antigravity.android.ui.chat.LongTextViewerPresentation
import dev.antigravity.android.ui.chat.MentionAutocompletePopup
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.ActionFeedbackAction
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ContextCandidateCategory
import dev.antigravity.shared.model.ContextCandidateItem
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.LongText
import dev.antigravity.shared.model.LongTextCard
import dev.antigravity.shared.model.UeWords
import java.io.ByteArrayOutputStream
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Alerts, banners, the toast, the suggestions and everything full screen, in both themes and languages, at 200 % and with
 * animations off, next to the boards `docs/ue/android/v2-and-*.png`. Popups are windows of their own, so it is the whole
 * screen that is captured. All data is made up.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class AndroidUePopupsScreenshotTest(private val look: Look) {

    enum class Look(
        val isDark: Boolean = true,
        val language: AppLanguage = AppLanguage.ENGLISH,
        val fontScale: Float = 1f,
        val hasAnimations: Boolean = true,
    ) {
        DARK,
        LIGHT(isDark = false),
        DARK_CHINESE(language = AppLanguage.ZH_HANS),
        LIGHT_CHINESE(isDark = false, language = AppLanguage.ZH_HANS),
        LIGHT_200_PERCENT(isDark = false, fontScale = 2f),
        DARK_NO_ANIMATIONS(hasAnimations = false),
    }

    @get:Rule
    val composeRule = createComposeRule()

    private val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()

    private fun say(en: String, zh: String) = look.language.t(en, zh)

    @Before
    fun setUpPhone() {
        RuntimeEnvironment.setFontScale(look.fontScale)
        if (!look.hasAnimations) {
            val resolver = ApplicationProvider.getApplicationContext<Context>().contentResolver
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
        coordinator.settingsStore.setAppLanguage(look.language)
    }

    private fun openApp(scene: EsddVerifySceneCase) {
        composeRule.setContent {
            AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = scene, darkThemeOverride = look.isDark)
        }
        composeRule.waitForIdle()
    }

    private fun show(content: @Composable () -> Unit) {
        composeRule.setContent {
            AntigravityTheme(darkTheme = look.isDark, language = look.language) {
                Box(Modifier.fillMaxSize().background(LocalPocketIonStyle.current.colors.canvasObsidian)) { content() }
            }
        }
        composeRule.waitForIdle()
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(name: String) {
        composeRule.waitForIdle()
        captureScreenRoboImage("build/outputs/android_ue/POPUP_${name}_$look.png")
    }

    private fun tap(tag: String) {
        composeRule.onNodeWithTag(tag).performClick()
        composeRule.waitForIdle()
    }

    // region Alert, banner, toast

    @Test
    fun alert() {
        openApp(EsddVerifySceneCase.CHAT_AND_COMPOSER)
        tap("btn-chat-more")
        tap("chat-menu-delete")
        capture("ALERT_DELETE")
    }

    @Test
    fun alertWithAField() {
        openApp(EsddVerifySceneCase.CHAT_AND_COMPOSER)
        tap("btn-chat-more")
        tap("chat-menu-rename")
        capture("ALERT_RENAME")
    }

    @Test
    fun banners() {
        show {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 48.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PocketIonStatusBanner(
                    title = say("Connecting to MacBook Pro…", "正在连接 MacBook Pro…"),
                    tone = PocketIonBannerTone.SYNCING,
                    animated = false,
                )
                PocketIonStatusBanner(
                    title = say("MacBook Pro is offline", "MacBook Pro 已离线"),
                    tone = PocketIonBannerTone.OFFLINE,
                    actionText = UeWords.retry(look.language),
                    onActionClick = {},
                    animated = false,
                )
                PocketIonStatusBanner(
                    title = say("Connect your account", "连接你的账号"),
                    subtitle = say("Automations need it to run in the cloud.", "自动化需要它才能在云端运行。"),
                    tone = PocketIonBannerTone.INFO,
                    actionText = say("Connect", "连接"),
                    onActionClick = {},
                    animated = false,
                )
                PocketIonStatusBanner(
                    title = say("MacBook Pro has Antigravity 2.30.1", "MacBook Pro 当前为 Antigravity 2.30.1"),
                    subtitle = say("Update it for the newest features. Conversations keep working.", "更新后可使用新功能，当前对话和审批不受影响。"),
                    tone = PocketIonBannerTone.WARNING,
                    actionText = say("How to update", "查看更新步骤"),
                    onActionClick = {},
                    onDismiss = {},
                    animated = false,
                )
                PocketIonStatusBanner(
                    title = say("Couldn’t save this automation", "无法保存这个自动化"),
                    tone = PocketIonBannerTone.ERROR,
                    actionText = UeWords.retry(look.language),
                    onActionClick = {},
                    isActionWorking = true,
                    animated = false,
                )
            }
        }
        capture("BANNERS")
    }

    private fun post(textEn: String, textZh: String, kind: ActionFeedbackKind, action: ActionFeedbackAction? = null) {
        composeRule.runOnIdle {
            coordinator.postActionFeedback(
                ActionFeedback(
                    id = "toast-picture",
                    kind = kind,
                    textEn = textEn,
                    textZh = textZh,
                    action = action,
                    tone = if (kind == ActionFeedbackKind.GENERAL) ActionFeedbackTone.ERROR else ActionFeedbackTone.SUCCESS,
                ),
            )
        }
    }

    @Test
    fun toastOnHome() {
        openApp(EsddVerifySceneCase.AGENTS_HOME)
        post("Pinned to the top", "已置顶", ActionFeedbackKind.PIN, ActionFeedbackAction("undo", "Undo", "撤销"))
        capture("TOAST_HOME")
    }

    @Test
    fun longToastInAConversation() {
        openApp(EsddVerifySceneCase.CHAT_AND_COMPOSER)
        post(
            textEn = "Couldn’t share the table with the load test of the transfers service. Check your connection and try again.",
            textZh = "无法分享转账服务压力测试的结果表格，请检查网络连接，确认电脑在线，然后再试一次。",
            kind = ActionFeedbackKind.GENERAL,
            action = ActionFeedbackAction("retry", "Retry", "重试"),
        )
        capture("TOAST_LONG")
    }

    // endregion

    // region Suggestions

    @Test
    fun suggestionsForCommands() {
        openApp(EsddVerifySceneCase.CHAT_AND_COMPOSER)
        composeRule.onNodeWithTag("composer-text-input").performTextReplacement("/")
        capture("SUGGEST_SLASH")
        composeRule.onNodeWithTag("composer-text-input").performTextReplacement("/zzz")
        capture("SUGGEST_EMPTY")
    }

    @Test
    fun suggestionsForMentions() {
        openApp(EsddVerifySceneCase.CHAT_AND_COMPOSER)
        composeRule.onNodeWithTag("composer-text-input").performTextReplacement("@")
        capture("SUGGEST_MENTION")
    }

    @Test
    fun suggestionsWithTheComputerOffline() {
        show {
            Box(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 72.dp), contentAlignment = Alignment.BottomCenter) {
                MentionAutocompletePopup(
                    query = "",
                    candidates = listOf(
                        ContextCandidateItem(
                            id = "conv:1",
                            category = ContextCandidateCategory.MENTIONS,
                            title = "Add rate limiter",
                            subtitle = "ledger-svc · 2h ago",
                            chipLabel = "@Add rate limiter",
                        ),
                        ContextCandidateItem(
                            id = "plugin:1",
                            category = ContextCandidateCategory.PLUGINS,
                            title = "GitHub",
                            subtitle = "Issues, pull requests",
                            chipLabel = "@GitHub",
                        ),
                    ),
                    isCloudSession = false,
                    isSearchingHostFiles = false,
                    hostSearchUnsupportedMessage = null,
                    hostSearchErrorMessage = "HTTP 503: offline",
                    hostDisplayName = "MacBook Pro",
                    onSelectCandidate = {},
                    onDismiss = {},
                    onRetryHostSearch = {},
                )
            }
        }
        capture("SUGGEST_OFFLINE")
    }

    // endregion

    // region Full screen

    @Test
    fun tableFullScreen() {
        show { PocketIonMarkdownContentView(markdown = TABLE) }
        composeRule.onNode(hasText(say("Expand", "展开"))).performClick()
        capture("FULL_TABLE")
    }

    @Test
    fun pictureFullScreen() {
        val pictures = listOf("load-test-p99.png", "error-rate.png", "queue-depth.png").map { name ->
            ImagePreviewItem(id = name, title = name, mimeType = "image/png", binaryData = drawnChart())
        }
        show { FullScreenImagePreviewDialog(items = pictures, initialIndex = 1, onDismiss = {}) }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("image-preview-full")).fetchSemanticsNodes().isNotEmpty()
        }
        capture("FULL_PICTURE")
    }

    /** A few bars on a plain page, wide enough to be a picture. */
    private fun drawnChart(): ByteArray {
        val bitmap = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.WHITE) }
        val paint = Paint().apply { color = Color.rgb(66, 110, 180) }
        listOf(180, 260, 220, 380, 320, 440).forEachIndexed { index, height ->
            val left = 90f + index * 135f
            canvas.drawRect(left, 500f - height, left + 90f, 500f, paint)
        }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    @Test
    fun longTextFullScreen() {
        val text = (1..60).joinToString("\n") { "10:42:${(it % 60).toString().padStart(2, '0')} transfers worker=$it settled batch in ${it * 3} ms" }
        val card = LongTextCard(
            index = 0,
            text = text,
            title = LongText.title(text),
            size = LongText.size(text, lineThreshold = 12),
            layout = LongText.layout(text, monoLineThreshold = 12),
        )
        show { LongTextViewerOverlay(LongTextViewerPresentation(sourceId = "picture", card = card), onDismiss = {}, onEdit = {}) }
        capture("FULL_LONG_TEXT")
    }

    @Test
    fun commandOutputFullScreen() {
        show {
            CommandOutputFullScreenDialog(
                preview = CommandOutputFullScreenPreview(
                    commandLine = "go test -race ./internal/limiter/...",
                    output = (1..24).joinToString("\n") { "ok  \tledger-svc/internal/limiter/case$it\t0.${it}12s" },
                    exitCode = 0,
                    durationMs = 4_200,
                    hostLabel = "MacBook Pro",
                    isRunning = false,
                ),
                onDismiss = {},
            )
        }
        capture("FULL_COMMAND")
    }

    // endregion

    companion object {
        private val TABLE = """
            ## Load test

            | Tenant | Rate | Burst | p50 | p95 | p99 | 429s | Errors |
            |---|---:|---:|---:|---:|---:|---:|---:|
            | acme | 2,000/s | 400 | 1.2 ms | 2.6 ms | 3.1 ms | 0.4% | 0 |
            | globex | 500/s | 100 | 1.0 ms | 1.9 ms | 2.4 ms | 0.1% | 0 |
            | initech | 200/s | 50 | 0.9 ms | 1.7 ms | 2.2 ms | 0% | 2 |
        """.trimIndent()

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun looks(): List<Array<Any>> = Look.entries.map { arrayOf(it) }
    }
}
