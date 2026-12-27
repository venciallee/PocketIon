package dev.antigravity.android.ui.liveprogress

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import dev.antigravity.android.AppGraph
import dev.antigravity.android.MainActivity
import dev.antigravity.android.core.platform.AndroidLiveUpdateBuilder
import dev.antigravity.android.core.ui.components.PocketIonBrandMarkStatus
import dev.antigravity.android.core.ui.components.brandMarkStatus
import dev.antigravity.android.core.ui.components.brandRingShader
import dev.antigravity.android.core.ui.components.dotColor
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.ui.time.PageNow
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.UeConversationState
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.conversationState
import dev.antigravity.shared.model.hasGreyMark
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class GlanceSegmentPosition {
    SINGLE,
    TOP,
    MIDDLE,
    BOTTOM,
}

internal data class GlanceWidgetRowModel(
    val cascadeId: String,
    val title: String,
    val compactSubtitle: String,
    val trailingLabel: String,
    val state: UeConversationState,
    /** The computer can't be reached and the state could be old: grey mark, no dot. */
    val isGrey: Boolean,
)

internal data class GlanceWidgetPresentation(
    val rows: List<GlanceWidgetRowModel>,
    val isOffline: Boolean,
    val offlineHostLabel: String?,
    val language: AppLanguage,
)

/**
 * Pure Kotlin presentation mapper for [AntigravityAgentsGlanceWidget] (Board 143):
 * - The first three in the order of the states (needs you, running, failed, unread, read), then the newest, as on the
 *   iPhone and in the live queue.
 * - Never includes raw shell commands or tool arguments (titles + step counts only).
 * - Without a connection a row says `"<HostName> offline · 4m ago"` on a grey mark: since when the computer is offline
 *   ([offlineSinceMs]), not when the conversation last changed. Without that time only the words. A failure and a new
 *   reply can't get old, so they keep their dot, word and colour, and their place beside what is connected.
 */
internal fun buildGlanceWidgetPresentation(
    summaries: List<CascadeSummary>,
    isHostOnline: (CascadeSummary) -> Boolean,
    isUnsentDraft: (CascadeSummary) -> Boolean,
    offlineSinceMs: (CascadeSummary) -> Long?,
    nowMs: Long,
    utcOffsetSeconds: Int,
    language: AppLanguage,
    fallbackHostName: String? = null,
): GlanceWidgetPresentation {
    val now = PageNow(nowMs, utcOffsetSeconds)
    val nonArchived = summaries.filter { summary ->
        !summary.isArchived && !isUnsentDraft(summary)
    }
    if (nonArchived.isEmpty()) {
        return GlanceWidgetPresentation(
            rows = emptyList(),
            isOffline = false,
            offlineHostLabel = null,
            language = language,
        )
    }

    val allOffline = nonArchived.none(isHostOnline)
    // Beside a computer that is connected, the others keep only what can't get old.
    val candidates = if (allOffline) {
        nonArchived
    } else {
        nonArchived.filter { isHostOnline(it) || it.conversationState(isConnected = false).accent != null }
    }

    val ordered = candidates
        .sortedWith(compareBy<CascadeSummary> { it.conversationState() }.thenByDescending { it.updatedAtEpochMs })
        .take(3)

    val rows = ordered.map { summary ->
        val online = isHostOnline(summary)
        val state = summary.conversationState(isConnected = online)
        glanceRow(
            cascadeId = summary.cascadeId,
            title = summary.title.ifBlank { language.t("Conversation", "对话") },
            state = state,
            isGrey = state.hasGreyMark(isConnected = online),
            stepRatio = if (summary.totalSteps > 0) {
                "${summary.currentStepIndex.coerceIn(0, summary.totalSteps)}/${summary.totalSteps}"
            } else {
                null
            },
            isCloud = summary.isCloud,
            hostName = summary.originHostName?.takeIf { it.isNotBlank() }
                ?: fallbackHostName?.takeIf { it.isNotBlank() },
            offlineSinceMs = offlineSinceMs(summary),
            now = now,
            isFailure = summary.status == CortexStepStatus.ERROR,
            language = language,
        )
    }

    val offlineHost = if (allOffline) {
        ordered.firstOrNull()?.let { first ->
            val host = first.originHostName?.takeIf { it.isNotBlank() }
                ?: fallbackHostName
            offlineLine(host, offlineSinceMs(first), now, language)
        }
    } else {
        null
    }

    return GlanceWidgetPresentation(
        rows = rows,
        isOffline = allOffline,
        offlineHostLabel = offlineHost,
        language = language,
    )
}

/** One row and its words: the second line of the 2×2 widget and the right side of a row in the 4×2 one. */
private fun glanceRow(
    cascadeId: String,
    title: String,
    state: UeConversationState,
    isGrey: Boolean,
    stepRatio: String?,
    isCloud: Boolean,
    hostName: String?,
    offlineSinceMs: Long?,
    now: PageNow,
    isFailure: Boolean,
    language: AppLanguage,
): GlanceWidgetRowModel {
    val cloud = UeWords.cloud(language)
    val host = if (isCloud) cloud else ComputerWords.label(hostName, language)
    val (compactSubtitle, trailingLabel) = when {
        isGrey -> offlineLine(if (isCloud) cloud else hostName, offlineSinceMs, now, language) to now.ago(offlineSinceMs, language).orEmpty()
        state == UeConversationState.NEEDS_YOU -> state.word(language).orEmpty() to UeWords.review(language)
        state == UeConversationState.RUNNING -> {
            val progress = stepRatio ?: UeConversationState.RUNNING.voice(language).orEmpty()
            val place = if (isCloud) cloud else host.takeIf { stepRatio != null }
            listOfNotNull(progress, place).joinToString(" · ") to progress
        }
        // Opening a failed conversation puts the dot out. It still didn't get done.
        isFailure -> UeConversationState.FAILED.word(language).orEmpty().let { it to it }
        else -> (state.word(language) ?: UeWords.finished(language)).let { it to it }
    }
    return GlanceWidgetRowModel(
        cascadeId = cascadeId,
        title = title,
        compactSubtitle = compactSubtitle,
        trailingLabel = trailingLabel,
        state = state,
        isGrey = isGrey,
    )
}

private fun offlineLine(host: String?, sinceMs: Long?, now: PageNow, language: AppLanguage): String =
    now.after(ComputerWords.isOffline(host, language), sinceMs, language)

/** The word of a state that has a dot is in the dot's colour. Everything else is quiet. */
internal fun UeConversationState.widgetInk(colors: AntigravityExtendedColors): Color =
    brandMarkStatus.dotColor(colors) ?: colors.inkSecondary

/**
 * Jetpack Glance home-screen widget (Board 143 · `143_小组件_iOS_Android_Glance.html` / `v2-widgets.png`):
 * - Responsive `2×2` (`170×170dp`, single most-urgent conversation) and `4×2` (`360×230dp`, header +
 *   `+` new conversation button + 3-row M3 Expressive segmented card stack).
 * - Dynamic color OFF: locked to PocketIon v2 Obsidian dark tokens (`#1B1C1E` container `28dp` corners,
 *   `#222326` segmented rows `16/4dp` corners, `#F4F5F6/#08090A` monochrome `Review` CTA only on waiting).
 * - Privacy-safe: commands never appear on widgets — only titles and step counts; tapping any row
 *   deep-links directly to `pocketion://cascade/<id>`.
 */
class AntigravityAgentsGlanceWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(SIZE_2X2, SIZE_4X2),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val first = currentPresentation(context)
        // Glance calls this once for a session of up to a minute, and an update in that time only draws again.
        // So every update reads the conversations anew, or a reply that was just read would keep its dot.
        val current = updates.map { currentPresentation(context) }

        provideContent {
            // A widget has no lifecycle owner to follow. Glance ends the composition itself when the session is over.
            // ui-perf-allow: android-raw-collect-as-state
            val presentation by current.collectAsState(initial = first)
            GlanceTheme {
                val size = LocalSize.current
                if (size.width < WIDE_BREAKPOINT_WIDTH) {
                    AntigravityGlanceSmall2x2(presentation = presentation)
                } else {
                    AntigravityGlanceWide4x2(presentation = presentation)
                }
            }
        }
    }

    private suspend fun currentPresentation(context: Context): GlanceWidgetPresentation {
        val coordinator = runCatching { AppGraph.coordinator(context) }.getOrNull()
        if (coordinator != null) AppGraph.awaitSavedConversations(context)
        val now = PageNow.read()
        return buildGlanceWidgetPresentation(
            summaries = coordinator?.syncState?.value?.summaries.orEmpty(),
            isHostOnline = { summary ->
                coordinator == null || coordinator.isVerificationMode || coordinator.isHostOnlineForSummary(summary)
            },
            isUnsentDraft = { summary ->
                coordinator != null && coordinator.isUnsentLocalNewConversation(summary.cascadeId)
            },
            offlineSinceMs = { summary ->
                coordinator?.let { HostOfflineTimes.sinceMs(context, it.connectionState.value, summary) }
            },
            nowMs = now.nowMs,
            utcOffsetSeconds = now.utcOffsetSeconds,
            language = AndroidNotificationDispatcher.preferredLanguage(context),
            fallbackHostName = coordinator?.connectionState?.value?.activeHost?.hostname,
        )
    }

    companion object {
        private val SIZE_2X2 = DpSize(170.dp, 170.dp)
        private val SIZE_4X2 = DpSize(360.dp, 230.dp)
        private val WIDE_BREAKPOINT_WIDTH = 250.dp

        /** Counts the updates, so that a widget that is being drawn already hears of the next one. */
        private val updates = MutableStateFlow(0)

        /** One update after the other. Guards [plan] and [laterUpdate]. */
        private val updating = Mutex()
        private var plan = WidgetUpdatePlan()
        private var laterUpdate: Job? = null

        /**
         * Draws every widget on the Home Screen again if what it shows has changed: another state at once, progress when
         * its turn comes ([WidgetUpdatePlan]). It runs in the scope of the app, because the last change often comes from
         * a service or a page that ends right after it.
         */
        fun updateAllWidgets(context: Context): Job {
            val appContext = context.applicationContext
            return AppGraph.appScope.launch { update(appContext, isItsTurn = false) }
        }

        private suspend fun update(context: Context, isItsTurn: Boolean) {
            updating.withLock {
                val widget = AntigravityAgentsGlanceWidget()
                val next = widget.currentPresentation(context)
                val waitMs = if (isItsTurn) 0L else plan.waitMs(next, SystemClock.elapsedRealtime())
                if (waitMs > 0L) {
                    if (laterUpdate?.isActive != true) {
                        laterUpdate = AppGraph.appScope.launch {
                            delay(waitMs)
                            update(context, isItsTurn = true)
                        }
                    }
                    return@withLock
                }
                if (!isItsTurn) laterUpdate?.cancel()
                laterUpdate = null
                updates.update { it + 1 }
                widget.updateAll(context)
                plan = plan.showing(next, SystemClock.elapsedRealtime())
            }
        }
    }
}

private const val ONE_LINE_TITLE_FONT_SCALE = 1.5f

/** With large text two lines of title would push the word below out of the 2×2 widget. */
private fun titleLines(context: Context): Int =
    if (context.resources.configuration.fontScale > ONE_LINE_TITLE_FONT_SCALE) 1 else 2

private val PILL_HEIGHT = 30.dp
private const val PILL_MAX_GROWTH = 1.4f

/** The button grows with the text, or its word is cut off. The limit leaves air around it in its row of 48 dp. */
private fun pillHeight(context: Context): Dp =
    PILL_HEIGHT * context.resources.configuration.fontScale.coerceIn(1f, PILL_MAX_GROWTH)

@Composable
internal fun AntigravityGlanceSmall2x2(presentation: GlanceWidgetPresentation) {
    val context = LocalContext.current
    val colors = AntigravityDesignTokens.extendedColors(darkTheme = true)
    val spacing = AntigravityDesignTokens.Spacing
    val radii = AntigravityDesignTokens.Radii
    val primary = presentation.rows.firstOrNull()

    val clickIntent = if (primary != null) {
        buildCascadeDeepLinkIntent(context, primary.cascadeId)
    } else {
        buildNewConversationIntent(context)
    }

    val titleText = primary?.title ?: "PocketIon"
    val subtitleText = primary?.compactSubtitle
        ?: presentation.offlineHostLabel
        ?: presentation.language.t("Ready", "就绪")
    val markBitmap = GlanceBitmapCache.brandMark(
        context = context,
        sizeDp = 30f,
        status = primary?.state?.brandMarkStatus ?: PocketIonBrandMarkStatus.NONE,
        isGrey = primary?.isGrey ?: presentation.isOffline,
    )

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(radii.xxl28)
            .background(colors.surfaceElevated)
            .clickable(actionStartActivity(clickIntent))
            .padding(spacing.s16),
    ) {
        Box(
            modifier = GlanceModifier
                .size(spacing.s48)
                .cornerRadius(radii.lg16)
                .background(colors.tonalButtonBackground),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                provider = ImageProvider(markBitmap),
                contentDescription = "PocketIon",
                modifier = GlanceModifier.size(30.dp),
            )
        }

        Spacer(modifier = GlanceModifier.defaultWeight())

        Text(
            text = titleText,
            style = TextStyle(
                color = ColorProvider(colors.inkReading),
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = titleLines(context),
        )
        Spacer(modifier = GlanceModifier.height(spacing.s6))
        Text(
            text = subtitleText,
            style = TextStyle(
                color = ColorProvider(primary?.state?.widgetInk(colors) ?: colors.inkSecondary),
                fontSize = 13.sp,
                fontWeight = if (primary?.state == UeConversationState.NEEDS_YOU) FontWeight.Medium else FontWeight.Normal,
            ),
            maxLines = 1,
        )
    }
}

@Composable
internal fun AntigravityGlanceWide4x2(presentation: GlanceWidgetPresentation) {
    val context = LocalContext.current
    val colors = AntigravityDesignTokens.extendedColors(darkTheme = true)
    val spacing = AntigravityDesignTokens.Spacing
    val radii = AntigravityDesignTokens.Radii

    val headerMark = GlanceBitmapCache.brandMark(
        context = context,
        sizeDp = 16f,
        status = PocketIonBrandMarkStatus.NONE,
        isGrey = presentation.isOffline,
    )
    val plusIcon = GlanceBitmapCache.plusGlyph(
        context = context,
        sizeDp = 18f,
        tintArgb = colors.inkReading.toArgb(),
    )

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(radii.xxl28)
            .background(colors.surfaceElevated)
            .padding(spacing.s14),
    ) {
        // Header row (32dp height: 16dp open-ring mark + "PocketIon" + 32dp circular "+" button)
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .height(spacing.s32)
                .padding(horizontal = spacing.s4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                provider = ImageProvider(headerMark),
                contentDescription = "PocketIon",
                modifier = GlanceModifier.size(spacing.s16),
            )
            Spacer(modifier = GlanceModifier.width(spacing.s8))
            Text(
                text = presentation.offlineHostLabel ?: "PocketIon",
                style = TextStyle(
                    color = ColorProvider(
                        if (presentation.isOffline) colors.inkSecondary else colors.inkReading,
                    ),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
            Box(
                modifier = GlanceModifier
                    .size(spacing.s32)
                    .cornerRadius(radii.lg16)
                    .background(colors.tonalButtonBackground)
                    .clickable(actionStartActivity(buildNewConversationIntent(context))),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(plusIcon),
                    contentDescription = UeWords.newConversation(presentation.language),
                    modifier = GlanceModifier.size(18.dp),
                )
            }
        }

        Spacer(modifier = GlanceModifier.height(spacing.s6))

        val visibleRows = presentation.rows.take(3)
        if (visibleRows.isEmpty()) {
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight()
                    .cornerRadius(radii.lg16)
                    .background(colors.surfacePopover)
                    .clickable(actionStartActivity(buildNewConversationIntent(context)))
                    .padding(horizontal = spacing.s16),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = presentation.language.t("Tap + to start a conversation", "点击 + 开始对话"),
                    style = TextStyle(
                        color = ColorProvider(colors.inkSecondary),
                        fontSize = 14.sp,
                    ),
                    maxLines = 1,
                )
            }
        } else {
            visibleRows.forEachIndexed { index, row ->
                val position = when {
                    visibleRows.size == 1 -> GlanceSegmentPosition.SINGLE
                    index == 0 -> GlanceSegmentPosition.TOP
                    index == visibleRows.lastIndex -> GlanceSegmentPosition.BOTTOM
                    else -> GlanceSegmentPosition.MIDDLE
                }
                val rowBg = GlanceBitmapCache.segmentedRowBackground(
                    context = context,
                    position = position,
                    fillArgb = colors.surfacePopover.toArgb(),
                )
                val rowMark = GlanceBitmapCache.brandMark(
                    context = context,
                    sizeDp = 22f,
                    status = row.state.brandMarkStatus,
                    isGrey = row.isGrey,
                )
                val rowIntent = buildCascadeDeepLinkIntent(context, row.cascadeId)

                Box(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .height(spacing.s48)
                        .clickable(actionStartActivity(rowIntent)),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Image(
                        provider = ImageProvider(rowBg),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = GlanceModifier.fillMaxSize(),
                    )
                    Row(
                        modifier = GlanceModifier
                            .fillMaxSize()
                            .padding(horizontal = spacing.s12),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(
                            provider = ImageProvider(rowMark),
                            contentDescription = null,
                            modifier = GlanceModifier.size(22.dp),
                        )
                        Spacer(modifier = GlanceModifier.width(spacing.s12))
                        Text(
                            text = row.title,
                            style = TextStyle(
                                color = ColorProvider(colors.inkReading),
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Normal,
                            ),
                            maxLines = 1,
                            modifier = GlanceModifier.defaultWeight(),
                        )
                        if (row.trailingLabel.isNotEmpty()) {
                            Spacer(modifier = GlanceModifier.width(spacing.s8))
                        }
                        if (row.state == UeConversationState.NEEDS_YOU) {
                            // Board 143 + Board 001: ONLY "needs you" gets a button, monochrome white pill
                            Box(
                                modifier = GlanceModifier
                                    .height(pillHeight(context))
                                    .cornerRadius(pillHeight(context) / 2)
                                    .background(colors.monochromeCtaBackground)
                                    .clickable(actionStartActivity(rowIntent))
                                    .padding(horizontal = spacing.s12),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = row.trailingLabel,
                                    style = TextStyle(
                                        color = ColorProvider(colors.monochromeCtaForeground),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    maxLines = 1,
                                )
                            }
                        } else if (row.trailingLabel.isNotEmpty()) {
                            Text(
                                text = row.trailingLabel,
                                style = TextStyle(
                                    color = ColorProvider(row.state.widgetInk(colors)),
                                    fontSize = 12.5.sp,
                                ),
                                maxLines = 1,
                            )
                        }
                    }
                }
                if (index < visibleRows.lastIndex) {
                    Spacer(modifier = GlanceModifier.height(spacing.s2))
                }
            }
        }
    }
}

private fun buildCascadeDeepLinkIntent(context: Context, cascadeId: String): Intent =
    Intent(
        Intent.ACTION_VIEW,
        Uri.parse("pocketion://cascade/$cascadeId"),
        context,
        MainActivity::class.java,
    ).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(AndroidLiveUpdateBuilder.EXTRA_CASCADE_ID, cascadeId)
    }

private fun buildNewConversationIntent(context: Context): Intent =
    Intent(
        Intent.ACTION_VIEW,
        Uri.parse("pocketion://new"),
        context,
        MainActivity::class.java,
    ).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

/**
 * Lightweight density-aware Bitmap cache for Glance `ImageProvider` assets that Glance 1.1.1
 * cannot express natively (asymmetric M3 segmented card corners `16dp/4dp`, the mark with its gradient and dot, and a
 * crisp `+` glyph).
 */
internal object GlanceBitmapCache {
    private val cache = HashMap<String, Bitmap>()

    /** The same drawing as `PocketIonBrandMark`, in the dark colours. [isGrey]: not connected, one colour and no dot. */
    @Synchronized
    fun brandMark(
        context: Context,
        sizeDp: Float,
        status: PocketIonBrandMarkStatus,
        isGrey: Boolean,
    ): Bitmap {
        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        val key = "mark_${sizeDp}_${status.name}_${isGrey}_${(density * 10).roundToInt()}"
        cache[key]?.takeIf { !it.isRecycled }?.let { return it }

        val colors = AntigravityDesignTokens.extendedColors(darkTheme = true)
        val px = (sizeDp * density).roundToInt().coerceAtLeast(16)
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scale = px / UeSpec.Mark.GRID

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = UeSpec.Mark.LINE * scale
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = (if (isGrey) colors.inkSecondary else colors.inkReading).toArgb()
        }

        val center = px / 2f
        val radius = UeSpec.Mark.RADIUS * scale
        val ring = RectF(center - radius, center - radius, center + radius, center + radius)
        if (!isGrey) strokePaint.shader = brandRingShader(size = px.toFloat(), stops = colors.brandRingStops)
        canvas.drawArc(ring, UeSpec.Mark.START, UeSpec.Mark.SWEEP, false, strokePaint)
        strokePaint.shader = null

        // Terminal prompt `>_`
        val chevron = Path().apply {
            moveTo(8.7f * scale, 9.5f * scale)
            lineTo(11.2f * scale, 12.0f * scale)
            lineTo(8.7f * scale, 14.5f * scale)
        }
        canvas.drawPath(chevron, strokePaint)
        canvas.drawLine(12.6f * scale, 14.7f * scale, 15.6f * scale, 14.7f * scale, strokePaint)

        val dotColor = if (isGrey) null else status.dotColor(colors)
        if (dotColor != null) {
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = dotColor.toArgb()
            }
            canvas.drawCircle(
                UeSpec.Mark.DOT_X * scale,
                UeSpec.Mark.DOT_Y * scale,
                UeSpec.Mark.DOT / 2f * scale,
                dotPaint,
            )
        }

        cache[key] = bitmap
        return bitmap
    }

    @Synchronized
    fun plusGlyph(
        context: Context,
        sizeDp: Float,
        tintArgb: Int,
    ): Bitmap {
        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        val key = "plus_${sizeDp}_${tintArgb}_${(density * 10).roundToInt()}"
        cache[key]?.takeIf { !it.isRecycled }?.let { return it }

        val px = (sizeDp * density).roundToInt().coerceAtLeast(16)
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scale = px / 24f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * scale
            strokeCap = Paint.Cap.ROUND
            color = tintArgb
        }
        canvas.drawLine(12f * scale, 5f * scale, 12f * scale, 19f * scale, paint)
        canvas.drawLine(5f * scale, 12f * scale, 19f * scale, 12f * scale, paint)

        cache[key] = bitmap
        return bitmap
    }

    @Synchronized
    fun segmentedRowBackground(
        context: Context,
        position: GlanceSegmentPosition,
        fillArgb: Int,
    ): Bitmap {
        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        val key = "seg_${position.name}_${fillArgb}_${(density * 10).roundToInt()}"
        cache[key]?.takeIf { !it.isRecycled }?.let { return it }

        val widthPx = (332f * density).roundToInt().coerceAtLeast(240)
        val heightPx = (48f * density).roundToInt().coerceAtLeast(48)
        val rOuter = 16f * density
        val rInner = 4f * density

        val radii = when (position) {
            GlanceSegmentPosition.SINGLE -> floatArrayOf(rOuter, rOuter, rOuter, rOuter, rOuter, rOuter, rOuter, rOuter)
            GlanceSegmentPosition.TOP -> floatArrayOf(rOuter, rOuter, rOuter, rOuter, rInner, rInner, rInner, rInner)
            GlanceSegmentPosition.MIDDLE -> floatArrayOf(rInner, rInner, rInner, rInner, rInner, rInner, rInner, rInner)
            GlanceSegmentPosition.BOTTOM -> floatArrayOf(rInner, rInner, rInner, rInner, rOuter, rOuter, rOuter, rOuter)
        }

        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = fillArgb
        }
        val path = Path().apply {
            addRoundRect(RectF(0f, 0f, widthPx.toFloat(), heightPx.toFloat()), radii, Path.Direction.CW)
        }
        canvas.drawPath(path, paint)

        cache[key] = bitmap
        return bitmap
    }
}

class AntigravityAgentsGlanceReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AntigravityAgentsGlanceWidget()
}
