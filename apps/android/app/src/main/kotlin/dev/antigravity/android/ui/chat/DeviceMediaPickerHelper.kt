package dev.antigravity.android.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.FullScreenImagePreviewDialog
import dev.antigravity.android.core.ui.components.ImagePreviewItem
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonChip
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.isAccessibilityTextSize
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.PromptCapsule
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.UserPromptCapsuleParser
import dev.antigravity.shared.model.InlineMediaBudget
import dev.antigravity.shared.model.ThinkingEffortLevel
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_GENERIC_FILE_BYTES = 8 * 1024 * 1024

private val MODEL_EFFORT_SUFFIX_LABELS = listOf(
    " (XHigh)" to "Extra High",
    " (X-High)" to "Extra High",
    " (Extra High)" to "Extra High",
    " (Extra)" to "Extra High",
    " (Max)" to "Max",
    " (High)" to "High",
    " (Medium)" to "Medium",
    " (Med)" to "Medium",
    " (Low)" to "Low",
    " (Minimal)" to "Minimal",
)

private val MODEL_EFFORT_SUFFIXES = MODEL_EFFORT_SUFFIX_LABELS.map { it.first } + listOf(" (Thinking)")

internal data class ComposerModelPillParts(
    val name: String,
    val effort: String?,
)

/**
 * Splits a model configuration into base model name and inline thinking effort label
 * (`Gemini 4 Neon` + `Extra High`) for the Antigravity Remote Control chat composer.
 */
internal fun formatComposerModelPillParts(
    model: CascadeModelConfig?,
    selectedEffort: ThinkingEffortLevel?,
): ComposerModelPillParts {
    if (model?.isOrchestrator == true) {
        return ComposerModelPillParts(
            name = "Orchestrator",
            effort = model.shortOrchestratorRoleLabel,
        )
    }
    var name = model?.displayName?.trim().orEmpty().ifEmpty { "Gemini 4 Neon" }
    var parsedEffort: String? = null
    for ((suffix, label) in MODEL_EFFORT_SUFFIX_LABELS) {
        if (name.endsWith(suffix, ignoreCase = true)) {
            name = name.dropLast(suffix.length).trim()
            parsedEffort = label
            break
        }
    }
    if (name.endsWith(" (Thinking)", ignoreCase = true)) {
        name = name.dropLast(" (Thinking)".length).trim()
    }
    val effort = parsedEffort ?: run {
        val supportsEffort = model?.let { !it.isOrchestrator && it.supportedEfforts.isNotEmpty() } ?: false
        if (supportsEffort) {
            when (selectedEffort ?: model?.thinkingEffort) {
                ThinkingEffortLevel.LOW -> "Low"
                ThinkingEffortLevel.MEDIUM -> "Medium"
                ThinkingEffortLevel.HIGH -> "High"
                ThinkingEffortLevel.EXTRA -> "Extra High"
                null -> null
            }
        } else {
            null
        }
    }
    return ComposerModelPillParts(
        name = name.ifEmpty { "Gemini 4 Neon" },
        effort = effort,
    )
}

/**
 * Formats the accessibility label for the inline composer model chip (`v2-ds-composer-model`):
 * `"Model: <model>, thinking <effort>. Change model"`.
 */
internal fun formatComposerModelChipAccessibilityLabel(
    parts: ComposerModelPillParts,
    lang: AppLanguage = AppLanguage.ENGLISH,
): String {
    val effort = parts.effort?.trim().orEmpty()
    return if (effort.isNotEmpty()) {
        lang.t(
            "Model: ${parts.name}, thinking $effort. Change model",
            "模型：${parts.name}，思考强度 $effort。切换模型",
        )
    } else {
        lang.t(
            "Model: ${parts.name}. Change model",
            "模型：${parts.name}。切换模型",
        )
    }
}

/**
 * Two-state composer expansion predicate shared by Home and Chat composers:
 * - Collapsed: empty draft, unfocused, and no attachments/workflow.
 * - Expanded: focused, holding a non-blank draft, or holding attachments/workflow.
 */
internal fun isComposerExpandedState(
    isInputFocused: Boolean,
    draftText: String,
    hasAttachments: Boolean,
    workflowCommand: String?,
): Boolean {
    if (isInputFocused || hasAttachments || !workflowCommand.isNullOrBlank()) {
        return true
    }
    return draftText.isNotBlank()
}

/**
 * M3 AssistChip model selector displayed inside the expanded two-state composer toolbar
 * (`v2-ds-composer-model` / `v2-and-typing`):
 * - Hugs its text with no fixed max width cap; only when the toolbar row runs out of room does
 *   the model name shorten in the middle (`Gemini…4 Neon`), keeping the version, while the effort
 *   level never shortens. With larger text it isn't cut: it [wraps] on a line of its own, see [ComposerModelRoom].
 * - Animates label transitions (`150ms`) and width changes (`spring 0.30 / 0.82`).
 */
@Composable
internal fun ComposerModelAssistChip(
    parts: ComposerModelPillParts,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    wraps: Boolean = isAccessibilityTextSize(),
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val chipCd = remember(parts, lang) {
        formatComposerModelChipAccessibilityLabel(parts, lang)
    }
    if (wraps) {
        ComposerModelWrappingChip(parts, chipCd, onClick, modifier, enabled)
        return
    }
    // At the usual size 32; it grows with its text.
    val chipHeight = with(LocalDensity.current) {
        maxOf(style.spacing.s32, style.typography.labelLarge.lineHeight.toDp() + style.spacing.s12)
    }

    PocketIonChip(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .height(chipHeight)
            .animateContentSize(
                animationSpec = AntigravityMotion.Composer.modelChipWidthSpec(style.reducedMotion),
            )
            .semantics { contentDescription = chipCd },
        contentPadding = PaddingValues(start = style.spacing.s12, end = style.spacing.s8),
    ) {
        AnimatedContent(
            targetState = parts,
            transitionSpec = {
                val duration = if (style.reducedMotion) 0 else AntigravityMotion.Composer.MODEL_CHIP_LABEL_SWAP_MS
                fadeIn(tween(duration)) togetherWith fadeOut(tween((duration * 2) / 3))
            },
            label = "composer-model-chip-label",
            modifier = Modifier.weight(1f, fill = false),
        ) { targetParts ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(style.spacing.s6),
            ) {
                Text(
                    text = targetParts.name,
                    style = style.typography.labelLarge,
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!targetParts.effort.isNullOrBlank()) {
                    Text(
                        text = effortBehindName(targetParts.effort),
                        style = style.typography.bodyMedium,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
        Icon(
            imageVector = LineGlyphs.ChevronDown,
            contentDescription = null,
            tint = colors.inkSecondary,
            modifier = Modifier.size(style.iconSizes.row),
        )
    }
}

private fun effortBehindName(effort: String): String = "· $effort"

/** How wide [ComposerModelAssistChip] is on one line when nothing of it is cut. */
@Composable
internal fun composerModelChipWidth(parts: ComposerModelPillParts): Int {
    val style = LocalPocketIonStyle.current
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(parts, style, measurer, density) {
        fun width(text: String, textStyle: TextStyle) = measurer.measure(text, textStyle, softWrap = false, maxLines = 1).size.width
        val texts = listOfNotNull(
            width(parts.name, style.typography.labelLarge),
            parts.effort?.takeIf(String::isNotBlank)?.let { width(effortBehindName(it), style.typography.bodyMedium) },
        )
        with(density) {
            val around = style.spacing.s12.roundToPx() + style.iconSizes.row.roundToPx() + style.spacing.s8.roundToPx()
            texts.sum() + texts.size * style.spacing.s6.roundToPx() + around
        }
    }
}

/** On a line of its own under the text it wraps: nothing is cut. */
@Composable
private fun ComposerModelWrappingChip(
    parts: ComposerModelPillParts,
    spoken: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    // Its spaces don't break, so the effort goes to the next line in one piece.
    val effort = parts.effort?.takeIf(String::isNotBlank)?.let { "· $it".replace(' ', NO_BREAK_SPACE) }
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.semantics { contentDescription = spoken },
        shape = RoundedCornerShape(style.radii.sm8),
        color = Color.Transparent,
        contentColor = colors.inkReading,
        border = BorderStroke(style.metrics.dividerThickness, colors.outlineControl),
    ) {
        Row(
            modifier = Modifier.padding(
                start = style.spacing.s12,
                end = style.spacing.s8,
                top = style.spacing.s6,
                bottom = style.spacing.s6,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(style.spacing.s6),
        ) {
            Text(
                text = buildAnnotatedString {
                    append(parts.name)
                    if (effort != null) {
                        withStyle(style.typography.bodyMedium.toSpanStyle().copy(color = colors.inkSecondary)) { append(" $effort") }
                    }
                },
                style = style.typography.labelLarge,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(
                imageVector = LineGlyphs.ChevronDown,
                contentDescription = null,
                tint = colors.inkSecondary,
                modifier = Modifier.size(style.iconSizes.row),
            )
        }
    }
}

private const val NO_BREAK_SPACE = '\u00A0'

/**
 * Normalizes a model display name for the single-line Home composer pill (`Gemini 4 Neon ⌄`),
 * stripping any inline effort or `(Thinking)` suffixes (effort is shown inside the Model sheet).
 */
internal fun formatComposerModelPillName(rawName: String?): String {
    var name = rawName?.trim().orEmpty().ifEmpty { "Gemini 4 Neon" }
    for (suffix in MODEL_EFFORT_SUFFIXES) {
        if (name.endsWith(suffix, ignoreCase = true)) {
            name = name.dropLast(suffix.length).trim()
        }
    }
    return name.ifEmpty { "Gemini 4 Neon" }
}

/**
 * Reads an image or document from an Android `content://` URI on [Dispatchers.IO],
 * downscales/compresses large images within the shared [InlineMediaBudget] so multi-photo turns
 * stay strictly below gRPC's 4 MB ceiling even over 2-hop Base64 Cloud Relay, and returns a
 * ready-to-send [ComposerAttachmentChip].
 */
internal suspend fun loadMediaAttachmentFromUri(
    context: Context,
    uri: Uri,
    existingLabels: Set<String>,
    preferImageKind: Boolean = false,
    expectedTotalImages: Int = 1,
): ComposerAttachmentChip? = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val resolvedMime = resolver.getType(uri)?.lowercase()
    val rawFileName = queryDisplayName(context, uri)
    val ext = rawFileName?.substringAfterLast('.', "")?.lowercase().orEmpty()

    // An SVG is text that Android cannot draw as a picture, so it goes as a file.
    val isImage = preferImageKind ||
        (resolvedMime?.startsWith("image/") == true && resolvedMime != "image/svg+xml") ||
        ext in setOf("png", "jpg", "jpeg", "webp", "heic", "heif", "gif")

    val rawBytes = resolver.openInputStream(uri)?.use { stream ->
        readBoundedBytes(stream, maxBytes = if (isImage) 24 * 1024 * 1024 else MAX_GENERIC_FILE_BYTES)
    } ?: return@withContext null
    if (rawBytes.isEmpty()) return@withContext null

    if (isImage) {
        val byteBudget = InlineMediaBudget.perImageByteBudget(expectedTotalImages)
        val maxDim = InlineMediaBudget.maxDimensionPx(byteBudget)
        val prepared = prepareImageBytes(
            rawBytes = rawBytes,
            preferredMime = resolvedMime,
            maxBytesBudget = byteBudget,
            maxDimensionPx = maxDim,
        ) ?: return@withContext null
        val stem = rawFileName?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "photo"
        val baseLabel = if (rawFileName != null && ext in setOf("png", "jpg", "jpeg") && prepared.ext == ext) {
            rawFileName
        } else {
            "$stem.${prepared.ext}"
        }
        val label = makeUniqueLabel(baseLabel, prepared.ext, existingLabels)
        val chipId = "photo-${UUID.randomUUID()}"
        ComposerAttachmentChip(
            id = chipId,
            kind = ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
            label = label,
            targetUri = "attachment://photo/$chipId/$label",
            mimeType = prepared.mimeType,
            inlinePayload = Base64.encodeToString(prepared.bytes, Base64.NO_WRAP),
        )
    } else {
        if (rawBytes.size > MAX_GENERIC_FILE_BYTES) return@withContext null
        val kind = when {
            resolvedMime == "application/pdf" || ext == "pdf" -> ComposerAttachmentChip.Kind.PDF_DOCUMENT
            resolvedMime?.startsWith("audio/") == true || ext in setOf("m4a", "mp3", "wav", "aac", "flac") ->
                ComposerAttachmentChip.Kind.AUDIO_CLIP
            resolvedMime?.startsWith("video/") == true || ext in setOf("mp4", "mov", "mkv", "webm") ->
                ComposerAttachmentChip.Kind.VIDEO_CLIP
            else -> ComposerAttachmentChip.Kind.FILE_MENTION
        }
        val fallbackExt = ext.ifEmpty { "bin" }
        val label = makeUniqueLabel(rawFileName ?: "attachment.$fallbackExt", fallbackExt, existingLabels)
        val chipId = "file-${UUID.randomUUID()}"
        ComposerAttachmentChip(
            id = chipId,
            kind = kind,
            label = label,
            targetUri = "attachment://file/$chipId/$label",
            mimeType = resolvedMime ?: "application/octet-stream",
            inlinePayload = Base64.encodeToString(rawBytes, Base64.NO_WRAP),
        )
    }
}

/** The files that were read, and the names of those that could not be. */
internal data class LoadedAttachments(
    val chips: List<ComposerAttachmentChip>,
    val failedNames: List<String>,
)

/**
 * Reads pictures and files to be added next to [existing]. A file that cannot be opened or is too large never
 * stops the others; its name is in the result, so the page can say so. All pictures together still have to pass
 * [rebalanceInlineImageChipsIfNeeded].
 */
internal suspend fun loadMediaAttachments(
    context: Context,
    uris: List<Uri>,
    existing: List<ComposerAttachmentChip>,
    preferImageKind: Boolean = false,
): LoadedAttachments {
    val existingImages = existing.count {
        it.kind == ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT && !it.inlinePayload.isNullOrEmpty()
    }
    var chips = emptyList<ComposerAttachmentChip>()
    var failedNames = emptyList<String>()
    for (uri in uris) {
        val chip = try {
            loadMediaAttachmentFromUri(
                context = context,
                uri = uri,
                existingLabels = (existing + chips).mapTo(mutableSetOf()) { it.label },
                preferImageKind = preferImageKind,
                expectedTotalImages = existingImages + uris.size,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null // The other app may refuse access or be gone; the name is reported below.
        }
        if (chip != null) {
            chips = chips + chip
        } else {
            failedNames = failedNames + (withContext(Dispatchers.IO) { queryDisplayName(context, uri) } ?: "file")
        }
    }
    return LoadedAttachments(chips, failedNames)
}

/**
 * Re-compresses existing inline image chips if adding a second batch of photos pushed combined raw
 * inline image bytes past [InlineMediaBudget.MAX_TOTAL_TURN_IMAGE_BYTES].
 */
internal suspend fun rebalanceInlineImageChipsIfNeeded(
    chips: List<ComposerAttachmentChip>,
): List<ComposerAttachmentChip> = withContext(Dispatchers.IO) {
    if (InlineMediaBudget.totalInlineImageRawBytes(chips) <= InlineMediaBudget.MAX_TOTAL_TURN_IMAGE_BYTES) {
        return@withContext chips
    }
    val imageCount = chips.count {
        it.kind == ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT && !it.inlinePayload.isNullOrEmpty()
    }
    if (imageCount <= 0) return@withContext chips
    val perChipBudget = InlineMediaBudget.perImageByteBudget(imageCount)
    val maxDim = InlineMediaBudget.maxDimensionPx(perChipBudget)
    chips.map { chip ->
        val payload = chip.inlinePayload
        if (chip.kind != ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT || payload.isNullOrEmpty()) {
            return@map chip
        }
        if (InlineMediaBudget.estimatedRawBytesFromBase64(payload.length) <= perChipBudget) {
            return@map chip
        }
        val raw = runCatching { Base64.decode(payload, Base64.DEFAULT) }.getOrNull() ?: return@map chip
        val recompressed = prepareImageBytes(
            rawBytes = raw,
            preferredMime = chip.mimeType,
            maxBytesBudget = perChipBudget,
            maxDimensionPx = maxDim,
        ) ?: return@map chip
        chip.copy(
            mimeType = recompressed.mimeType,
            inlinePayload = Base64.encodeToString(recompressed.bytes, Base64.NO_WRAP),
        )
    }
}

private data class PreparedImageBytes(
    val bytes: ByteArray,
    val mimeType: String,
    val ext: String,
)

private fun prepareImageBytes(
    rawBytes: ByteArray,
    preferredMime: String?,
    maxBytesBudget: Int = InlineMediaBudget.MAX_SINGLE_IMAGE_BYTES,
    maxDimensionPx: Int = InlineMediaBudget.maxDimensionPx(maxBytesBudget),
): PreparedImageBytes? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
    val srcW = bounds.outWidth
    val srcH = bounds.outHeight
    if (srcW <= 0 || srcH <= 0) return null

    val largest = max(srcW, srcH)
    val isStandardWeb = preferredMime == "image/png" || preferredMime == "image/jpeg" || preferredMime == "image/jpg"
    if (isStandardWeb && largest <= InlineMediaBudget.MAX_PASSTHROUGH_DIMENSION_PX && rawBytes.size <= maxBytesBudget) {
        val mime = if (preferredMime == "image/png") "image/png" else "image/jpeg"
        val ext = if (mime == "image/png") "png" else "jpg"
        return PreparedImageBytes(rawBytes, mime, ext)
    }

    var sampleSize = 1
    while ((srcW / sampleSize) > maxDimensionPx * 2 || (srcH / sampleSize) > maxDimensionPx * 2) {
        sampleSize *= 2
    }
    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts) ?: return null

    val baseScaled: Bitmap = if (max(decoded.width, decoded.height) > maxDimensionPx) {
        val scale = maxDimensionPx.toFloat() / max(decoded.width, decoded.height).toFloat()
        val dstW = max(1, (decoded.width * scale).roundToInt())
        val dstH = max(1, (decoded.height * scale).roundToInt())
        Bitmap.createScaledBitmap(decoded, dstW, dstH, true).also {
            if (it !== decoded) decoded.recycle()
        }
    } else {
        decoded
    }

    try {
        var bestBytes: ByteArray? = null
        val encodingPlan = listOf(
            1.0f to listOf(88, 82, 74, 66),
            0.82f to listOf(82, 74, 64),
            0.66f to listOf(76, 66, 56),
            0.50f to listOf(68, 56, 44),
        )
        for ((stepScale, qualities) in encodingPlan) {
            val candidateBitmap = if (stepScale < 1.0f) {
                val dstW = max(1, (baseScaled.width * stepScale).roundToInt())
                val dstH = max(1, (baseScaled.height * stepScale).roundToInt())
                Bitmap.createScaledBitmap(baseScaled, dstW, dstH, true)
            } else {
                baseScaled
            }
            try {
                if (preferredMime == "image/png" && stepScale == 1.0f &&
                    candidateBitmap.width.toLong() * candidateBitmap.height.toLong() <= InlineMediaBudget.MAX_PNG_PRESERVE_PIXELS
                ) {
                    val pngOut = ByteArrayOutputStream()
                    if (candidateBitmap.compress(Bitmap.CompressFormat.PNG, 100, pngOut)) {
                        val pngBytes = pngOut.toByteArray()
                        if (pngBytes.size <= maxBytesBudget) {
                            return PreparedImageBytes(pngBytes, "image/png", "png")
                        }
                    }
                }
                for (quality in qualities) {
                    val out = ByteArrayOutputStream()
                    if (candidateBitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
                        val candidate = out.toByteArray()
                        bestBytes = candidate
                        if (candidate.size <= maxBytesBudget) {
                            return PreparedImageBytes(candidate, "image/jpeg", "jpg")
                        }
                    }
                }
            } finally {
                if (candidateBitmap !== baseScaled) {
                    candidateBitmap.recycle()
                }
            }
        }
        val finalBytes = bestBytes ?: return null
        return PreparedImageBytes(finalBytes, "image/jpeg", "jpg")
    } finally {
        baseScaled.recycle()
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else {
                null
            }
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }
}

private fun readBoundedBytes(stream: java.io.InputStream, maxBytes: Int): ByteArray? {
    val buffer = ByteArrayOutputStream()
    val chunk = ByteArray(16 * 1024)
    var total = 0
    while (true) {
        val read = stream.read(chunk)
        if (read <= 0) break
        total += read
        if (total > maxBytes) return null
        buffer.write(chunk, 0, read)
    }
    return buffer.toByteArray()
}

/** For files that were read while others came in: no two have the same name. */
internal fun List<ComposerAttachmentChip>.withUniqueLabels(taken: List<ComposerAttachmentChip>): List<ComposerAttachmentChip> =
    fold(emptyList()) { added, chip ->
        val existing = (taken + added).mapTo(mutableSetOf()) { it.label }
        val label = makeUniqueLabel(chip.label, chip.label.substringAfterLast('.', "bin"), existing)
        added + chip.copy(label = label, targetUri = chip.targetUri?.let { it.removeSuffix(chip.label) + label })
    }

private fun makeUniqueLabel(preferred: String, ext: String, existing: Set<String>): String {
    if (preferred !in existing) return preferred
    val stem = preferred.substringBeforeLast('.').ifBlank { "photo" }
    var idx = 1
    while (true) {
        val candidate = "$stem-$idx.$ext"
        if (candidate !in existing) return candidate
        idx += 1
    }
}

/** One thing above the text: a [command] for the whole message, or a [chip] that was added to it. */
private class ComposerAddition(
    val capsule: PromptCapsule,
    val command: String? = null,
    val chip: ComposerAttachmentChip? = null,
) {
    val key: String get() = chip?.id ?: "command $command"
}

/** Some lines and half of the next one, so that the text and the buttons keep their room. */
private const val CHIPS_MAX_HEIGHT =
    UeSpec.Limit.CHIP_LINES * (UeSpec.Button.CHIP + UeSpec.Distance.INLINE) + UeSpec.Button.CHIP / 2

/** Scrolls from [CHIPS_MAX_HEIGHT] on, and shows the newest when [count] grows. */
@Composable
private fun Modifier.scrollsWhenTooHigh(count: Int): Modifier {
    val maxHeight = with(LocalDensity.current) { CHIPS_MAX_HEIGHT.dp.roundToPx() }
    val scroll = rememberScrollState()
    var isTooHigh by remember { mutableStateOf(false) }
    var lastCount by remember { mutableIntStateOf(count) }
    LaunchedEffect(count, isTooHigh) {
        if (isTooHigh && count > lastCount) {
            withFrameNanos {} // until the new one has its place
            scroll.scrollTo(scroll.maxValue)
        }
        if (isTooHigh || count < lastCount) lastCount = count
    }
    return heightIn(max = CHIPS_MAX_HEIGHT.dp)
        // A scroll clips, and the ✕ can be touched outside its chip: so none while everything fits.
        .then(if (isTooHigh) Modifier.verticalScroll(scroll) else Modifier.wrapContentHeight(Alignment.Top, unbounded = true))
        .onSizeChanged { isTooHigh = it.height > maxHeight }
}

/**
 * What is added to the message, above its text on Home, in a conversation and when sharing: the [commands] that were
 * picked for it, 56dp image thumbnails, cards of pasted text and quiet chips for the rest. What has no room goes on to
 * the next line, and more than [CHIPS_MAX_HEIGHT] scrolls. [modifier] is only used while there is something to show.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ComposerAttachmentsStrip(
    chips: List<ComposerAttachmentChip>,
    onRemoveChip: (String) -> Unit,
    commands: List<String> = emptyList(),
    onRemoveCommand: (String) -> Unit = {},
    isImporting: Boolean = false,
    onOpenPastedText: ((ComposerAttachmentChip) -> Unit)? = null,
    longTextLimit: Int = LongTextDeviceThreshold.rememberLimit(),
    modifier: Modifier = Modifier,
) {
    val known = LocalKnownCommands.current
    val additions = remember(chips, commands, known) {
        commands.mapNotNull { command -> PromptCapsule.ofCommand(command, known)?.let { ComposerAddition(it, command = command) } } +
            chips.map { ComposerAddition(UserPromptCapsuleParser.fromComposerChip(it), chip = it) }
    }
    val colors = LocalAntigravityColors.current
    val style = LocalPocketIonStyle.current
    val lang = LocalAppLanguage.current
    val imageChips = remember(chips) {
        chips.filter {
            it.kind == ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT && !it.inlinePayload.isNullOrBlank()
        }
    }
    var previewStartIndex by remember { mutableStateOf<Int?>(null) }

    previewStartIndex?.let { startIdx ->
        val previewItems = remember(imageChips) { imageChips.map(ImagePreviewItem::fromComposerChip) }
        if (previewItems.isNotEmpty()) {
            FullScreenImagePreviewDialog(
                items = previewItems,
                initialIndex = startIdx.coerceIn(0, previewItems.lastIndex),
                onDismiss = { previewStartIndex = null },
            )
        }
    }

    val flow: @Composable (@Composable () -> Unit) -> Unit = { content ->
        FlowRow(
            modifier = modifier.scrollsWhenTooHigh(additions.size + if (isImporting) 1 else 0).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(UeSpec.Distance.INLINE.dp),
            verticalArrangement = Arrangement.spacedBy(UeSpec.Distance.INLINE.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            content()
            if (isImporting) ImportingPhotoChip()
        }
    }
    ComingAndGoing(
        items = additions,
        keyOf = ComposerAddition::key,
        whenEmpty = { if (isImporting) flow {} },
        container = flow,
    ) { addition ->
        val chip = addition.chip
        if (chip == null) {
            PromptCapsuleChip(
                capsule = addition.capsule,
                onRemove = { addition.command?.let(onRemoveCommand) },
                modifier = Modifier.testTag("composer-workflow-chip"),
            )
        } else if (chip.kind == ComposerAttachmentChip.Kind.PASTED_TEXT) {
            val pastedText = remember(chip.id, chip.inlinePayload) {
                chip.decodedPastedText().orEmpty()
            }
            val cardSize = remember(pastedText, longTextLimit) {
                dev.antigravity.shared.model.LongText.size(pastedText, lineThreshold = longTextLimit)
            }
            val subtitleText = remember(cardSize, lang.isChinese) {
                cardSize.subtitle(isChinese = lang.isChinese)
            }
            val style = LocalPocketIonStyle.current
            val spacing = style.spacing
            Box(
                modifier = Modifier
                    .padding(top = spacing.s4, end = spacing.s4)
                    .testTag("composer-pasted-text-chip-${chip.id}"),
            ) {
                Surface(
                    onClick = { onOpenPastedText?.invoke(chip) },
                    modifier = Modifier
                        .width(204.dp)
                        .heightIn(min = spacing.androidRowSingleLineHeight)
                        .testTag("composer-pasted-text-card-${chip.id}"),
                    shape = RoundedCornerShape(style.radii.codeBlock),
                    color = colors.surfaceElevated,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = spacing.s12),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(style.radii.sm8))
                                .background(colors.inkReading.copy(alpha = 0.08f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = null,
                                tint = colors.inkReading,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            Text(
                                text = chip.label,
                                style = style.typography.titleSmall.copy(
                                    lineHeight = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = colors.inkReading,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = subtitleText,
                                style = style.typography.bodySmall,
                                color = colors.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Surface(
                    onClick = { onRemoveChip(chip.id) },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 5.dp, y = (-5).dp)
                        .size(20.dp)
                        .testTag("composer-pasted-text-remove-${chip.id}"),
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.76f),
                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.25f)),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = UeWords.removeWhat(chip.label, lang),
                            tint = Color.White,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }
        } else if (chip.kind == ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT && !chip.inlinePayload.isNullOrBlank()) {
            val bitmap = remember(chip.id, chip.inlinePayload) {
                runCatching {
                    val bytes = Base64.decode(chip.inlinePayload, Base64.DEFAULT)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    val maxSide = InlineMediaBudget.aspectAwareFillMaxPixelSide(
                        sourceWidthPx = bounds.outWidth,
                        sourceHeightPx = bounds.outHeight,
                        targetWidthPx = 168,
                        targetHeightPx = 168,
                        maxCeilingPx = 640,
                    )
                    var sampleSize = 1
                    val largest = max(bounds.outWidth, bounds.outHeight)
                    if (largest > maxSide && maxSide > 0) {
                        while (largest / (sampleSize * 2) >= maxSide) {
                            sampleSize *= 2
                        }
                    }
                    val thumbOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                    (BitmapFactory.decodeByteArray(bytes, 0, bytes.size, thumbOpts)
                        ?: BitmapFactory.decodeByteArray(bytes, 0, bytes.size))?.asImageBitmap()?.also { bmp ->
                        dev.antigravity.android.core.ui.components.AntigravityAndroidImageCache.cacheThumbnailIdentity(
                            bitmap = bmp,
                            itemId = chip.id,
                            rawUri = null,
                        )
                    }
                }.getOrNull()
            }
            val imageIdx = imageChips.indexOfFirst { it.id == chip.id }.coerceAtLeast(0)
            val style = LocalPocketIonStyle.current
            Box(
                modifier = Modifier
                    .padding(top = style.spacing.s4, end = style.spacing.s4)
                    .testTag("composer-image-chip-${chip.id}"),
            ) {
                Surface(
                    onClick = { previewStartIndex = imageIdx },
                    modifier = Modifier
                        .size(56.dp)
                        .testTag("composer-image-preview-${chip.id}"),
                    shape = RoundedCornerShape(style.radii.codeBlock),
                    color = colors.surfaceElevated,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = "Preview ${chip.label}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Image,
                                contentDescription = chip.label,
                                tint = colors.accentPeriwinkle,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }

                Surface(
                    onClick = { onRemoveChip(chip.id) },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 5.dp, y = (-5).dp)
                        .size(20.dp)
                        .testTag("composer-image-remove-${chip.id}"),
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.76f),
                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.25f)),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = UeWords.removeWhat(chip.label, lang),
                            tint = Color.White,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }
        } else {
            val chipTag = if (chip.label.contains("ratelimit", ignoreCase = true)) {
                "composer-chip-ratelimit"
            } else {
                "composer-chip-${chip.id}"
            }
            PromptCapsuleChip(
                capsule = addition.capsule,
                onRemove = { onRemoveChip(chip.id) },
                modifier = Modifier.testTag(chipTag),
            )
        }
    }
}

@Composable
private fun ImportingPhotoChip() {
    val style = LocalPocketIonStyle.current
    Row(
        modifier = Modifier
            .heightIn(min = UeSpec.Button.CHIP.dp)
            .background(style.glass.nestedChipFill, RoundedCornerShape(style.radii.chip))
            .padding(horizontal = UeSpec.Chip.BEFORE.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(UeSpec.Chip.BETWEEN.dp),
    ) {
        PocketIonBrandRingSpinner(size = UeSpec.Chip.GLYPH.dp, tint = style.colors.inkSecondary)
        Text(
            text = tr("Adding photo…", "正在添加图片…"),
            style = style.typography.labelLarge,
            color = style.colors.inkReading,
        )
    }
}
