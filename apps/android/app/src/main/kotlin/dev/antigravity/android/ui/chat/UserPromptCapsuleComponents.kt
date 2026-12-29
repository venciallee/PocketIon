package dev.antigravity.android.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityFileIconContainer
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.KnownCommands
import dev.antigravity.shared.model.ParsedUserPrompt
import dev.antigravity.shared.model.PromptCapsule
import dev.antigravity.shared.model.PromptCapsuleGlyph
import dev.antigravity.shared.model.PromptCapsuleKind
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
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

/** The commands and skills the phone knows by name, for every page that shows what was added to a message. */
internal val LocalKnownCommands = compositionLocalOf { KnownCommands.BUILT_IN }

/** The one colour of a chip, in its glyph. [ink] is the colour of the text it stands with. */
internal fun promptCapsuleGlyphColor(
    glyph: PromptCapsuleGlyph,
    colors: AntigravityExtendedColors,
    ink: Color = colors.inkReading,
): Color = when (glyph) {
    PromptCapsuleGlyph.AUTOMATION -> colors.slotViolet
    PromptCapsuleGlyph.SKILL, PromptCapsuleGlyph.PLUGIN -> colors.slotCyan
    PromptCapsuleGlyph.BROWSER -> colors.slotEmerald
    PromptCapsuleGlyph.COMMAND -> ink
    PromptCapsuleGlyph.FILE, PromptCapsuleGlyph.OTHER -> colors.inkSecondary
}

private fun promptCapsuleIcon(capsule: PromptCapsule): ImageVector = when (capsule.glyph) {
    PromptCapsuleGlyph.AUTOMATION -> SolidGlyphs.Clock
    PromptCapsuleGlyph.SKILL -> SolidGlyphs.Sparkle
    PromptCapsuleGlyph.PLUGIN -> SolidGlyphs.Puzzle
    PromptCapsuleGlyph.BROWSER -> SolidGlyphs.Globe
    PromptCapsuleGlyph.COMMAND -> LineGlyphs.Terminal
    PromptCapsuleGlyph.FILE, PromptCapsuleGlyph.OTHER -> when (capsule.kind) {
        PromptCapsuleKind.CONVERSATION -> Icons.Rounded.ChatBubbleOutline
        PromptCapsuleKind.REPOSITORY -> Icons.Rounded.AccountTree
        PromptCapsuleKind.CODE -> Icons.Rounded.Code
        PromptCapsuleKind.QUOTE -> Icons.Rounded.FormatQuote
        PromptCapsuleKind.RULE -> Icons.Rounded.Gavel
        PromptCapsuleKind.MCP -> Icons.Rounded.Build
        PromptCapsuleKind.TERMINAL, PromptCapsuleKind.CONSOLE -> LineGlyphs.Terminal
        PromptCapsuleKind.GOOGLE_DRIVE -> Icons.Rounded.CloudQueue
        PromptCapsuleKind.LINK -> Icons.Rounded.Link
        PromptCapsuleKind.KNOWLEDGE -> Icons.AutoMirrored.Rounded.MenuBook
        PromptCapsuleKind.ACTIVITY -> Icons.Rounded.History
        PromptCapsuleKind.DYNAMIC_CONTEXT -> Icons.Rounded.Tune
        else -> Icons.Rounded.AlternateEmail
    }
}

@Composable
private fun PromptCapsuleGlyphIcon(capsule: PromptCapsule, size: Dp, ink: Color) {
    if (capsule.glyph == PromptCapsuleGlyph.FILE) {
        AntigravityFileIcon(
            path = capsule.targetUri ?: capsule.label,
            modifier = Modifier.alpha(ink.alpha),
            isDirectory = capsule.kind == PromptCapsuleKind.FOLDER,
            size = size,
            container = AntigravityFileIconContainer.BARE,
        )
        return
    }
    val colors = LocalAntigravityColors.current
    val tint = if (capsule.glyph == PromptCapsuleGlyph.OTHER && capsule.webUrl != null) {
        colors.accentPeriwinkle
    } else {
        promptCapsuleGlyphColor(capsule.glyph, colors, ink)
    }
    Icon(
        imageVector = promptCapsuleIcon(capsule),
        contentDescription = null,
        tint = tint.copy(alpha = tint.alpha * if (tint == ink) 1f else ink.alpha),
        modifier = Modifier.size(size),
    )
}

/**
 * What is added to a message: a quiet chip without a border, only its glyph has a colour. With [onRemove] it has a ✕,
 * and nothing but the ✕ takes it away.
 */
@Composable
internal fun PromptCapsuleChip(
    capsule: PromptCapsule,
    modifier: Modifier = Modifier,
    onRemove: (() -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val spokenName = capsule.spokenName(LocalAppLanguage.current)
    // Not clipped, so that the ✕ can be touched outside the chip as well.
    Row(
        modifier = modifier
            .heightIn(min = UeSpec.Button.CHIP.dp)
            .background(style.glass.nestedChipFill, RoundedCornerShape(style.radii.chip))
            .padding(
                start = UeSpec.Chip.BEFORE.dp,
                end = (if (onRemove == null) UeSpec.Chip.BEFORE else UeSpec.Chip.BETWEEN).dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(UeSpec.Chip.BETWEEN.dp),
    ) {
        PromptCapsuleGlyphIcon(capsule, size = UeSpec.Chip.GLYPH.dp, ink = style.colors.inkReading)
        Text(
            text = capsule.label,
            style = style.typography.labelLarge,
            color = style.colors.inkReading,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
            modifier = Modifier
                .weight(1f, fill = false)
                .semantics { contentDescription = spokenName },
        )
        if (onRemove != null) RemoveChipButton(capsule.label, onRemove)
    }
}

@Composable
private fun RemoveChipButton(name: String, onRemove: () -> Unit) {
    val removeLabel = UeWords.removeWhat(name, LocalAppLanguage.current)
    Box(
        modifier = Modifier
            .size(UeSpec.Chip.REMOVE_ROOM.dp)
            .clickable(
                interactionSource = null,
                indication = ripple(bounded = false),
                role = Role.Button,
                onClick = onRemove,
            )
            .semantics { contentDescription = removeLabel },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = LineGlyphs.Close,
            contentDescription = null,
            tint = LocalAntigravityColors.current.inkMuted,
            modifier = Modifier.size(UeSpec.Chip.REMOVE.dp),
        )
    }
}

/**
 * Shows [items] and lets them come and go: a fade that also grows a little, only the fade with Reduce Motion. What is
 * there from the start just stands there. Once the last one has gone only [whenEmpty] is left.
 */
@Composable
internal fun <T> ComingAndGoing(
    items: List<T>,
    keyOf: (T) -> String,
    container: @Composable (content: @Composable () -> Unit) -> Unit,
    whenEmpty: @Composable () -> Unit = {},
    item: @Composable (T) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val onScreen = remember { ItemsOnScreen<T>() }.also { it.update(items, keyOf) }.items
    if (onScreen.isEmpty()) {
        whenEmpty()
        return
    }
    container {
        onScreen.forEach { shown ->
            key(shown.key) {
                AnimatedVisibility(
                    visibleState = shown.visibility,
                    enter = AntigravityMotion.Sheet.popoverEnter(style.profile, style.reducedMotion),
                    exit = AntigravityMotion.Sheet.popoverExit(style.reducedMotion),
                    label = "added-chip",
                ) {
                    item(shown.item)
                }
            }
        }
    }
}

private class ItemOnScreen<T>(val item: T, val key: String, val visibility: MutableTransitionState<Boolean>)

/** Keeps an item that was taken away until it has faded out. */
private class ItemsOnScreen<T> {
    private var isFirst = true
    var items: List<ItemOnScreen<T>> = emptyList()
        private set

    fun update(wanted: List<T>, key: (T) -> String) {
        val before = items.associateBy { it.key }
        val wantedKeys = wanted.map(key)
        val next = wanted.zip(wantedKeys) { item, itemKey ->
            ItemOnScreen(item, itemKey, before[itemKey]?.visibility ?: MutableTransitionState(isFirst))
        }.toMutableList()
        items.forEachIndexed { place, leaving ->
            if (leaving.key !in wantedKeys && leaving.visibility.currentState) {
                next.add(place.coerceAtMost(next.size), leaving)
            }
        }
        items = next
        items.forEach { it.visibility.targetState = it.key in wantedKeys }
        isFirst = false
    }
}

private fun glyphId(index: Int): String = "prompt-capsule-$index"

/**
 * A sent message. What was added to it is part of the sentence: its glyph and its name in medium, no box, so a line with
 * a command is as high as the others.
 */
@Composable
internal fun UserPromptInlineText(
    parsed: ParsedUserPrompt,
    modifier: Modifier = Modifier,
    textColor: Color = Color.Unspecified,
    spokenText: String = parsed.accessibilityText,
    opensWebLinks: Boolean = true,
    onOpenLink: ((String) -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val uriHandler = LocalUriHandler.current
    val ink = if (textColor == Color.Unspecified) style.colors.inkReading else textColor
    val linkColor = style.colors.accentPeriwinkle.copy(
        alpha = style.colors.accentPeriwinkle.alpha * ink.alpha,
    )
    val openWebUrl: (String) -> Unit = remember(onOpenLink, uriHandler) {
        { url ->
            if (onOpenLink != null) {
                onOpenLink(url)
            } else {
                runCatching { uriHandler.openUri(url) }
            }
        }
    }
    val capsules = remember(parsed) {
        parsed.segments.filterIsInstance<UserPromptInlineSegment.Capsule>().map { it.capsule }
    }
    val annotated = remember(parsed, opensWebLinks, linkColor, openWebUrl) {
        buildAnnotatedString {
            var index = 0
            for (segment in parsed.segments) {
                when (segment) {
                    is UserPromptInlineSegment.Text -> append(segment.value)
                    is UserPromptInlineSegment.Capsule -> {
                        val webUrl = segment.capsule.webUrl
                        if (webUrl != null) {
                            if (opensWebLinks) {
                                val linkRange = pushLink(
                                    LinkAnnotation.Clickable(
                                        tag = webUrl,
                                        styles = TextLinkStyles(
                                            style = SpanStyle(
                                                fontWeight = FontWeight.Medium,
                                                color = linkColor,
                                            ),
                                        ),
                                        linkInteractionListener = { openWebUrl(webUrl) },
                                    ),
                                )
                                appendInlineContent(id = glyphId(index))
                                append(PromptCapsule.WORD_JOINER)
                                append(segment.capsule.unbrokenLabel)
                                pop(linkRange)
                            } else {
                                appendInlineContent(id = glyphId(index))
                                append(PromptCapsule.WORD_JOINER)
                                withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = linkColor)) {
                                    append(segment.capsule.unbrokenLabel)
                                }
                            }
                        } else {
                            appendInlineContent(id = glyphId(index))
                            append(PromptCapsule.WORD_JOINER)
                            withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append(segment.capsule.unbrokenLabel) }
                        }
                        index += 1
                    }
                }
            }
        }
    }
    val glyphPlace = Placeholder(
        width = (UeSpec.Chip.IN_MESSAGE + UeSpec.Chip.IN_MESSAGE_GAP).sp,
        height = UeSpec.Chip.IN_MESSAGE.sp,
        placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
    )
    val glyphSize = with(LocalDensity.current) { UeSpec.Chip.IN_MESSAGE.sp.toDp() }
    Text(
        text = annotated,
        inlineContent = capsules.withIndex().associate { (index, capsule) ->
            glyphId(index) to InlineTextContent(glyphPlace) { PromptCapsuleGlyphIcon(capsule, glyphSize, ink) }
        },
        style = style.typography.bodyLarge.copy(lineHeightStyle = ChatWholeLines),
        color = ink,
        modifier = modifier.semantics { contentDescription = spokenText },
    )
}

/** What was added to a message without being in its text: on lines of its own under it, written the same way. */
@Composable
internal fun PromptCapsuleWords(
    capsules: List<PromptCapsule>,
    modifier: Modifier = Modifier,
    textColor: Color = Color.Unspecified,
    opensWebLinks: Boolean = true,
    onOpenLink: ((String) -> Unit)? = null,
) {
    val language = LocalAppLanguage.current
    val parsed = remember(capsules) {
        ParsedUserPrompt(
            segments = capsules.flatMapIndexed { index, capsule ->
                val gap = if (index == 0) emptyList() else listOf(UserPromptInlineSegment.Text(WORDS_GAP))
                gap + UserPromptInlineSegment.Capsule(capsule)
            },
            remainingChips = emptyList(),
        )
    }
    UserPromptInlineText(
        parsed = parsed,
        modifier = modifier,
        textColor = textColor,
        spokenText = capsules.joinToString("\n") { it.spokenName(language) },
        opensWebLinks = opensWebLinks,
        onOpenLink = onOpenLink,
    )
}

private const val WORDS_GAP = "   "

/**
 * Renders user prompt text (with inline `/` slash and `@` mention capsules when present) plus the names of any
 * attached [ComposerAttachmentChip] inside a user message bubble (sent or inline queued).
 */
@Composable
internal fun UserPromptBubbleTextContent(
    text: String,
    attachments: List<ComposerAttachmentChip> = emptyList(),
    fallbackLabel: String? = null,
    textColor: Color = Color.Unspecified,
    opensWebLinks: Boolean = true,
    onOpenLink: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val resolvedTextColor = if (textColor == Color.Unspecified) colors.inkReading else textColor
    val trimmedText = text.trim()
    val known = LocalKnownCommands.current
    val parsedPrompt = remember(trimmedText, known) {
        UserPromptCapsuleParser.parse(promptText = trimmedText, known = known)
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(style.spacing.s6),
    ) {
        if (trimmedText.isNotEmpty()) {
            if (parsedPrompt.hasInlineCapsules) {
                UserPromptInlineText(
                    parsed = parsedPrompt,
                    textColor = resolvedTextColor,
                    opensWebLinks = opensWebLinks,
                    onOpenLink = onOpenLink,
                )
            } else {
                Text(
                    text = trimmedText,
                    style = style.typography.bodyLarge.copy(lineHeightStyle = ChatWholeLines),
                    color = resolvedTextColor,
                )
            }
        } else if (attachments.isEmpty() && !fallbackLabel.isNullOrBlank()) {
            Text(
                text = fallbackLabel,
                style = style.typography.bodyLarge.copy(lineHeightStyle = ChatWholeLines),
                color = resolvedTextColor,
            )
        }

        if (attachments.isNotEmpty()) {
            PromptCapsuleWords(
                capsules = remember(attachments) { attachments.map(UserPromptCapsuleParser::fromComposerChip) },
                textColor = resolvedTextColor,
                opensWebLinks = opensWebLinks,
                onOpenLink = onOpenLink,
            )
        }
    }
}

/** The `/command` and the `@name` that are being typed are blue. The text itself stays as it is. */
internal data class SlashCommandHighlightVisualTransformation(
    private val accentColor: Color,
    private val known: KnownCommands = KnownCommands.BUILT_IN,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val ranges = UserPromptCapsuleParser.typedTokenRanges(text.text, known)
        if (ranges.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val styled = buildAnnotatedString {
            append(text.text)
            ranges.forEach { addStyle(SpanStyle(color = accentColor), start = it.first, end = it.last + 1) }
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }
}
