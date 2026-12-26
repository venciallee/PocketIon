package dev.antigravity.android.core.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.shared.model.UeSpec
import kotlin.math.ceil
import kotlin.math.floor

/**
 * `● MacBook Pro · Syncing ⌄`: which computer, and how it is. Name and [word] are two texts: the name never
 * moves or fades, and it is the one that gets shorter. [word] isn't read aloud, so say it in the
 * `stateDescription` of what is tapped.
 *
 * Going from one of [steadyWords] to another keeps the width, and all of them fit at every text size.
 */
@Composable
fun PocketIonHostPill(
    name: String,
    word: String?,
    mark: PocketIonHostMark,
    slot: PocketIonAccentSlot,
    modifier: Modifier = Modifier,
    /** For the dot, the halo and the ring alone: the launch lands on them. */
    markModifier: Modifier = Modifier,
    /** Which computer it is, read aloud, while something else is drawn in place of [name]. */
    spokenName: String = name,
    steadyWords: List<String> = emptyList(),
    /** What the arrow does, read aloud. Null: there is nothing to pick from, and no arrow. */
    switchLabel: String? = null,
    allowsHalo: Boolean = true,
    animated: Boolean = true,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val base = style.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
        val textStyle = fittingStyle(base, words = steadyWords + listOfNotNull(word), room = maxWidth)
        Surface(
            shape = CircleShape,
            color = Color.Transparent,
            border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = UeSpec.Computer.HEIGHT.dp)
                    .padding(horizontal = UeSpec.Distance.INSET.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(UeSpec.Distance.INLINE.dp),
            ) {
                PocketIonHostMark(mark = mark, slot = slot, allowsHalo = allowsHalo, animated = animated, modifier = markModifier)
                Row(modifier = Modifier.weight(1f, fill = false), verticalAlignment = Alignment.CenterVertically) {
                    HostName(name, spokenName, textStyle, colors.inkReading, Modifier.weight(1f, fill = false))
                    HostWord(word, steadyWords, textStyle, colors.inkReading, animated)
                }
                if (switchLabel != null) {
                    Icon(
                        imageVector = LineGlyphs.ChevronDown,
                        contentDescription = switchLabel,
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(ChevronSize),
                    )
                }
            }
        }
    }
}

/** A name that is cut takes only the room of what is left of it, so that the word follows without a hole. */
@Composable
private fun HostName(name: String, spokenName: String, style: TextStyle, color: Color, modifier: Modifier) {
    val line = remember { DrawnLine() }
    Text(
        text = name,
        style = style,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { text ->
            line.left = floor(text.getLineLeft(0)).toInt()
            line.right = ceil(text.getLineRight(0)).toInt()
        },
        modifier = modifier
            .layout { text, constraints ->
                val placeable = text.measure(constraints)
                val width = (line.right - line.left).coerceIn(0, placeable.width)
                layout(width, placeable.height) { placeable.place(-line.left, 0) }
            }
            .then(if (spokenName == name) Modifier else Modifier.semantics { contentDescription = spokenName }),
    )
}

/** Written while the text is measured and read right after that, so nothing has to follow it. */
private class DrawnLine(var left: Int = 0, var right: Int = 0)

@Composable
private fun HostWord(word: String?, steadyWords: List<String>, style: TextStyle, color: Color, animated: Boolean) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val steadyWidth = remember(steadyWords, style, density) {
        with(density) { (steadyWords.maxOfOrNull { measurer.measure(withDot(it), style).size.width } ?: 0).toDp() }
    }
    val moves = !LocalPocketIonStyle.current.reducedMotion
    val rise = with(density) { UeSpec.Motion.Word.RISE.dp.roundToPx() }
    AnimatedContent(
        targetState = word,
        transitionSpec = { if (animated) wordChange(rise, moves) else ContentTransform(fadeIn(snap()), fadeOut(snap()), sizeTransform = null) },
        // While the width follows, the arrow is where this room ends and never on the word. Only the width cuts:
        // the height starts at nothing too, and the word comes from below.
        modifier = Modifier.drawWithContent {
            val tall = UeSpec.Computer.HEIGHT.dp.toPx()
            clipRect(top = -tall, bottom = size.height + tall) { this@drawWithContent.drawContent() }
        },
        contentAlignment = Alignment.CenterStart,
        label = "hostWord",
    ) { shown ->
        if (shown != null) {
            Text(
                text = withDot(shown),
                style = style,
                color = color,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .widthIn(min = if (shown in steadyWords) steadyWidth else 0.dp)
                    .clearAndSetSemantics { testTag = "host-switcher-word" },
            )
        }
    }
}

/** The old word leaves upwards, the new one comes from below, and the capsule follows its width. */
private fun wordChange(rise: Int, moves: Boolean): ContentTransform {
    val word = UeSpec.Motion.Word
    if (!moves) {
        val fade = tween<Float>(UeSpec.Motion.Base.FADE)
        // A narrower capsule waits for the old word to be gone, or that word would lie on the arrow while it fades.
        val width = SizeTransform(clip = false) { old, new -> snap(if (new.width < old.width) UeSpec.Motion.Base.FADE else 0) }
        return ContentTransform(fadeIn(fade), fadeOut(fade), sizeTransform = width)
    }
    return ContentTransform(
        targetContentEnter = fadeIn(tween(word.ENTER, word.AFTER)) + slideInVertically(tween(word.ENTER, word.AFTER)) { rise },
        initialContentExit = fadeOut(tween(word.LEAVE)) + slideOutVertically(tween(word.LEAVE)) { -rise },
        sizeTransform = SizeTransform(clip = false) { _, _ ->
            spring(UeSpec.Motion.Spring.WIDTH_DAMPING, UeSpec.Motion.Spring.WIDTH_STIFFNESS, IntSize.VisibilityThreshold)
        },
    )
}

/** As large as the text settings ask for, as long as every word and the start of the name fit into [room]. */
@Composable
private fun fittingStyle(base: TextStyle, words: List<String>, room: Dp): TextStyle {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    return remember(base, words, room, density) {
        val fixed = (2 * UeSpec.Distance.INSET + 2 * UeSpec.Distance.INLINE + UeSpec.Computer.MARK).dp + ChevronSize
        val text = with(density) { (room - fixed).toPx() }
        val needed = words.maxOfOrNull { measurer.measure(ShortestName + withDot(it), base).size.width } ?: 0
        val share = if (needed == 0) 1f else (text / needed).coerceIn(SmallestShare, 1f)
        // In pixels: large text sizes don't grow in step with their number.
        if (share == 1f) base else with(density) {
            base.copy(fontSize = (base.fontSize.toPx() * share).toSp(), lineHeight = (base.lineHeight.toPx() * share).toSp())
        }
    }
}

private fun withDot(word: String) = " · $word"

private val ChevronSize = 14.dp
private const val ShortestName = "Mac…"
private const val SmallestShare = 0.5f
