package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.wholeLines
import dev.antigravity.shared.model.TopBarPolicy
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.WorkingButton
import kotlin.math.ceil
import kotlin.math.max

/**
 * Reusable native Material 3 navigation back button for pushed secondary screens.
 *
 * Follows Material 3 Top App Bar guidelines (`v2-ds-standard`):
 * - Guaranteed `48dp × 48dp` minimum touch target (`metrics.minTouchTarget`)
 * - Native circular Material 3 [IconButton] state layer and ripple
 * - RTL-mirrored `24dp` (`iconSizes.androidBar`) [Icons.AutoMirrored.Rounded.ArrowBack] tinted in `inkReading`
 */
@Composable
fun AntigravityBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = UeWords.back(LocalAppLanguage.current),
    tint: Color = LocalAntigravityColors.current.inkReading,
) {
    PocketIonTopBarIconButton(
        icon = Icons.AutoMirrored.Rounded.ArrowBack,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier,
        tint = tint,
    )
}

/**
 * Standardized `48×48dp` circular Material 3 Top App Bar icon button (`v2-ds-standard` + Android boards).
 * While it works a ring takes the place of its glyph; its size and its name stay.
 */
@Composable
fun PocketIonTopBarIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = LocalAntigravityColors.current.inkReading,
    iconSize: Dp = LocalPocketIonStyle.current.iconSizes.androidBar,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    /** Read aloud while it works. Null: "Working". */
    workingLabel: String? = null,
) {
    val style = LocalPocketIonStyle.current
    val showsRing = rememberWorkingRing(isLoading)
    val looksDisabled = WorkingButton.looksDisabled(enabled, isLoading || showsRing)
    val glyphColor = if (looksDisabled) tint.copy(alpha = 0.4f) else tint
    IconButton(
        onClick = onClick,
        enabled = WorkingButton.takesTaps(enabled, isLoading),
        modifier = modifier
            .defaultMinSize(
                minWidth = style.metrics.minTouchTarget,
                minHeight = style.metrics.minTouchTarget,
            )
            .pocketIonWorking(isLoading, workingLabel),
    ) {
        PocketIonWorkingContent(showsRing = showsRing, color = glyphColor) { contentModifier ->
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = glyphColor,
                modifier = contentModifier.size(iconSize),
            )
        }
    }
}

/** The tag of a page's title and of the line under it, the same as on iPhone. */
const val PAGE_BAR_TITLE_TAG = "page-bar-title"
const val PAGE_BAR_SUBTITLE_TAG = "page-bar-subtitle"

/**
 * The bar at the top of every page (`STANDARD.md`, "Top bar"): the way back, the title with an optional second line,
 * and at most two actions. All sizes are in [UeSpec.Bar]. What a page shows first starts
 * [TopBarPolicy.contentTop] below it.
 *
 * A title without room gets smaller, then it is cut. With very large text it leaves the row and stands below the
 * buttons, which keep their place, so that a menu that is open stays open.
 *
 * @param titleOverflow how [title] and [subtitle] are cut in the bar: in the middle for a file's name, whose end says
 * what it is. Under the bar they have more than one line, and those can only be cut at the end.
 * @param titleColor another ink than the page's only over something that is dark in either theme.
 * @param titleContent takes the place of [title] and [subtitle]: the computer on Home, the two lines of a conversation.
 * @param titleStaysInBar only for a [titleContent] that is a control and not a title.
 * @param centerTitle centers [title] and [subtitle] on the bar using symmetric clearance for both sides' buttons.
 */
@Composable
fun PocketIonTopAppBar(
    title: String,
    modifier: Modifier = Modifier,
    onNavigateBack: (() -> Unit)? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
    subtitle: String? = null,
    /** In the place of [subtitle] when the second line is more than words. */
    subtitleContent: (@Composable () -> Unit)? = null,
    titleTag: String = PAGE_BAR_TITLE_TAG,
    titleOverflow: TextOverflow = TextOverflow.Ellipsis,
    titleColor: Color = LocalPocketIonStyle.current.colors.inkReading,
    subtitleColor: Color = LocalPocketIonStyle.current.colors.inkSecondary,
    titleContent: (@Composable () -> Unit)? = null,
    titleStaysInBar: Boolean = false,
    centerTitle: Boolean = false,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val isUnderBar = !titleStaysInBar &&
        TopBarPolicy.titlePlace(LocalDensity.current.fontScale) == TopBarPolicy.TitlePlace.UNDER_BAR
    val hasTitle = titleContent != null || title.isNotBlank() || !subtitle.isNullOrBlank() || subtitleContent != null
    val hasNavigation = navigationIcon != null || onNavigateBack != null
    val titleBlock: @Composable (Modifier) -> Unit = { blockModifier ->
        Box(
            modifier = blockModifier.barPart(TITLE_ORDER),
            contentAlignment = if (centerTitle) Alignment.Center else Alignment.CenterStart,
        ) {
            if (titleContent != null) {
                titleContent()
            } else {
                TitleAndSubtitle(
                    title = title,
                    subtitle = subtitle,
                    subtitleContent = subtitleContent,
                    titleTag = titleTag,
                    overflow = if (isUnderBar) TextOverflow.Ellipsis else titleOverflow,
                    titleColor = titleColor,
                    subtitleColor = subtitleColor,
                    isUnderBar = isUnderBar,
                    centered = centerTitle,
                )
            }
        }
    }

    val barRowModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = UeSpec.Bar.HEIGHT.dp)
        .padding(horizontal = ButtonToEdge)
    val leadingSlot: (@Composable () -> Unit)? = if (hasNavigation) {
        {
            Box(modifier = Modifier.barPart(NAVIGATION_ORDER)) {
                if (navigationIcon != null) navigationIcon() else onNavigateBack?.let { AntigravityBackButton(onClick = it) }
            }
        }
    } else {
        null
    }
    val trailingSlot: (@Composable () -> Unit)? = if (actions != null) {
        {
            Row(
                modifier = Modifier.barPart(ACTIONS_ORDER),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(UeSpec.Bar.GAP.dp),
                content = actions,
            )
        }
    } else {
        null
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics { isTraversalGroup = true },
    ) {
        if (centerTitle) {
            CenteredTopBarRow(
                modifier = barRowModifier,
                leading = leadingSlot,
                title = if (hasTitle && !isUnderBar) {
                    { titleBlock(Modifier) }
                } else {
                    null
                },
                trailing = trailingSlot,
            )
        } else {
            Row(
                modifier = barRowModifier,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(UeSpec.Bar.GAP.dp),
            ) {
                leadingSlot?.invoke()
                if (hasTitle && !isUnderBar) {
                    titleBlock(
                        Modifier
                            .weight(1f)
                            .padding(
                                start = if (hasNavigation) 0.dp else TextToButtonEdge,
                                end = if (actions != null) 0.dp else TextToButtonEdge,
                            ),
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
                trailingSlot?.invoke()
            }
        }
        if (hasTitle && isUnderBar) {
            titleBlock(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = UeSpec.Distance.EDGE.dp)
                    .padding(top = TitleUnderRow, bottom = UeSpec.Distance.INLINE.dp),
            )
        }
    }
}

private const val SLOT_LEADING = "leading"
private const val SLOT_TITLE = "title"
private const val SLOT_TRAILING = "trailing"

/**
 * Places [leading] at the start, [trailing] at the end, and [title] dead-center on the bar by reserving
 * symmetric horizontal clearance equal to the wider side's buttons plus gap.
 */
@Composable
private fun CenteredTopBarRow(
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)?,
    title: (@Composable () -> Unit)?,
    trailing: (@Composable () -> Unit)?,
) {
    Layout(
        modifier = modifier,
        content = {
            if (leading != null) Box(Modifier.layoutId(SLOT_LEADING)) { leading() }
            if (title != null) Box(Modifier.layoutId(SLOT_TITLE)) { title() }
            if (trailing != null) Box(Modifier.layoutId(SLOT_TRAILING)) { trailing() }
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val leadingPlaceable = measurables.firstOrNull { it.layoutId == SLOT_LEADING }?.measure(loose)
        val trailingPlaceable = measurables.firstOrNull { it.layoutId == SLOT_TRAILING }?.measure(loose)

        val gapPx = UeSpec.Bar.GAP.dp.roundToPx()
        val edgePx = TextToButtonEdge.roundToPx()
        val leadingWidth = leadingPlaceable?.width ?: 0
        val trailingWidth = trailingPlaceable?.width ?: 0
        val leadingClearance = if (leadingWidth > 0) leadingWidth + gapPx else edgePx
        val trailingClearance = if (trailingWidth > 0) trailingWidth + gapPx else edgePx
        val symmetricClearance = max(leadingClearance, trailingClearance)

        val titlePlaceable = measurables.firstOrNull { it.layoutId == SLOT_TITLE }?.measure(
            if (constraints.hasBoundedWidth) {
                loose.copy(maxWidth = (constraints.maxWidth - 2 * symmetricClearance).coerceAtLeast(0))
            } else {
                loose
            },
        )
        val totalWidth = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            max(constraints.minWidth, (titlePlaceable?.width ?: 0) + 2 * symmetricClearance)
        }
        val height = maxOf(
            constraints.minHeight,
            leadingPlaceable?.height ?: 0,
            titlePlaceable?.height ?: 0,
            trailingPlaceable?.height ?: 0,
        )

        layout(totalWidth, height) {
            leadingPlaceable?.placeRelative(
                x = 0,
                y = (height - leadingPlaceable.height) / 2,
            )
            titlePlaceable?.placeRelative(
                x = (totalWidth - titlePlaceable.width) / 2,
                y = (height - titlePlaceable.height) / 2,
            )
            trailingPlaceable?.placeRelative(
                x = totalWidth - trailingPlaceable.width,
                y = (height - trailingPlaceable.height) / 2,
            )
        }
    }
}

@Composable
private fun TitleAndSubtitle(
    title: String,
    subtitle: String?,
    subtitleContent: (@Composable () -> Unit)?,
    titleTag: String,
    overflow: TextOverflow,
    titleColor: Color,
    subtitleColor: Color,
    isUnderBar: Boolean,
    centered: Boolean = false,
) {
    val style = LocalPocketIonStyle.current
    val titleStyle = style.typography.titleLarge.copy(lineHeight = TITLE_LINE).wholeLines()
    val textAlign = if (centered) TextAlign.Center else TextAlign.Unspecified
    Column(
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(UeSpec.Distance.LINES.dp),
    ) {
        if (title.isNotBlank()) {
            Text(
                text = title,
                style = titleStyle,
                color = titleColor,
                textAlign = textAlign,
                autoSize = if (isUnderBar) null else ShrinkToFit(titleStyle.fontSize),
                maxLines = if (isUnderBar) UeSpec.Bar.TITLE_LINES else 1,
                overflow = overflow,
                modifier = Modifier
                    .semantics { heading() }
                    .testTag(titleTag),
            )
        }
        if (subtitleContent != null) {
            subtitleContent()
        } else if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = style.typography.bodyMedium.wholeLines(),
                color = subtitleColor,
                textAlign = textAlign,
                maxLines = if (isUnderBar) UeSpec.Bar.SUBTITLE_LINES else 1,
                overflow = overflow,
                modifier = Modifier.testTag(PAGE_BAR_SUBTITLE_TAG),
            )
        }
    }
}

/** TalkBack reads a bar in the order of its parts, also when the title stands below the buttons. */
private fun Modifier.barPart(order: Float): Modifier = semantics {
    isTraversalGroup = true
    traversalIndex = order
}

private const val NAVIGATION_ORDER = 0f
private const val TITLE_ORDER = 1f
private const val ACTIONS_ORDER = 2f

/**
 * The full size if one line of it fits, else the largest that does, down to [TopBarPolicy.leastTitleSize].
 *
 * `TextAutoSize.StepBased` counts its steps up from the smallest size, so a title with room would end at 21.6, not 22.
 */
internal data class ShrinkToFit(val fullSize: TextUnit) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        fun fits(size: Float) = !performLayout(constraints, text, size.sp).isLineEllipsized(0)

        val full = fullSize.value
        val least = TopBarPolicy.leastTitleSize(full)
        if (fits(full)) return fullSize
        if (!fits(least)) return least.sp
        var fitting = 0
        var cut = ceil((full - least) / SHRINK_STEP).toInt()
        while (cut - fitting > 1) {
            val middle = (fitting + cut) / 2
            if (fits(least + middle * SHRINK_STEP)) fitting = middle else cut = middle
        }
        return (least + fitting * SHRINK_STEP).sp
    }
}

private const val SHRINK_STEP = 0.5f
private val TITLE_LINE = 30.sp

/** A button is larger than its glyph. This far from the edge, the glyph is on the page's margin. */
private val ButtonToEdge = (UeSpec.Distance.EDGE - (UeSpec.Button.BAR - UeSpec.Icon.BAR) / 2).dp

/** What a text at the end of the row needs on top of [ButtonToEdge] to be on the page's margin. */
private val TextToButtonEdge = UeSpec.Distance.EDGE.dp - ButtonToEdge

/** The row has a part of the distance from its buttons to a title below them already. */
private val TitleUnderRow = max(0, UeSpec.Distance.INLINE - (UeSpec.Bar.HEIGHT - UeSpec.Button.BAR) / 2).dp
