package dev.antigravity.android

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.ExperimentalGlanceApi
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.provideContent
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.antigravity.android.core.ui.components.PocketIonBrandMarkStatus
import dev.antigravity.android.core.ui.components.dotColor
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.ui.liveprogress.AntigravityGlanceSmall2x2
import dev.antigravity.android.ui.liveprogress.AntigravityGlanceWide4x2
import dev.antigravity.android.ui.liveprogress.GlanceBitmapCache
import dev.antigravity.android.ui.liveprogress.GlanceWidgetPresentation
import dev.antigravity.android.ui.liveprogress.buildGlanceWidgetPresentation
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.UeConversationState
import dev.antigravity.shared.model.UeSpec
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the Home Screen widget says and draws for each state of a conversation. */
@OptIn(ExperimentalGlanceApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-w412dp-h915dp-xhdpi", application = Application::class)
class GlanceWidgetPresentationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val colors = AntigravityDesignTokens.extendedColors(darkTheme = true)

    private fun summary(
        id: String,
        title: String,
        status: CortexStepStatus,
        isUnread: Boolean = false,
        updatedAt: Long = 0L,
    ) = CascadeSummary(
        cascadeId = id,
        title = title,
        workspaceUri = "file:///Users/dev/ledger-svc",
        status = status,
        stepCount = 40,
        currentStepIndex = 4,
        totalSteps = 7,
        updatedAtEpochMs = updatedAt,
        statusSubtitle = COMMAND,
        pendingInteractionTitle = COMMAND.takeIf { status == CortexStepStatus.WAITING },
        lastMessagePreview = REPLY,
        isUnread = isUnread,
        originHostName = "MacBook Pro",
    )

    private val needsYou = summary("cas-1", "Add rate limiter", CortexStepStatus.WAITING, updatedAt = 5)
    private val running = summary("cas-2", "Dark mode for settings", CortexStepStatus.IN_PROGRESS, updatedAt = 4)
    private val failed = summary("cas-3", "Migrate the ledger", CortexStepStatus.ERROR, isUnread = true, updatedAt = 3)
    private val unread = summary("cas-4", "Fix flaky test", CortexStepStatus.DONE, isUnread = true, updatedAt = 2)
    private val read = summary("cas-5", "Update the README", CortexStepStatus.DONE, updatedAt = 1)

    /** The same failure after somebody has opened the conversation. */
    private val failureSeen = failed.copy(isUnread = false)
    private val all = listOf(needsYou, running, failed, unread, read)

    private fun present(
        summaries: List<CascadeSummary>,
        language: AppLanguage = AppLanguage.ENGLISH,
        online: Boolean = true,
    ): GlanceWidgetPresentation = buildGlanceWidgetPresentation(
        summaries = summaries,
        isHostOnline = { online },
        isUnsentDraft = { false },
        offlineSinceMs = { NOW_MS - 4 * 60_000 },
        nowMs = NOW_MS,
        utcOffsetSeconds = 0,
        language = language,
    )

    private data class Row(val state: UeConversationState, val isGrey: Boolean, val second: String, val right: String)

    /** Each on its own, because the widget has room for three. */
    private fun rows(language: AppLanguage, online: Boolean): List<Row> = all.map { summary ->
        present(listOf(summary), language, online).rows.single().let { Row(it.state, it.isGrey, it.compactSubtitle, it.trailingLabel) }
    }

    @Test
    fun everyStateHasItsWord() {
        assertEquals(
            listOf(
                Row(UeConversationState.NEEDS_YOU, false, "Needs approval", "Review"),
                Row(UeConversationState.RUNNING, false, "4/7 · MacBook Pro", "4/7"),
                Row(UeConversationState.FAILED, false, "Failed", "Failed"),
                Row(UeConversationState.UNREAD, false, "New reply", "New reply"),
                Row(UeConversationState.READ, false, "Done", "Done"),
            ),
            rows(AppLanguage.ENGLISH, online = true),
        )
        assertEquals(
            listOf(
                Row(UeConversationState.NEEDS_YOU, false, "需要确认", "审批"),
                Row(UeConversationState.RUNNING, false, "4/7 · MacBook Pro", "4/7"),
                Row(UeConversationState.FAILED, false, "失败", "失败"),
                Row(UeConversationState.UNREAD, false, "新回复", "新回复"),
                Row(UeConversationState.READ, false, "已完成", "已完成"),
            ),
            rows(AppLanguage.ZH_HANS, online = true),
        )
    }

    @Test
    fun onAComputerThatIsOfflineOnlyWhatCannotGetOldStays() {
        assertEquals(
            listOf(
                Row(UeConversationState.NOT_CONNECTED, true, "MacBook Pro offline · 4m ago", "4m"),
                Row(UeConversationState.NOT_CONNECTED, true, "MacBook Pro offline · 4m ago", "4m"),
                Row(UeConversationState.FAILED, false, "Failed", "Failed"),
                Row(UeConversationState.UNREAD, false, "New reply", "New reply"),
                Row(UeConversationState.READ, true, "MacBook Pro offline · 4m ago", "4m"),
            ),
            rows(AppLanguage.ENGLISH, online = false),
        )
        assertEquals(
            listOf(
                Row(UeConversationState.NOT_CONNECTED, true, "MacBook Pro 离线 · 4 分钟前", "4 分钟前"),
                Row(UeConversationState.NOT_CONNECTED, true, "MacBook Pro 离线 · 4 分钟前", "4 分钟前"),
                Row(UeConversationState.FAILED, false, "失败", "失败"),
                Row(UeConversationState.UNREAD, false, "新回复", "新回复"),
                Row(UeConversationState.READ, true, "MacBook Pro 离线 · 4 分钟前", "4 分钟前"),
            ),
            rows(AppLanguage.ZH_HANS, online = false),
        )
        assertEquals("MacBook Pro 离线 · 4 分钟前", present(all, AppLanguage.ZH_HANS, online = false).offlineHostLabel)
        assertEquals("MacBook Pro offline · 4m ago", present(all, online = false).offlineHostLabel)
        assertTrue(present(all, online = false).isOffline)
    }

    @Test
    fun aFailureThatWasOpenedLosesItsDotAndStillDoesNotSayDone() {
        fun row(language: AppLanguage, online: Boolean) = present(listOf(failureSeen), language, online).rows.single()
            .let { Row(it.state, it.isGrey, it.compactSubtitle, it.trailingLabel) }
        assertEquals(Row(UeConversationState.READ, false, "Failed", "Failed"), row(AppLanguage.ENGLISH, online = true))
        assertEquals(Row(UeConversationState.READ, false, "失败", "失败"), row(AppLanguage.ZH_HANS, online = true))
        assertEquals(
            Row(UeConversationState.READ, true, "MacBook Pro offline · 4m ago", "4m"),
            row(AppLanguage.ENGLISH, online = false),
        )
        val widget = draw(present(listOf(failureSeen)), isWide = false)
        assertEquals("The word is as quiet as every word without a dot", colors.inkSecondary, widget.colorOf("Failed"))
    }

    @Test
    fun aRunWithoutStepsSaysThatItRuns() {
        val local = running.copy(totalSteps = 0)
        val cloud = local.copy(isCloud = true)
        fun words(summary: CascadeSummary, language: AppLanguage) =
            present(listOf(summary), language).rows.single().let { it.compactSubtitle to it.trailingLabel }
        assertEquals("Running" to "Running", words(local, AppLanguage.ENGLISH))
        assertEquals("运行中" to "运行中", words(local, AppLanguage.ZH_HANS))
        assertEquals("Running · Cloud" to "Running", words(cloud, AppLanguage.ENGLISH))
        assertEquals("运行中 · 云端" to "运行中", words(cloud, AppLanguage.ZH_HANS))
    }

    @Test
    fun whatNeedsYouComesFirstThenWhatRunsThenTheNewest() {
        val shown = present(all.reversed()).rows.map { it.cascadeId }
        assertEquals(listOf("cas-1", "cas-2", "cas-3"), shown)
    }

    @Test
    fun withoutAnyConversationItShowsThreeExamples() {
        fun examples(language: AppLanguage) =
            present(emptyList(), language).rows.map { Row(it.state, it.isGrey, it.compactSubtitle, it.trailingLabel) }
        assertEquals(
            listOf(
                Row(UeConversationState.NEEDS_YOU, false, "Needs approval", "Review"),
                Row(UeConversationState.RUNNING, false, "2/5 · Cloud", "2/5"),
                Row(UeConversationState.UNREAD, false, "New reply", "New reply"),
            ),
            examples(AppLanguage.ENGLISH),
        )
        assertEquals(
            listOf(
                Row(UeConversationState.NEEDS_YOU, false, "需要确认", "审批"),
                Row(UeConversationState.RUNNING, false, "2/5 · 云端", "2/5"),
                Row(UeConversationState.UNREAD, false, "新回复", "新回复"),
            ),
            examples(AppLanguage.ZH_HANS),
        )
        assertTrue("Archived ones are no reason for examples", present(listOf(read.copy(isArchived = true))).rows.isEmpty())
    }

    @Test
    fun noCommandAndNoReplyIsShown() {
        for (language in AppLanguage.entries) for (online in listOf(true, false)) for (summary in all) {
            val shown = present(listOf(summary), language, online).toString()
            assertFalse(shown, COMMAND in shown || REPLY in shown)
        }
    }

    /** The colour at a point of the mark's 24 grid, for a mark of 240 pixels. */
    private fun Bitmap.at(x: Float, y: Float): Int = getPixel((x * 10).toInt(), (y * 10).toInt())

    private fun assertColor(what: String, expected: Color, actual: Int, tolerance: Int = 6) {
        val wanted = expected.toArgb()
        val near = listOf(24, 16, 8, 0).all { abs((wanted ushr it and 0xFF) - (actual ushr it and 0xFF)) <= tolerance }
        assertTrue("$what: expected #%08X, was #%08X".format(wanted, actual), near)
    }

    @Test
    fun theMarkIsBlueAndGoldInEveryStateAndOnlyTheDotTellsWhich() {
        for (status in PocketIonBrandMarkStatus.entries) {
            val mark = GlanceBitmapCache.brandMark(context, sizeDp = 120f, status = status, isGrey = false)
            assertEquals(240, mark.width)
            assertColor("$status, bottom left", colors.brandRingStops.first().second, mark.at(6.2f, 17.8f))
            assertColor("$status, beside the gap", colors.brandRingStops.last().second, mark.at(19.43f, 8.53f), tolerance = 24)
            assertColor("$status, the prompt", colors.inkReading, mark.at(14f, 14.7f))
            val dot = status.dotColor(colors) ?: Color.Transparent
            assertColor("$status, the dot", dot, mark.at(UeSpec.Mark.DOT_X, UeSpec.Mark.DOT_Y))
            assertColor("$status, beside the dot", Color.Transparent, mark.at(19.35f, 5.54f))
        }
    }

    @Test
    fun withoutAConnectionTheMarkIsAllGrey() {
        for (status in PocketIonBrandMarkStatus.entries) {
            val mark = GlanceBitmapCache.brandMark(context, sizeDp = 120f, status = status, isGrey = true)
            for ((x, y) in listOf(6.2f to 17.8f, 6.2f to 6.2f, 19.43f to 8.53f, 14f to 14.7f)) {
                assertColor("$status, $x, $y", colors.inkSecondary, mark.at(x, y))
            }
            assertColor("$status, the gap", Color.Transparent, mark.at(UeSpec.Mark.DOT_X, UeSpec.Mark.DOT_Y))
        }
    }

    private class Preview(private val presentation: GlanceWidgetPresentation, private val isWide: Boolean) : GlanceAppWidget() {
        override val sizeMode: SizeMode = SizeMode.Single
        override suspend fun provideGlance(context: Context, id: GlanceId) = provideContent {
            if (isWide) AntigravityGlanceWide4x2(presentation) else AntigravityGlanceSmall2x2(presentation)
        }
    }

    /** The widget as the launcher builds it. */
    private fun draw(presentation: GlanceWidgetPresentation, isWide: Boolean): View {
        val size = if (isWide) DpSize(360.dp, 230.dp) else DpSize(170.dp, 170.dp)
        val views = runBlocking { Preview(presentation, isWide).compose(context, size = size) }
        return layOut(views, size)
    }

    private fun layOut(views: RemoteViews, size: DpSize): View {
        val density = context.resources.displayMetrics.density
        val width = (size.width.value * density).toInt()
        val height = (size.height.value * density).toInt()
        val frame = FrameLayout(context)
        frame.addView(views.apply(context, frame), FrameLayout.LayoutParams(width, height))
        frame.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        frame.layout(0, 0, width, height)
        return frame
    }

    private fun View.all(): List<View> =
        listOf(this) + if (this is ViewGroup) (0 until childCount).flatMap { getChildAt(it).all() } else emptyList()

    private fun View.texts(): List<String> = all().filterIsInstance<TextView>().map { it.text.toString() }

    private fun View.colorOf(text: String): Color =
        Color(all().filterIsInstance<TextView>().last { it.text.toString() == text }.currentTextColor)

    @Test
    fun aWordHasTheColourOfItsDot() {
        val quiet = colors.inkSecondary
        val online = listOf(colors.slotAmber, quiet, colors.slotCoral, colors.slotEmerald, quiet)
        val offline = listOf(quiet, quiet, colors.slotCoral, colors.slotEmerald, quiet)
        for ((isOnline, expected) in listOf(true to online, false to offline)) {
            all.zip(expected).forEach { (summary, color) ->
                val presentation = present(listOf(summary), online = isOnline)
                val row = presentation.rows.single()
                assertEquals("2x2, $row", color, draw(presentation, isWide = false).colorOf(row.compactSubtitle))
                // Only what needs you has a button, and a button has its own ink.
                val right = if (row.state == UeConversationState.NEEDS_YOU) colors.monochromeCtaForeground else color
                assertEquals("4x2, $row", right, draw(presentation, isWide = true).colorOf(row.trailingLabel))
            }
        }
    }

    @Test
    fun talkBackHearsTheNameOnceAndTheButton() {
        fun said(isWide: Boolean, language: AppLanguage) = draw(present(all, language), isWide).all()
            .filterIsInstance<ImageView>().mapNotNull { it.contentDescription?.toString() }.filter { it.isNotEmpty() }
        assertEquals(listOf("PocketIon"), said(isWide = false, AppLanguage.ENGLISH))
        assertEquals(listOf("PocketIon", "New conversation"), said(isWide = true, AppLanguage.ENGLISH))
        assertEquals(listOf("PocketIon", "新建对话"), said(isWide = true, AppLanguage.ZH_HANS))
    }

    @Test
    fun withNothingToShowItSaysHowToStart() {
        val archived = listOf(read.copy(isArchived = true))
        assertTrue("Ready" in draw(present(archived), isWide = false).texts())
        assertTrue("Tap + to start a conversation" in draw(present(archived), isWide = true).texts())
        assertTrue("就绪" in draw(present(archived, AppLanguage.ZH_HANS), isWide = false).texts())
        assertTrue("轻点 + 开始对话" in draw(present(archived, AppLanguage.ZH_HANS), isWide = true).texts())
    }

    private fun picture(name: String, presentation: GlanceWidgetPresentation) {
        for (isWide in listOf(false, true)) {
            val view = draw(presentation, isWide)
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            bitmap.captureRoboImage("build/outputs/android_ue/WIDGET_${if (isWide) "4x2" else "2x2"}_$name.png")
        }
    }

    @Test
    fun pictures() {
        picture("EXAMPLES", present(emptyList()))
        picture("NEEDS_YOU", present(listOf(needsYou, failed, unread)))
        picture("NEEDS_YOU_ZH", present(listOf(needsYou, failed, unread), AppLanguage.ZH_HANS))
        picture("RUNNING", present(listOf(running, read, unread)))
        picture("UNREAD", present(listOf(unread)))
        picture("FAILED", present(listOf(failed)))
        picture("OFFLINE", present(listOf(needsYou, unread, read), online = false))
        picture("OFFLINE_ZH", present(listOf(needsYou, unread, read), AppLanguage.ZH_HANS, online = false))
        picture("EMPTY", present(listOf(read.copy(isArchived = true))))
    }

    @Test
    @Config(qualifiers = "en-w412dp-h915dp-xhdpi", fontScale = 2f)
    fun withLargeTextTheWordOfTheStateStillFits() {
        for (summary in all) {
            val presentation = present(listOf(summary))
            val word = presentation.rows.single().compactSubtitle
            val widget = draw(presentation, isWide = false)
            val text = widget.all().filterIsInstance<TextView>().last { it.text.toString() == word }
            val visible = Rect()
            assertTrue(word, text.getGlobalVisibleRect(visible))
            assertEquals("$word is cut off", text.height, visible.height())
            assertTrue(word, text.height >= text.layout.height)
        }
        picture("LARGE_TEXT", present(listOf(needsYou, running, unread)))
        picture("LARGE_TEXT_ZH", present(listOf(needsYou, failed, unread), AppLanguage.ZH_HANS))
    }

    /** Chinese letters are taller, so they are the first to be cut off by the button. */
    @Test
    @Config(qualifiers = "en-w412dp-h915dp-xhdpi", fontScale = 2f)
    fun withLargeTextTheWordInTheButtonIsNotCutOff() {
        for (language in AppLanguage.entries) for (summary in all) {
            val presentation = present(listOf(summary), language)
            val word = presentation.rows.single().trailingLabel
            val text = draw(presentation, isWide = true).all().filterIsInstance<TextView>().last { it.text.toString() == word }
            assertTrue("$word has ${text.height}, needs ${text.layout.height}", text.height >= text.layout.height)
        }
    }

    private companion object {
        const val NOW_MS = 1_790_000_000_000L
        const val COMMAND = "vegeta attack -rate=2000/s"
        const val REPLY = "The limiter now falls back to memory"
    }
}
