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
import androidx.compose.ui.graphics.toArgb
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
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.ui.time.PageNow
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.LiveProgressPhase
import dev.antigravity.shared.model.UeWords
import kotlin.math.roundToInt

internal enum class GlanceRowStatus {
    NEEDS_YOU,
    RUNNING,
    DONE,
    OFFLINE,
}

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
    val status: GlanceRowStatus,
)

internal data class GlanceWidgetPresentation(
    val rows: List<GlanceWidgetRowModel>,
    val isOffline: Boolean,
    val offlineHostLabel: String?,
    val language: AppLanguage = AppLanguage.ENGLISH,
)

/**
 * Pure Kotlin presentation mapper for [AntigravityAgentsGlanceWidget] (Board 143):
 * - Sorts by urgency (`WAITING`/`BLOCKED` -> `IN_PROGRESS`/`PENDING` -> recency), taking top 3.
 * - Never includes raw shell commands or tool arguments (titles + step counts only).
 * - Preserves offline host visibility with grey ring + `"<HostName> offline · 4m ago"`: since when the computer is offline
 *   ([offlineSinceMs]), not when the conversation last changed. Without that time only the words.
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
    fun offlineLine(host: String, summary: CascadeSummary): String =
        now.after(language.t("$host offline", "$host 离线"), offlineSinceMs(summary), language)
    val nonArchived = summaries.filter { summary ->
        !summary.isArchived && !isUnsentDraft(summary)
    }
    if (nonArchived.isEmpty()) {
        if (summaries.isEmpty()) {
            val demoRows = defaultLiveProgressSpecSnapshot().multiAgentItems.take(3).map { item ->
                val status = when (item.phase) {
                    LiveProgressPhase.WAITING_APPROVAL -> GlanceRowStatus.NEEDS_YOU
                    LiveProgressPhase.RUNNING -> GlanceRowStatus.RUNNING
                    LiveProgressPhase.COMPLETED,
                    LiveProgressPhase.UNREAD,
                    LiveProgressPhase.FAILED,
                    -> GlanceRowStatus.DONE
                }
                GlanceWidgetRowModel(
                    cascadeId = item.id,
                    title = item.title,
                    compactSubtitle = when (status) {
                        GlanceRowStatus.NEEDS_YOU -> language.t("Needs approval", "需要确认")
                        GlanceRowStatus.RUNNING -> item.subtitle
                        GlanceRowStatus.DONE -> language.t("Done", "已完成")
                        GlanceRowStatus.OFFLINE -> UeWords.offline(language)
                    },
                    trailingLabel = when (status) {
                        GlanceRowStatus.NEEDS_YOU -> language.t("Review", "审批")
                        GlanceRowStatus.RUNNING -> item.trailingLabel
                        GlanceRowStatus.DONE -> language.t("Done", "已完成")
                        GlanceRowStatus.OFFLINE -> UeWords.offline(language)
                    },
                    status = status,
                )
            }
            return GlanceWidgetPresentation(rows = demoRows, isOffline = false, offlineHostLabel = null, language = language)
        }
        return GlanceWidgetPresentation(rows = emptyList(), isOffline = false, offlineHostLabel = null, language = language)
    }

    val onlineSummaries = nonArchived.filter(isHostOnline)
    val allOffline = onlineSummaries.isEmpty()
    val candidates = if (allOffline) nonArchived else onlineSummaries

    val ordered = candidates
        .sortedWith(
            compareByDescending<CascadeSummary> {
                it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED
            }.thenByDescending {
                it.isEffectivelyRunning
            }.thenByDescending { it.updatedAtEpochMs },
        )
        .take(3)

    val rows = ordered.map { summary ->
        val online = isHostOnline(summary)
        val status = when {
            !online -> GlanceRowStatus.OFFLINE
            summary.status == CortexStepStatus.WAITING || summary.status == CortexStepStatus.BLOCKED ->
                GlanceRowStatus.NEEDS_YOU
            summary.isEffectivelyRunning ->
                GlanceRowStatus.RUNNING
            else -> GlanceRowStatus.DONE
        }
        val stepRatio = if (summary.totalSteps > 0) {
            "${summary.currentStepIndex.coerceIn(0, summary.totalSteps)}/${summary.totalSteps}"
        } else {
            null
        }
        val hostLabel = summary.originHostName?.takeIf { it.isNotBlank() }
            ?: fallbackHostName?.takeIf { it.isNotBlank() }
            ?: if (summary.isCloud) language.t("Cloud", "云端") else language.t("Computer", "电脑")

        val compactSubtitle = when (status) {
            GlanceRowStatus.NEEDS_YOU -> language.t("Needs approval", "需要确认")
            GlanceRowStatus.RUNNING -> when {
                stepRatio != null && summary.isCloud -> language.t("$stepRatio · Cloud", "$stepRatio · 云端")
                stepRatio != null -> "$stepRatio · $hostLabel"
                summary.isCloud -> language.t("Running · Cloud", "运行中 · 云端")
                else -> language.t("Running", "运行中")
            }
            GlanceRowStatus.DONE -> language.t("Done", "已完成")
            GlanceRowStatus.OFFLINE -> offlineLine(hostLabel, summary)
        }
        val trailingLabel = when (status) {
            GlanceRowStatus.NEEDS_YOU -> language.t("Review", "审批")
            GlanceRowStatus.RUNNING -> stepRatio ?: language.t("Running", "运行中")
            GlanceRowStatus.DONE -> language.t("Done", "已完成")
            GlanceRowStatus.OFFLINE -> now.ago(offlineSinceMs(summary), language).orEmpty()
        }
        GlanceWidgetRowModel(
            cascadeId = summary.cascadeId,
            title = summary.title.ifBlank { language.t("Conversation", "对话") },
            compactSubtitle = compactSubtitle,
            trailingLabel = trailingLabel,
            status = status,
        )
    }

    val offlineHost = if (allOffline) {
        ordered.firstOrNull()?.let { first ->
            val host = first.originHostName?.takeIf { it.isNotBlank() }
                ?: fallbackHostName?.takeIf { it.isNotBlank() }
                ?: language.t("Computer", "电脑")
            offlineLine(host, first)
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
        val coordinator = runCatching { AppGraph.coordinator(context) }.getOrNull()
        val summaries = coordinator?.syncState?.value?.summaries.orEmpty()
        val activeHostName = coordinator?.connectionState?.value?.activeHost?.hostname
        val language = coordinator?.settingsStore?.state?.value?.appearance?.language ?: AppLanguage.ENGLISH

        provideContent {
            // Read here, so that the times are right whenever the widget is drawn. It is drawn when the app
            // updates it, and otherwise only every 30 minutes.
            val now = PageNow.read()
            val presentation = buildGlanceWidgetPresentation(
                summaries = summaries,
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
                language = language,
                fallbackHostName = activeHostName,
            )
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

    companion object {
        private val SIZE_2X2 = DpSize(170.dp, 170.dp)
        private val SIZE_4X2 = DpSize(360.dp, 230.dp)
        private val WIDE_BREAKPOINT_WIDTH = 250.dp
        private const val MIN_UPDATE_INTERVAL_MS = 1_500L

        @Volatile
        private var lastUpdateElapsedMs: Long = 0L

        /**
         * Refreshes all active home-screen Glance widgets from the Live Update stream (Board 143),
         * throttled to prevent redundant RemoteViews redraws during rapid streaming updates.
         */
        suspend fun updateAllWidgets(context: Context, force: Boolean = false) {
            val now = SystemClock.elapsedRealtime()
            if (!force && (now - lastUpdateElapsedMs) < MIN_UPDATE_INTERVAL_MS) return
            lastUpdateElapsedMs = now
            runCatching {
                AntigravityAgentsGlanceWidget().updateAll(context.applicationContext)
            }
        }
    }
}

@Composable
private fun AntigravityGlanceSmall2x2(presentation: GlanceWidgetPresentation) {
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

    val status = primary?.status ?: if (presentation.isOffline) GlanceRowStatus.OFFLINE else GlanceRowStatus.RUNNING
    val titleText = primary?.title ?: "PocketIon"
    val subtitleText = primary?.compactSubtitle ?: presentation.offlineHostLabel ?: presentation.language.t("Ready", "就绪")
    val subtitleColor = when (status) {
        GlanceRowStatus.NEEDS_YOU -> colors.statusWaiting
        GlanceRowStatus.DONE -> colors.statusDone
        GlanceRowStatus.RUNNING, GlanceRowStatus.OFFLINE -> colors.inkSecondary
    }
    val markBitmap = GlanceBitmapCache.brandMark(
        context = context,
        sizeDp = 30f,
        status = status,
        knockoutRing = false,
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
            maxLines = 2,
        )
        Spacer(modifier = GlanceModifier.height(spacing.s6))
        Text(
            text = subtitleText,
            style = TextStyle(
                color = ColorProvider(subtitleColor),
                fontSize = 13.sp,
                fontWeight = if (status == GlanceRowStatus.NEEDS_YOU) FontWeight.Medium else FontWeight.Normal,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun AntigravityGlanceWide4x2(presentation: GlanceWidgetPresentation) {
    val context = LocalContext.current
    val colors = AntigravityDesignTokens.extendedColors(darkTheme = true)
    val spacing = AntigravityDesignTokens.Spacing
    val radii = AntigravityDesignTokens.Radii

    val headerMark = GlanceBitmapCache.brandMark(
        context = context,
        sizeDp = 16f,
        status = if (presentation.isOffline) GlanceRowStatus.OFFLINE else GlanceRowStatus.RUNNING,
        knockoutRing = false,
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
                    contentDescription = presentation.language.t("New conversation", "新建对话"),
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
                    text = presentation.language.t("Tap + to start a conversation", "轻点 + 开始对话"),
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
                    status = row.status,
                    knockoutRing = true,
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
                        if (row.status == GlanceRowStatus.NEEDS_YOU) {
                            // Board 143 + Board 001: ONLY "needs you" gets a button, monochrome white pill
                            Box(
                                modifier = GlanceModifier
                                    .height(30.dp)
                                    .cornerRadius(radii.attachmentChip)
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
                                    color = ColorProvider(colors.inkSecondary),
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
 * cannot express natively (asymmetric M3 segmented card corners `16dp/4dp`, exact v2 PocketIon
 * open-ring mark with semantic status ring & top-right gap dot, and crisp `+` glyph).
 */
private object GlanceBitmapCache {
    private val cache = HashMap<String, Bitmap>()

    @Synchronized
    fun brandMark(
        context: Context,
        sizeDp: Float,
        status: GlanceRowStatus,
        knockoutRing: Boolean,
    ): Bitmap {
        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        val key = "mark_${sizeDp}_${status.name}_${knockoutRing}_${(density * 10).roundToInt()}"
        cache[key]?.takeIf { !it.isRecycled }?.let { return it }

        val colors = AntigravityDesignTokens.extendedColors(darkTheme = true)
        val px = (sizeDp * density).roundToInt().coerceAtLeast(16)
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scale = px / 24f

        val ringColor = when (status) {
            GlanceRowStatus.DONE -> colors.statusDone.toArgb()
            GlanceRowStatus.OFFLINE -> colors.inkSecondary.toArgb()
            GlanceRowStatus.NEEDS_YOU, GlanceRowStatus.RUNNING -> colors.brandRingStroke.toArgb()
        }
        val promptColor = when (status) {
            GlanceRowStatus.OFFLINE -> colors.inkSecondary.toArgb()
            GlanceRowStatus.DONE, GlanceRowStatus.NEEDS_YOU, GlanceRowStatus.RUNNING ->
                colors.brandRingStroke.toArgb()
        }

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * scale
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = ringColor
        }

        // Open ring: center (12, 12), radius 8.2, upper-right gap ~55° (Board 003 / 143)
        val r = 8.2f * scale
        val cx = 12f * scale
        val cy = 12f * scale
        val arcRect = RectF(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(arcRect, -25f, 305f, false, strokePaint)

        // Terminal prompt `>_`
        strokePaint.color = promptColor
        val chevron = Path().apply {
            moveTo(8.7f * scale, 9.5f * scale)
            lineTo(11.2f * scale, 12.0f * scale)
            lineTo(8.7f * scale, 14.5f * scale)
        }
        canvas.drawPath(chevron, strokePaint)
        canvas.drawLine(12.6f * scale, 14.7f * scale, 15.6f * scale, 14.7f * scale, strokePaint)

        // Amber "needs you" dot seated in the open ring gap at (17.05, 5.54)
        if (status == GlanceRowStatus.NEEDS_YOU) {
            val dotX = 17.05f * scale
            val dotY = 5.54f * scale
            if (knockoutRing) {
                val knockoutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = colors.canvasObsidian.toArgb()
                }
                canvas.drawCircle(dotX, dotY, 2.6f * scale, knockoutPaint)
            }
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = colors.statusWaiting.toArgb()
            }
            canvas.drawCircle(dotX, dotY, (if (knockoutRing) 1.9f else 2.1f) * scale, dotPaint)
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
