package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityFileIconContainer
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ParsedUserPrompt
import dev.antigravity.shared.model.PromptCapsule
import dev.antigravity.shared.model.PromptCapsuleKind
import dev.antigravity.shared.model.UserPromptCapsuleParser
import dev.antigravity.shared.model.UserPromptInlineSegment

/**
 * Shared right-aligned user bubble shape across live chat messages and inline dimmed queued bubbles.
 */
internal val UserPromptBubbleShape: RoundedCornerShape = RoundedCornerShape(
    topStart = 20.dp,
    topEnd = 20.dp,
    bottomStart = 20.dp,
    bottomEnd = 4.dp,
)

internal data class PromptCapsuleVisualColors(
    val fill: Color,
    val border: Color,
    val foreground: Color,
    val iconTint: Color,
    val drawPillChrome: Boolean = true,
)

internal fun resolvePromptCapsuleColors(
    kind: PromptCapsuleKind,
    colors: AntigravityExtendedColors,
    isInlineUserTag: Boolean = false,
): PromptCapsuleVisualColors {
    return if (kind.isSlashStyle) {
        PromptCapsuleVisualColors(
            fill = colors.slotIonBlue.copy(alpha = if (colors.isDark) 0.16f else 0.11f),
            border = colors.slotIonBlue.copy(alpha = if (colors.isDark) 0.34f else 0.25f),
            foreground = colors.slotIonBlueText,
            iconTint = colors.slotIonBlue,
            drawPillChrome = true,
        )
    } else if (isInlineUserTag) {
        val isNav = kind.isNavigable
        PromptCapsuleVisualColors(
            fill = Color.Transparent,
            border = Color.Transparent,
            foreground = if (isNav) colors.accentPeriwinkle else colors.inkReading,
            iconTint = if (isNav) colors.accentPeriwinkle else colors.inkSecondary,
            drawPillChrome = false,
        )
    } else {
        val iconTint = if (kind.isNavigable) colors.accentPeriwinkle else colors.inkSecondary
        PromptCapsuleVisualColors(
            fill = if (colors.isDark) colors.tonalButtonBackground else colors.surfaceWell,
            border = colors.cardBorder,
            foreground = colors.inkReading,
            iconTint = iconTint,
            drawPillChrome = true,
        )
    }
}

internal fun promptCapsuleIcon(kind: PromptCapsuleKind): ImageVector? = when (kind) {
    PromptCapsuleKind.SLASH_COMMAND -> null
    PromptCapsuleKind.SKILL -> Icons.Rounded.AutoAwesome
    PromptCapsuleKind.CONVERSATION -> Icons.Rounded.ChatBubbleOutline
    PromptCapsuleKind.FILE -> Icons.Rounded.Description
    PromptCapsuleKind.FOLDER -> Icons.Rounded.Folder
    PromptCapsuleKind.REPOSITORY -> Icons.Rounded.AccountTree
    PromptCapsuleKind.CODE -> Icons.Rounded.Code
    PromptCapsuleKind.QUOTE -> Icons.Rounded.FormatQuote
    PromptCapsuleKind.RULE -> Icons.Rounded.Gavel
    PromptCapsuleKind.PLUGIN -> Icons.Rounded.Extension
    PromptCapsuleKind.MCP -> Icons.Rounded.Build
    PromptCapsuleKind.TERMINAL -> Icons.Rounded.Terminal
    PromptCapsuleKind.CONSOLE -> Icons.Rounded.Terminal
    PromptCapsuleKind.BROWSER -> Icons.Rounded.Language
    PromptCapsuleKind.GOOGLE_DRIVE -> Icons.Rounded.CloudQueue
    PromptCapsuleKind.LINK -> Icons.Rounded.Link
    PromptCapsuleKind.KNOWLEDGE -> Icons.AutoMirrored.Rounded.MenuBook
    PromptCapsuleKind.ACTIVITY -> Icons.Rounded.History
    PromptCapsuleKind.DYNAMIC_CONTEXT -> Icons.Rounded.Tune
    PromptCapsuleKind.MENTION -> Icons.Rounded.AlternateEmail
}

/**
 * Reusable capsule pill used for remaining (non-inline) bubble context chips and composer chips.
 */
@Composable
internal fun PromptCapsuleChip(
    capsule: PromptCapsule,
    modifier: Modifier = Modifier,
    isBinaryAttachment: Boolean = false,
    onRemove: (() -> Unit)? = null,
    removeContentDescription: String? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val isComposerChip = onRemove != null
    val palette = resolvePromptCapsuleColors(
        kind = capsule.kind,
        colors = colors,
        isInlineUserTag = !isComposerChip && !isBinaryAttachment,
    )
    val isFileOrFolder = !isBinaryAttachment &&
        (capsule.kind == PromptCapsuleKind.FILE || capsule.kind == PromptCapsuleKind.FOLDER)
    val leadingIcon = if (isBinaryAttachment) Icons.Rounded.AttachFile else promptCapsuleIcon(capsule.kind)
    val iconTint = if (isBinaryAttachment) colors.slotIonBlue else palette.iconTint
    val isMonoLabel = isFileOrFolder || capsule.kind.isSlashStyle

    // Board 057: Composer attachment chips are 32dp r8 tonal chips with MIT file icon + 13sp mono + 16dp ×
    val chipShape = if (isComposerChip) RoundedCornerShape(style.radii.chip) else CircleShape
    val chipBorder = if (!palette.drawPillChrome || (isComposerChip && !capsule.kind.isSlashStyle)) {
        null
    } else {
        BorderStroke(0.9.dp, palette.border)
    }

    Surface(
        shape = chipShape,
        color = palette.fill,
        border = chipBorder,
        modifier = if (isComposerChip) modifier.height(32.dp) else modifier,
    ) {
        Row(
            modifier = Modifier.padding(
                start = if (isFileOrFolder || leadingIcon != null) 8.dp else 10.dp,
                end = if (isComposerChip) 8.dp else 10.dp,
                top = if (isComposerChip) 0.dp else 4.dp,
                bottom = if (isComposerChip) 0.dp else 4.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (isComposerChip) 6.dp else 5.dp),
        ) {
            if (isFileOrFolder) {
                AntigravityFileIcon(
                    path = capsule.label,
                    isDirectory = capsule.kind == PromptCapsuleKind.FOLDER,
                    size = if (isComposerChip) 14.dp else 13.dp,
                    container = AntigravityFileIconContainer.BARE,
                )
            } else if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(if (isComposerChip) 14.dp else 12.5.dp),
                )
            }
            Text(
                text = capsule.label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = if (isMonoLabel) FontFamily.Monospace else FontFamily.Default,
                    fontSize = if (isComposerChip) 13.sp else 12.sp,
                    fontWeight = if (capsule.kind.isSlashStyle) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (onRemove != null) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = removeContentDescription ?: "Remove ${capsule.label}",
                    tint = if (capsule.kind.isSlashStyle) {
                        palette.foreground.copy(alpha = 0.78f)
                    } else {
                        colors.inkSecondary
                    },
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onRemove),
                )
            }
        }
    }
}

/**
 * Renders a user prompt containing inline `/` slash command and `@` mention capsules natively
 * inside wrapping multi-line Compose [Text] via [InlineTextContent] with exact measured pill widths.
 */
@Composable
internal fun UserPromptInlineText(
    parsed: ParsedUserPrompt,
    modifier: Modifier = Modifier,
    textColor: Color = Color.Unspecified,
) {
    val colors = LocalAntigravityColors.current
    val resolvedTextColor = if (textColor == Color.Unspecified) colors.inkReading else textColor
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()

    val bodyStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = 15.5.sp,
        lineHeight = 26.sp,
    )
    val slashTextStyle = MaterialTheme.typography.labelMedium.copy(
        fontSize = 12.5.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 16.sp,
    )
    val mentionTextStyle = MaterialTheme.typography.bodyMedium.copy(
        fontSize = 14.5.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 20.sp,
    )

    val (annotated, inlineContent) = remember(parsed, colors.isDark, density.density, density.fontScale) {
        val contentMap = LinkedHashMap<String, InlineTextContent>()
        val built = buildAnnotatedString {
            var capsuleIndex = 0
            for (seg in parsed.segments) {
                when (seg) {
                    is UserPromptInlineSegment.Text -> append(seg.value)
                    is UserPromptInlineSegment.Capsule -> {
                        val capsule = seg.capsule
                        val id = "prompt-capsule-$capsuleIndex"
                        capsuleIndex += 1
                        val altText = if (capsule.kind == PromptCapsuleKind.SLASH_COMMAND) {
                            capsule.label
                        } else {
                            "@${capsule.label}"
                        }
                        appendInlineContent(id = id, alternateText = altText)

                        val drawChrome = capsule.kind.isSlashStyle
                        val icon = promptCapsuleIcon(capsule.kind)
                        val pillStyle: TextStyle = if (drawChrome) slashTextStyle else mentionTextStyle
                        val measured = textMeasurer.measure(
                            text = capsule.label,
                            style = pillStyle,
                            maxLines = 1,
                        )
                        val maxPillWidthPx = with(density) { 248.dp.toPx() }
                        val outerHorizontalPx = with(density) { (if (drawChrome) 4.dp else 2.dp).toPx() }
                        val outerVerticalPx = with(density) { (if (drawChrome) 3.dp else 1.dp).toPx() }
                        val iconExtraPx = with(density) {
                            if (icon != null) (if (drawChrome) (12.dp + 4.dp) else (13.5.dp + 3.5.dp)).toPx() else 0f
                        }
                        val horizontalPaddingPx = with(density) {
                            if (drawChrome) {
                                (if (icon != null) 7.dp else 8.5.dp).toPx() + 8.5.dp.toPx()
                            } else {
                                3.dp.toPx()
                            }
                        }
                        val rawWidthPx = measured.size.width + iconExtraPx + horizontalPaddingPx + outerHorizontalPx + with(density) { 3.dp.toPx() }
                        val clampedWidthPx = rawWidthPx.coerceAtMost(maxPillWidthPx)
                        val pillHeightPx = if (drawChrome) {
                            maxOf(
                                measured.size.height + with(density) { 5.5.dp.toPx() },
                                with(density) { 21.5.dp.toPx() },
                            ) + outerVerticalPx
                        } else {
                            maxOf(
                                measured.size.height + with(density) { 2.dp.toPx() },
                                with(density) { 20.dp.toPx() },
                            ) + outerVerticalPx
                        }

                        val widthSp = with(density) { clampedWidthPx.toSp() }
                        val heightSp = with(density) { pillHeightPx.toSp() }

                        contentMap[id] = InlineTextContent(
                            placeholder = Placeholder(
                                width = widthSp,
                                height = heightSp,
                                placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                            ),
                        ) {
                            val liveColors = LocalAntigravityColors.current
                            val palette = resolvePromptCapsuleColors(
                                kind = capsule.kind,
                                colors = liveColors,
                                isInlineUserTag = true,
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(
                                        horizontal = if (palette.drawPillChrome) 2.dp else 1.dp,
                                        vertical = if (palette.drawPillChrome) 1.5.dp else 0.5.dp,
                                    ),
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = palette.fill,
                                    border = if (palette.drawPillChrome) BorderStroke(0.85.dp, palette.border) else null,
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(
                                                start = if (palette.drawPillChrome) (if (icon != null) 6.5.dp else 8.dp) else 1.dp,
                                                end = if (palette.drawPillChrome) 8.dp else 2.dp,
                                            ),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(if (palette.drawPillChrome) 4.dp else 3.5.dp),
                                        ) {
                                            if (icon != null) {
                                                Icon(
                                                    imageVector = icon,
                                                    contentDescription = null,
                                                    tint = palette.iconTint,
                                                    modifier = Modifier.size(if (palette.drawPillChrome) 12.dp else 13.5.dp),
                                                )
                                            }
                                            Text(
                                                text = capsule.label,
                                                style = pillStyle,
                                                color = palette.foreground,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        built to contentMap
    }

    Text(
        text = annotated,
        inlineContent = inlineContent,
        style = bodyStyle,
        color = resolvedTextColor,
        modifier = modifier.semantics {
            contentDescription = parsed.accessibilityText
        },
    )
}

private fun ComposerAttachmentChip.isBinaryAttachmentKind(): Boolean =
    kind == ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT ||
        kind == ComposerAttachmentChip.Kind.PDF_DOCUMENT ||
        kind == ComposerAttachmentChip.Kind.AUDIO_CLIP ||
        kind == ComposerAttachmentChip.Kind.VIDEO_CLIP

/**
 * Renders user prompt text (with inline `/` slash and `@` mention capsules when present) plus any
 * attached [ComposerAttachmentChip] pills inside a user message bubble (sent or inline queued).
 */
@Composable
internal fun UserPromptBubbleTextContent(
    text: String,
    attachments: List<ComposerAttachmentChip> = emptyList(),
    fallbackLabel: String? = null,
    textColor: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val resolvedTextColor = if (textColor == Color.Unspecified) colors.inkReading else textColor
    val trimmedText = text.trim()
    val parsedPrompt = remember(trimmedText) {
        UserPromptCapsuleParser.parse(
            promptText = trimmedText,
            attachedMentions = emptyList(),
        )
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (trimmedText.isNotEmpty()) {
            if (parsedPrompt.hasInlineCapsules) {
                UserPromptInlineText(
                    parsed = parsedPrompt,
                    textColor = resolvedTextColor,
                )
            } else {
                Text(
                    text = trimmedText,
                    style = style.typography.body.copy(
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                    ),
                    color = resolvedTextColor,
                )
            }
        } else if (attachments.isEmpty() && !fallbackLabel.isNullOrBlank()) {
            Text(
                text = fallbackLabel,
                style = style.typography.body.copy(
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                ),
                color = resolvedTextColor,
            )
        }

        if (attachments.isNotEmpty()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                attachments.forEach { chip ->
                    val capsule = remember(chip.id, chip.kind, chip.label) {
                        UserPromptCapsuleParser.fromComposerChip(chip)
                    }
                    PromptCapsuleChip(
                        capsule = capsule,
                        isBinaryAttachment = chip.isBinaryAttachmentKind(),
                    )
                }
            }
        }
    }
}

/**
 * Lightweight 1:1 [VisualTransformation] that accent-styles leading `/command` tokens (Board 059)
 * and inline `@mention` tokens (Board 058) in the composer `BasicTextField` without modifying
 * character indices or interfering with CJK IME input.
 */
internal class SlashCommandHighlightVisualTransformation(
    private val accentColor: Color,
    private val chipBgColor: Color,
    private val highlightMentions: Boolean = true,
) : VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): TransformedText {
        val raw = text.text
        val slashRanges = UserPromptCapsuleParser.leadingSlashCommandRanges(raw)
        val bareLeadingSlash = slashRanges.isEmpty() && raw.startsWith("/")
        val mentionRanges = if (highlightMentions && raw.contains('@')) {
            findInlineMentionRanges(raw)
        } else {
            emptyList()
        }
        if (slashRanges.isEmpty() && !bareLeadingSlash && mentionRanges.isEmpty()) {
            return TransformedText(text, OffsetMapping.Identity)
        }
        val styled = buildAnnotatedString {
            append(raw)
            if (bareLeadingSlash) {
                addStyle(
                    style = SpanStyle(
                        color = accentColor,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    start = 0,
                    end = 1,
                )
            }
            for (range in slashRanges) {
                addStyle(
                    style = SpanStyle(
                        color = accentColor,
                        fontWeight = FontWeight.SemiBold,
                        background = chipBgColor,
                    ),
                    start = range.first,
                    end = range.last + 1,
                )
            }
            for (range in mentionRanges) {
                addStyle(
                    style = SpanStyle(
                        color = accentColor,
                        fontWeight = FontWeight.Medium,
                        background = accentColor.copy(alpha = 0.14f),
                    ),
                    start = range.first,
                    end = range.last + 1,
                )
            }
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SlashCommandHighlightVisualTransformation) return false
        return accentColor == other.accentColor &&
            chipBgColor == other.chipBgColor &&
            highlightMentions == other.highlightMentions
    }

    override fun hashCode(): Int {
        var result = accentColor.hashCode()
        result = 31 * result + chipBgColor.hashCode()
        result = 31 * result + highlightMentions.hashCode()
        return result
    }

    companion object {
        private val INLINE_MENTION_REGEX = Regex("(?<=^|\\s)@[A-Za-z0-9_./:-]*")

        private fun findInlineMentionRanges(raw: String): List<IntRange> {
            val matches = ArrayList<IntRange>()
            for (match in INLINE_MENTION_REGEX.findAll(raw)) {
                matches.add(match.range)
            }
            return matches
        }
    }
}
