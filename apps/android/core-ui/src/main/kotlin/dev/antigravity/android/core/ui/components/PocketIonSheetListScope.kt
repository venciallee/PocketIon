package dev.antigravity.android.core.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.UeSpec

@DslMarker
annotation class SheetListDsl

/** What is in a sheet: sections, each one box of rows. Everything 16 from the sheet, sections 20 apart. */
@SheetListDsl
class SheetListScope internal constructor() {
    private val blocks = mutableListOf<SheetBlock>()

    /**
     * Rows in one box, with their title over it. The box is drawn here; a row is a [PocketIonListRow] without a
     * `segmentPosition`. A section without rows isn't shown.
     *
     * @param key when two sections can have the same title, or the title changes while the list is open.
     * @param tag for the title, which is the button when there is an [onToggle].
     * @param isOpen only with [onToggle]: closed, the title alone stays.
     * @param onToggle the whole line of the title opens and closes the section, and a chevron at its end says so.
     * @param movesRows rows that come and go while somebody looks make room for each other. Else they only fade.
     * @param isOneText the rows are the lines of one text: nothing between them.
     * @param isCode a command, its output or a file: a piece of content, with the corners of content.
     */
    fun section(
        title: String? = null,
        trailing: (@Composable () -> Unit)? = null,
        key: String? = null,
        tag: String? = null,
        isOpen: Boolean = true,
        onToggle: (() -> Unit)? = null,
        movesRows: Boolean = false,
        isOneText: Boolean = false,
        isCode: Boolean = false,
        rows: SheetSectionScope.() -> Unit,
    ) {
        val groups = SheetSectionScope().apply(rows).groups
        if (groups.none { it.count > 0 }) return
        val toggle = onToggle?.let { SheetToggle(isOpen, it) }
        blocks += SheetBlock.Section(
            key = key ?: title,
            title = title,
            trailing = trailing,
            tag = tag,
            toggle = toggle,
            groups = if (isOpen || toggle == null) groups else emptyList(),
            movesRows = movesRows || toggle != null,
            isOneText = isOneText,
            isCode = isCode,
        )
    }

    /**
     * One thing without a box: a note, a picture, a field.
     *
     * @param belongsAbove a note or a button for the box before it: 8 under it instead of 20.
     */
    fun item(key: String? = null, belongsAbove: Boolean = false, content: @Composable () -> Unit) {
        blocks += SheetBlock.Loose(key, belongsAbove) {
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = PocketIonPopupSpec.edge)) { content() }
        }
    }

    /** Things side by side that scroll to the sheet's sides, chips for example. */
    fun strip(key: String? = null, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
        blocks += SheetBlock.Loose(key) {
            // As high as they are drawn, or they would stand lower than the grey ones before them. A touch still has 48:
            // Compose takes it around a smaller element too.
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                Row(
                    modifier = modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = PocketIonPopupSpec.edge),
                    horizontalArrangement = Arrangement.spacedBy(LocalPocketIonStyle.current.spacing.s8),
                    verticalAlignment = Alignment.CenterVertically,
                    content = content,
                )
            }
        }
    }

    /** Small static sheets skip `LazyColumn` SubcomposeLayout overhead and render directly in a `Column`. */
    internal val canUseStaticColumn: Boolean
        get() {
            var items = 0
            for (block in blocks) {
                when (block) {
                    is SheetBlock.Loose -> items += 1
                    is SheetBlock.Section -> {
                        if (block.movesRows || block.toggle != null || block.isCode) return false
                        if (block.title != null) items += 1
                        for (group in block.groups) items += group.count
                    }
                }
                if (items > STATIC_COLUMN_MAX_ITEMS) return false
            }
            return true
        }

    /** Direct non-lazy emission for small static sheets (`SheetKind.Short` / compact forms). */
    @Composable
    internal fun EmitToColumn(boxTag: String) {
        val style = LocalPocketIonStyle.current
        val used = mutableSetOf<String>()
        blocks.forEachIndexed { index, block ->
            val wanted = block.key ?: "block-$index"
            val blockKey = if (used.add(wanted)) wanted else "$wanted-$index".also(used::add)
            val above = when {
                index == 0 -> 0.dp
                block is SheetBlock.Loose && block.belongsAbove -> PocketIonPopupSpec.underTitle
                else -> PocketIonPopupSpec.section
            }
            when (block) {
                is SheetBlock.Loose -> key(blockKey) {
                    Box(modifier = Modifier.padding(top = above)) { block.content() }
                }
                is SheetBlock.Section -> {
                    val title = block.title
                    if (title != null) {
                        key("$blockKey/title") {
                            SheetSectionTitle(title, above, Modifier, block.trailing, block.tag, block.toggle)
                        }
                    }
                    val total = block.groups.sumOf { it.count }
                    var before = 0
                    val innerRadius = if (block.isOneText) 0.dp else style.radii.xs4
                    val outerRadius = if (block.isCode) UeSpec.Corner.CONTENT.dp else style.radii.card
                    block.groups.forEachIndexed { groupIndex, group ->
                        val first = before
                        repeat(group.count) { rowIndex ->
                            val position = first + rowIndex
                            val rowKey = "$blockKey/$groupIndex/${group.key?.invoke(rowIndex) ?: rowIndex}"
                            key(rowKey) {
                                SheetBoxRow(
                                    position = PocketIonSegmentedPosition.forIndex(position, total),
                                    above = when {
                                        position > 0 && block.isOneText -> 0.dp
                                        position > 0 -> style.spacing.androidSegmentedRowGap
                                        title == null -> above
                                        else -> 0.dp
                                    },
                                    tag = boxTag,
                                    innerRadius = innerRadius,
                                    outerRadius = outerRadius,
                                ) { group.row(rowIndex) }
                            }
                        }
                        before += group.count
                    }
                }
            }
        }
    }

    /** Every row is an item of the list, so a long section costs what is on screen. */
    internal fun emitTo(list: LazyListScope, boxTag: String) {
        // Everything under a row that leaves has to move with it, so one section decides for the whole list.
        val moves = blocks.any { it is SheetBlock.Section && it.movesRows }
        val used = mutableSetOf<String>()
        blocks.forEachIndexed { index, block ->
            val wanted = block.key ?: "block-$index"
            val key = if (used.add(wanted)) wanted else "$wanted-$index".also(used::add)
            val above = when {
                index == 0 -> 0.dp
                block is SheetBlock.Loose && block.belongsAbove -> PocketIonPopupSpec.underTitle
                else -> PocketIonPopupSpec.section
            }
            when (block) {
                is SheetBlock.Loose -> list.item(key = key, contentType = "loose") {
                    Box(modifier = movement(moves).padding(top = above)) { block.content() }
                }
                is SheetBlock.Section -> list.emitSection(key, block, above, boxTag, moves)
            }
        }
    }

    private fun LazyListScope.emitSection(key: String, section: SheetBlock.Section, above: Dp, boxTag: String, moves: Boolean) {
        val title = section.title
        if (title != null) {
            item(key = "$key/title", contentType = "title") {
                SheetSectionTitle(title, above, movement(moves), section.trailing, section.tag, section.toggle)
            }
        }
        val total = section.groups.sumOf { it.count }
        var before = 0
        section.groups.forEachIndexed { groupIndex, group ->
            val first = before
            items(
                count = group.count,
                key = { index -> "$key/$groupIndex/${group.key?.invoke(index) ?: index}" },
                contentType = { "row" },
            ) { index ->
                val position = first + index
                SheetBoxRow(
                    position = PocketIonSegmentedPosition.forIndex(position, total),
                    above = when {
                        position > 0 && section.isOneText -> 0.dp
                        position > 0 -> LocalPocketIonStyle.current.spacing.androidSegmentedRowGap
                        title == null -> above
                        else -> 0.dp
                    },
                    tag = boxTag,
                    modifier = movement(moves),
                    innerRadius = if (section.isOneText) 0.dp else LocalPocketIonStyle.current.radii.xs4,
                    outerRadius = if (section.isCode) UeSpec.Corner.CONTENT.dp else LocalPocketIonStyle.current.radii.card,
                ) { group.row(index) }
            }
            before += group.count
        }
    }
}

/** The keys that [section]'s rows in sight were given, for a caller that passed the sheet its list state. */
fun LazyListState.visibleSheetRows(section: String): List<String> = layoutInfo.visibleItemsInfo.mapNotNull { item ->
    val key = (item.key as? String)?.takeIf { it.startsWith("$section/") } ?: return@mapNotNull null
    // The section's name, which group of its rows, and the row's own key.
    key.removePrefix("$section/").substringAfter('/', missingDelimiterValue = "").takeIf { it.isNotEmpty() }
}

/**
 * How a row comes and goes. In a list that a search narrows it only fades where it is: rows that travel past each other can't
 * be read. With [moves] the others make room as well, when a section over them opens or closes for example.
 */
@Composable
private fun LazyItemScope.movement(moves: Boolean): Modifier {
    if (!moves || LocalPocketIonStyle.current.reducedMotion) {
        return Modifier.animateItem(fadeInSpec = ListItemFadeSpec, placementSpec = null, fadeOutSpec = ListItemFadeSpec)
    }
    return Modifier.animateItem(
        fadeInSpec = AntigravityMotion.Springs.defaultEffects(),
        placementSpec = AntigravityMotion.Springs.defaultSpatial(),
        fadeOutSpec = AntigravityMotion.Springs.fastEffects(),
    )
}

private val ListItemFadeSpec = tween<Float>(PocketIonPopupSpec.contentFade)
private const val STATIC_COLUMN_MAX_ITEMS = 16

/** @param above the room to the section before; it is a part of what can be touched when the title is a button. */
@Composable
internal fun SheetSectionTitle(
    title: String,
    above: Dp,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    tag: String? = null,
    toggle: SheetToggle? = null,
) {
    val tagged = if (tag != null) Modifier.testTag(tag) else Modifier
    if (toggle == null) {
        PocketIonPageSectionHeader(
            title = title,
            trailing = trailing,
            modifier = modifier
                .then(tagged)
                .padding(top = above, bottom = PocketIonPopupSpec.underTitle)
                .padding(horizontal = PocketIonPopupSpec.edge),
        )
        return
    }
    val openState = if (toggle.isOpen) tr("Expanded", "已展开") else tr("Collapsed", "已收起")
    val interactions = remember { MutableInteractionSource() }
    val press = (PocketIonPopupSpec.section - PocketIonPopupSpec.underTitle).coerceAtMost(above)
    Box(
        // 20 over the words, 20 of words and 8 under them: 48 to touch.
        modifier = modifier
            .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = toggle.onToggle)
            .semantics { stateDescription = openState }
            .then(tagged)
            .padding(top = press)
            .padding(horizontal = PocketIonPopupSpec.edge),
    ) {
        PocketIonPageSectionHeader(
            title = title,
            trailing = {
                trailing?.invoke()
                SheetSectionChevron(toggle.isOpen)
            },
            modifier = Modifier
                .clip(RoundedCornerShape(LocalPocketIonStyle.current.radii.sm8))
                .indication(interactions, ripple())
                .padding(top = above - press, bottom = PocketIonPopupSpec.underTitle),
        )
    }
}

/** Down while the section is open, else to where the line ends. It turns; with Reduce Motion one fades into the other. */
@Composable
private fun SheetSectionChevron(isOpen: Boolean) {
    val style = LocalPocketIonStyle.current
    val shape = Modifier.size(style.iconSizes.toolbar)
    val closed = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 90f else -90f
    if (style.reducedMotion) {
        Crossfade(isOpen, animationSpec = tween(PocketIonPopupSpec.contentFade), label = "sheet-section-chevron") { opened ->
            Icon(LineGlyphs.ChevronDown, null, shape.rotate(if (opened) 0f else closed), style.colors.inkSecondary)
        }
    } else {
        val turn by animateFloatAsState(if (isOpen) 0f else closed, AntigravityMotion.Disclosure.chevronSpec(), label = "sheet-section-chevron")
        Icon(LineGlyphs.ChevronDown, null, shape.graphicsLayer { rotationZ = turn }, style.colors.inkSecondary)
    }
}

@SheetListDsl
class SheetSectionScope internal constructor() {
    internal val groups = mutableListOf<SheetRows>()

    fun item(key: Any? = null, row: @Composable () -> Unit) {
        groups += SheetRows(count = 1, key = key?.let { { _ -> it } }, row = { row() })
    }

    /** @param key what the row is about, not its place. Without it a row can't keep its state when others come above it. */
    fun <T> items(items: List<T>, key: ((T) -> Any)? = null, row: @Composable (T) -> Unit) {
        groups += SheetRows(
            count = items.size,
            key = key?.let { keysOf(items, it) },
            row = { index -> row(items[index]) },
        )
    }
}

/** Two of the same are both shown: a list of files isn't always clean, and the same key twice would end the app. */
private fun <T> keysOf(items: List<T>, key: (T) -> Any): (Int) -> Any {
    val seen = mutableSetOf<Any>()
    val keys = items.mapIndexed { index, item -> key(item).let { if (seen.add(it)) it else "$it#$index" } }
    return keys::get
}

internal class SheetToggle(val isOpen: Boolean, val onToggle: () -> Unit)

internal class SheetRows(val count: Int, val key: ((Int) -> Any)?, val row: @Composable (Int) -> Unit)

private sealed interface SheetBlock {
    val key: String?

    class Loose(
        override val key: String?,
        /** It belongs to the box before it. */
        val belongsAbove: Boolean = false,
        val content: @Composable () -> Unit,
    ) : SheetBlock

    class Section(
        override val key: String?,
        val title: String?,
        val trailing: (@Composable () -> Unit)?,
        val tag: String?,
        val toggle: SheetToggle?,
        val groups: List<SheetRows>,
        val movesRows: Boolean,
        val isOneText: Boolean,
        val isCode: Boolean,
    ) : SheetBlock
}

/** One row's piece of the box. */
@Composable
internal fun SheetBoxRow(
    position: PocketIonSegmentedPosition,
    above: Dp,
    tag: String,
    modifier: Modifier = Modifier,
    innerRadius: Dp = LocalPocketIonStyle.current.radii.xs4,
    outerRadius: Dp = LocalPocketIonStyle.current.radii.card,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .padding(top = above)
            .padding(horizontal = PocketIonPopupSpec.edge)
            .fillMaxWidth()
            .testTag(tag)
            .clip(pocketIonSegmentedShape(position, outerRadius = outerRadius, innerRadius = innerRadius))
            .background(LocalPocketIonStyle.current.colors.surfacePopover),
    ) { content() }
}
