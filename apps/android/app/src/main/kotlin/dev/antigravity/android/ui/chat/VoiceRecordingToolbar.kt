package dev.antigravity.android.ui.chat

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.LocalReducedMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.UeTime
import dev.antigravity.shared.model.VoiceWaveformNormalizer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * Zero-recomposition, zero-allocation live acoustic waveform feed shared between
 * [VoiceDictationController] (`onRmsChanged`) and [VoiceWaveformStrip]'s VSync-driven `Canvas`.
 *
 * Advances a fixed-size [FloatArray] ring buffer directly in the Choreographer frame loop so
 * parent composer screens (`CascadeChatScreen`, `AgentsHomeScreen`) perform zero recompositions
 * during live voice dictation and bars scroll continuously at 60/120fps.
 */
@Stable
class VoiceWaveformFeed(
    capacity: Int = VoiceWaveformNormalizer.DEFAULT_BAR_COUNT,
) {
    val capacity: Int = max(8, capacity)
    private val ring = FloatArray(this.capacity)
    private var head: Int = 0
    private var liveNormalized: Float = 0f
    private var stepPeakNormalized: Float = 0f
    private var lastInputNanos: Long = 0L
    private var isAcceptingInput: Boolean = false

    private var liveLevel: Float = 0f
    private var scrollAccumulatorSec: Double = 0.0
    private var lastFrameNanos: Long = 0L
    private var startingBlend: Float = 0f
    private var shimmerPhaseRad: Float = 0f

    fun resetForNewSession(isStarting: Boolean = true) {
        ring.fill(0f)
        head = 0
        liveNormalized = 0f
        stepPeakNormalized = 0f
        lastInputNanos = 0L
        isAcceptingInput = true
        liveLevel = 0f
        scrollAccumulatorSec = 0.0
        lastFrameNanos = 0L
        startingBlend = if (isStarting) 1f else 0f
        shimmerPhaseRad = 0f
    }

    /**
     * Freezes the current visual bar heights when stopping/cancelling so the exit spring
     * (`revealProgress: 1f -> 0f`) smoothly collapses active bars into baseline dots instead of
     * snapping flat on Frame 0.
     */
    fun freezeForCollapse() {
        liveNormalized = 0f
        stepPeakNormalized = 0f
        isAcceptingInput = false
        lastFrameNanos = 0L
    }

    fun pushNormalizedRms(
        normalized: Float,
        nowNanos: Long = SystemClock.elapsedRealtimeNanos(),
    ) {
        if (!isAcceptingInput) return
        val clamped = normalized.coerceIn(0f, 1f)
        liveNormalized = clamped
        if (clamped > stepPeakNormalized) {
            stepPeakNormalized = clamped
        }
        lastInputNanos = nowNanos
    }

    fun advance(
        frameTimeNanos: Long,
        isStarting: Boolean,
        isRecording: Boolean,
        isFlushing: Boolean,
        nowNanos: Long = SystemClock.elapsedRealtimeNanos(),
    ) {
        val dtSec = if (lastFrameNanos > 0L && frameTimeNanos >= lastFrameNanos) {
            ((frameTimeNanos - lastFrameNanos) / 1_000_000_000.0).coerceIn(0.0, 0.1)
        } else {
            0.0
        }
        lastFrameNanos = frameTimeNanos

        if (dtSec > 0.0) {
            shimmerPhaseRad = ((shimmerPhaseRad + (dtSec * 4.2).toFloat()) % (Math.PI.toFloat() * 2f))
            val targetBlend = if (isStarting) 1f else 0f
            val blendStep = (dtSec / 0.18).toFloat()
            startingBlend = when {
                startingBlend < targetBlend -> min(targetBlend, startingBlend + blendStep)
                startingBlend > targetBlend -> max(targetBlend, startingBlend - blendStep)
                else -> startingBlend
            }
        }

        val stepInterval = VoiceWaveformNormalizer.STEP_INTERVAL_SECONDS
        if (isRecording && !isFlushing) {
            val ageMs = if (lastInputNanos > 0L) (nowNanos - lastInputNanos) / 1_000_000L else Long.MAX_VALUE
            val incomingTarget = if (isAcceptingInput && ageMs in 0L..160L) {
                max(liveNormalized, stepPeakNormalized)
            } else {
                0f
            }
            liveLevel = VoiceWaveformNormalizer.smoothLevelForDelta(
                previous = liveLevel,
                incoming = incomingTarget,
                deltaSeconds = dtSec,
            )
            scrollAccumulatorSec += dtSec
            var commits = 0
            while (scrollAccumulatorSec >= stepInterval && commits < 4) {
                scrollAccumulatorSec -= stepInterval
                ring[head] = liveLevel
                head = (head + 1) % ring.size
                stepPeakNormalized = 0f
                commits += 1
            }
            if (scrollAccumulatorSec >= stepInterval) {
                scrollAccumulatorSec %= stepInterval
            }
        } else if (isFlushing) {
            liveLevel = VoiceWaveformNormalizer.smoothLevelForDelta(
                previous = liveLevel,
                incoming = 0f,
                deltaSeconds = dtSec,
            )
        }
    }

    fun sampleAtLogicalIndex(index: Int): Float {
        if (index !in 0 until ring.size) return 0f
        return ring[(head + index) % ring.size]
    }

    fun currentScrollFraction(isRecording: Boolean): Float =
        if (!isRecording) {
            0f
        } else {
            (scrollAccumulatorSec / VoiceWaveformNormalizer.STEP_INTERVAL_SECONDS)
                .toFloat()
                .coerceIn(0f, 0.999f)
        }

    fun currentLiveLevel(): Float = liveLevel

    fun currentStartingBlend(): Float = startingBlend

    fun currentShimmerPhase(): Float = shimmerPhaseRad
}

/** What was said so far, where the text of the composer is: the words that stay in ink, the ones that may change grey. */
@Composable
internal fun ComposerVoiceTranscript(voiceController: VoiceDictationController, draftText: String) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val prefix = voiceController.preDictationDraftPrefix
    val confirmed = voiceController.confirmedTranscript
    val tentative = voiceController.tentativeTranscript
    val settledText = remember(prefix, confirmed, tentative, draftText) {
        settledTranscript(prefix, confirmed, tentative, draftText)
    }
    if (settledText.isEmpty() && tentative.isEmpty()) {
        Text(
            text = if (voiceController.isStarting) {
                tr("Starting microphone…", "正在启动麦克风…")
            } else {
                tr("Listening…", "正在聆听…")
            },
            style = style.typography.bodyLarge,
            color = colors.inkSecondary,
            modifier = Modifier.testTag("composer-voice-placeholder"),
        )
        return
    }
    val type = style.typography.bodyLarge
    val lineHeight = with(LocalDensity.current) { type.fontSize.toDp() } * (type.lineHeight.value / type.fontSize.value)
    val needsSpace = settledText.isNotEmpty() && tentative.isNotEmpty() &&
        !settledText.last().isWhitespace() && !tentative.first().isWhitespace()
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = colors.inkReading)) { append(settledText) }
            if (needsSpace) append(" ")
            withStyle(SpanStyle(color = colors.inkSecondary)) { append(tentative) }
            appendInlineContent(VOICE_CARET, " ")
        },
        style = type,
        inlineContent = VoiceCaretContent,
        modifier = Modifier
            .heightIn(max = lineHeight * COMPOSER_MAX_LINES)
            // Reversed, so that the last word is in view while more are said.
            .verticalScroll(rememberScrollState(), reverseScrolling = true)
            .testTag("composer-voice-transcript"),
    )
}

private fun settledTranscript(prefix: String, confirmed: String, tentative: String, draftText: String): String = when {
    confirmed.isEmpty() && tentative.isEmpty() -> draftText
    prefix.isBlank() -> confirmed
    confirmed.isEmpty() -> prefix
    else -> mergeDictatedTranscript(prefix, confirmed)
}

/** The wave and the time, between the two buttons of the composer. */
@Composable
internal fun ComposerVoiceWaveAndTime(voiceController: VoiceDictationController, modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    val isStarting = voiceController.isStarting
    val isRecording = voiceController.isRecording
    val isFinishing = voiceController.isFinishingForSend
    val waveformCd = when {
        isStarting -> tr("Starting microphone", "正在启动麦克风")
        isFinishing -> tr("Finalizing speech", "正在收尾语音")
        else -> tr("Listening to voice input", "正在聆听语音输入")
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(style.metrics.composerGap),
    ) {
        VoiceWaveformStrip(
            samples = voiceController.waveformSamples,
            feed = voiceController.waveformFeed,
            isStarting = isStarting,
            isRecording = isRecording,
            isFlushing = isFinishing,
            revealProgress = 1f,
            barColor = style.colors.slotIonBlue,
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .semantics { contentDescription = waveformCd }
                .testTag("composer-voice-waveform"),
        )
        VoiceElapsedTimerText(
            startedElapsedMs = voiceController.recordingStartedElapsedMs,
            isActive = isRecording || isStarting,
        )
    }
}

/** The caret right behind the last word, also when the words fill several lines. */
private const val VOICE_CARET = "caret"
private val VoiceCaretContent = mapOf(
    VOICE_CARET to InlineTextContent(
        Placeholder(width = 3.sp, height = 19.sp, placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter),
    ) { VoiceTranscriptCaret() },
)

/** Blinks inside its own layer, so the card around it is never composed again. */
@Composable
private fun VoiceTranscriptCaret() {
    val color = LocalPocketIonStyle.current.colors.inkReading
    val reducedMotion = LocalReducedMotion.current
    var visible by remember { mutableIntStateOf(1) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            visible = 1
            return@LaunchedEffect
        }
        while (true) {
            delay(500L)
            visible = if (visible == 1) 0 else 1
        }
    }
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .padding(start = 1.dp)
            .width(2.dp)
            .graphicsLayer { alpha = if (visible == 1) 1f else 0.15f }
            .background(color),
    )
}

/**
 * Isolated leaf mono elapsed timer (`0:07`, `tnum`) for live voice recording (Board 060).
 * Ticks strictly inside this leaf so parent chat/composer never recomposes.
 */
@Composable
private fun VoiceElapsedTimerText(
    startedElapsedMs: Long?,
    isActive: Boolean,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    var elapsedSec by remember(startedElapsedMs) {
        val initial = if (startedElapsedMs != null) {
            ((SystemClock.elapsedRealtime() - startedElapsedMs).coerceAtLeast(0L) / 1000L).toInt()
        } else {
            0
        }
        mutableIntStateOf(initial)
    }

    LaunchedEffect(startedElapsedMs, isActive) {
        if (!isActive || startedElapsedMs == null) return@LaunchedEffect
        while (true) {
            val nowSec = ((SystemClock.elapsedRealtime() - startedElapsedMs).coerceAtLeast(0L) / 1000L).toInt()
            if (nowSec != elapsedSec) {
                elapsedSec = nowSec
            }
            delay(250L)
        }
    }

    Text(
        text = UeTime.clock(elapsedSec.toLong()),
        style = style.typography.mono14.copy(fontFeatureSettings = "tnum"),
        color = colors.inkSecondary,
        modifier = modifier.testTag("composer-voice-timer"),
    )
}

/**
 * Pure Compose VSync-driven `Canvas` rendering a continuously scrolling 60/120fps acoustic
 * waveform (`3dp` bars, `3dp` gap, trailing 7 older bars faded to `0.45`, Board 060 & Board 159)
 * with right-to-left staggered unfurl (`revealProgress: 0f -> 1f`), smooth vertical bar collapse,
 * and a calm single level-meter fallback when `LocalReducedMotion` is enabled.
 *
 * Frame timing is read exclusively inside `Canvas`'s draw scope so live animation skips Composition
 * and Layout completely.
 */
@Composable
fun VoiceWaveformStrip(
    samples: List<Float> = emptyList(),
    isStarting: Boolean,
    isFlushing: Boolean,
    revealProgress: Float = 1f,
    modifier: Modifier = Modifier,
    isRecording: Boolean = false,
    feed: VoiceWaveformFeed? = null,
    barColor: Color = LocalPocketIonStyle.current.colors.slotIonBlue,
) {
    val reducedMotion = LocalReducedMotion.current
    val baseColor = barColor
    val clampedReveal = revealProgress.coerceIn(0f, 1f)
    val shouldAnimate = clampedReveal > 0.005f && (
        isStarting ||
            isRecording ||
            (isFlushing && feed != null && (feed.currentLiveLevel() > 0.001f || feed.currentStartingBlend() > 0.001f))
        )

    // Frame clock read ONLY inside Canvas draw lambda -> zero recomposition / zero relayout!
    var frameTickNanos by remember { mutableLongStateOf(0L) }
    var fallbackShimmerPhase by remember { mutableLongStateOf(0L) }

    LaunchedEffect(shouldAnimate, feed, isStarting, isRecording, isFlushing) {
        if (!shouldAnimate) return@LaunchedEffect
        var startNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (startNanos == 0L) startNanos = frameNanos
                if (feed != null) {
                    feed.advance(
                        frameTimeNanos = frameNanos,
                        isStarting = isStarting,
                        isRecording = isRecording,
                        isFlushing = isFlushing,
                    )
                } else {
                    fallbackShimmerPhase = frameNanos - startNanos
                }
                frameTickNanos = frameNanos
            }
            if (isFlushing && !isStarting && !isRecording &&
                (feed == null || (feed.currentLiveLevel() <= 0.001f && feed.currentStartingBlend() <= 0.001f))
            ) {
                break
            }
        }
    }

    Canvas(modifier = modifier) {
        // Subscribe this draw pass (and ONLY this draw pass) to the VSync frame clock.
        @Suppress("UNUSED_VARIABLE")
        val drawTick = frameTickNanos
        if (clampedReveal <= 0.005f || size.width <= 8f || size.height <= 4f) return@Canvas

        // Board 159 Reduce Motion fallback: single calm horizontal level-meter bar
        if (reducedMotion) {
            val level = (feed?.currentLiveLevel() ?: samples.lastOrNull() ?: if (isRecording) 0.35f else 0.12f)
                .coerceIn(0.08f, 1f)
            val trackHeight = 6.dp.toPx()
            val trackY = (size.height - trackHeight) * 0.5f
            val corner = CornerRadius(trackHeight * 0.5f, trackHeight * 0.5f)
            drawRoundRect(
                color = baseColor.copy(alpha = 0.22f * clampedReveal),
                topLeft = Offset(0f, trackY),
                size = Size(size.width, trackHeight),
                cornerRadius = corner,
            )
            drawRoundRect(
                color = baseColor.copy(alpha = 0.90f * clampedReveal),
                topLeft = Offset(0f, trackY),
                size = Size(size.width * level, trackHeight),
                cornerRadius = corner,
            )
            return@Canvas
        }

        val barWidthPx = AntigravityMotion.Voice.WaveformBarWidth.toPx()
        val minSpacingPx = AntigravityMotion.Voice.WaveformBarGap.toPx()
        val slotWidthPx = barWidthPx + minSpacingPx
        val maxFitCount = max(8, ((size.width + minSpacingPx) / slotWidthPx).toInt())
        val sourceCount = feed?.capacity ?: samples.size
        val barCount = min(max(sourceCount, VoiceWaveformNormalizer.DEFAULT_BAR_COUNT), maxFitCount)
        if (barCount <= 0) return@Canvas

        val actualGapPx = if (barCount > 1) {
            (size.width - barCount * barWidthPx) / (barCount - 1)
        } else {
            0f
        }
        val slotStepPx = barWidthPx + actualGapPx
        val totalWidthPx = barCount * barWidthPx + max(0, barCount - 1) * actualGapPx
        val startX = (size.width - totalWidthPx) * 0.5f
        val midY = size.height * 0.5f
        val minDotHeightPx = 3.dp.toPx()
        val maxBarHeightPx = max(minDotHeightPx + 2f, min(28.dp.toPx(), size.height - 4.dp.toPx()))
        val cornerRadius = CornerRadius(barWidthPx * 0.5f, barWidthPx * 0.5f)
        val sourceStart = max(0, sourceCount - barCount)
        val driftMaxPx = 8.dp.toPx()
        val trailingFadeBars = AntigravityMotion.Voice.WAVEFORM_TRAILING_FADE_BARS

        val scrollFraction = feed?.currentScrollFraction(isRecording = isRecording) ?: 0f
        val startingBlend = feed?.currentStartingBlend() ?: if (isStarting) 1f else 0f
        val shimmerPhase = feed?.currentShimmerPhase()
            ?: ((fallbackShimmerPhase / 1_000_000_000.0) * 4.2).toFloat()

        val drawSlotCount = if (feed != null && scrollFraction > 0.0005f) barCount + 1 else barCount
        val leftFadeWidth = max(slotStepPx * 3.5f, 1f)
        val rightFadeWidth = max(slotStepPx * 2.5f, 1f)
        val leftEdgeBound = startX - slotStepPx * 0.5f
        val rightEdgeBound = startX + totalWidthPx + slotStepPx * 0.5f

        clipRect {
            for (slot in 0 until drawSlotCount) {
                // Right-to-left stagger emanating from the Mic/Stop anchor slot
                val clampedLogical = min(slot, barCount - 1).toFloat()
                val distFromMic = if (barCount > 1) {
                    (barCount - 1 - clampedLogical) / (barCount - 1).toFloat()
                } else {
                    0f
                }
                val delay = distFromMic * 0.36f
                val localReveal = ((clampedReveal - delay) / (1f - delay)).coerceIn(0f, 1f)
                if (localReveal <= 0.01f) continue

                val liveAmplitude = when {
                    isFlushing && feed == null -> 0f
                    feed != null -> {
                        if (slot == barCount) {
                            feed.currentLiveLevel().coerceIn(0f, 1f)
                        } else {
                            feed.sampleAtLogicalIndex(sourceStart + slot).coerceIn(0f, 1f)
                        }
                    }
                    else -> {
                        val sampleIdx = sourceStart + slot
                        if (sampleIdx < samples.size) samples[sampleIdx].coerceIn(0f, 1f) else 0f
                    }
                }

                val baseAmplitude = if (startingBlend > 0.001f) {
                    val normPos = clampedLogical / max(1, barCount - 1).toFloat()
                    val wave = 0.5f + 0.5f * sin(shimmerPhase - normPos * 5.2f)
                    val shimmerAmp = 0.08f + 0.18f * wave
                    shimmerAmp * startingBlend + liveAmplitude * (1f - startingBlend)
                } else {
                    liveAmplitude
                }

                // Active bars flatten smoothly toward baseline dots before dots gather away
                val shapedAmplitude = baseAmplitude * localReveal.toDouble().pow(1.35).toFloat()
                val barHeightPx = max(
                    1.5f,
                    (minDotHeightPx + shapedAmplitude * (maxBarHeightPx - minDotHeightPx)) * (0.35f + 0.65f * localReveal),
                )
                val driftX = (1f - localReveal) * driftMaxPx
                val x = startX + (slot - scrollFraction) * slotStepPx + driftX
                val centerX = x + barWidthPx * 0.5f

                val leftFade = ((centerX - leftEdgeBound) / leftFadeWidth).coerceIn(0f, 1f)
                val rightFade = ((rightEdgeBound - centerX) / rightFadeWidth).coerceIn(0f, 1f)
                val edgeFade = min(leftFade, rightFade)
                if (edgeFade <= 0.005f) continue

                val y = midY - barHeightPx * 0.5f

                // Board 060/159: trailing 7 older bars on the left gently faded to 0.45
                val trailingMultiplier = if (slot < trailingFadeBars) {
                    val t = slot.toFloat() / max(1, trailingFadeBars).toFloat()
                    0.45f + 0.55f * t
                } else {
                    1f
                }

                val intensityAlpha = when {
                    isFlushing -> 0.28f
                    shapedAmplitude > 0.12f -> 0.62f + shapedAmplitude * 0.38f
                    else -> 0.45f
                }
                val finalAlpha = (intensityAlpha * trailingMultiplier * (0.35f + 0.65f * edgeFade) * localReveal)
                    .coerceIn(0f, 1f)

                drawRoundRect(
                    color = baseColor.copy(alpha = finalAlpha),
                    topLeft = Offset(x, y),
                    size = Size(barWidthPx, barHeightPx),
                    cornerRadius = cornerRadius,
                )
            }
        }
    }
}
