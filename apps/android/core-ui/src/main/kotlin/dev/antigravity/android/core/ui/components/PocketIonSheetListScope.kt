package dev.antigravity.android.core.ui.components

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle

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
     * @param tag for the title.
     */
    fun section(
        title: String? = null,
        trailing: (@Composable () -> Unit)? = null,
        key: String? = null,
        tag: String? = null,
        rows: SheetSectionScope.() -> Unit,
    ) {
        val groups = SheetSectionScope().apply(rows).groups
        if (groups.any { it.count > 0 }) blocks += SheetBlock.Section(key ?: title, title, trailing, tag, groups)
    }

    /** One thing without a box: a note, a picture, a field. */
    fun item(key: String? = null, content: @Composable () -> Unit) {
        blocks += SheetBlock.Loose(key) {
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

    /** Every row is an item of the list, so a long section costs what is on screen. */
    internal fun emitTo(list: LazyListScope, boxTag: String) {
        val used = mutableSetOf<String>()
        blocks.forEachIndexed { index, block ->
            val wanted = block.key ?: "block-$index"
            val key = if (used.add(wanted)) wanted else "$wanted-$index".also(used::add)
            val above = if (index == 0) 0.dp else PocketIonPopupSpec.section
            when (block) {
                is SheetBlock.Loose -> list.item(key = key, contentType = "loose") {
                    Box(modifier = Modifier.padding(top = above)) { block.content() }
                }
                is SheetBlock.Section -> list.emitSection(key, block, above, boxTag)
            }
        }
    }

    private fun LazyListScope.emitSection(key: String, section: SheetBlock.Section, above: Dp, boxTag: String) {
        val title = section.title
        if (title != null) {
            item(key = "$key/title", contentType = "title") {
                SheetSectionTitle(title, above, Modifier.rowFade(this), section.trailing, section.tag)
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
                        position > 0 -> LocalPocketIonStyle.current.spacing.androidSegmentedRowGap
                        title == null -> above
                        else -> 0.dp
                    },
                    tag = boxTag,
                    modifier = Modifier.rowFade(this),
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

internal class SheetRows(val count: Int, val key: ((Int) -> Any)?, val row: @Composable (Int) -> Unit)

private sealed interface SheetBlock {
    val key: String?

    class Loose(override val key: String?, val content: @Composable () -> Unit) : SheetBlock

    class Section(
        override val key: String?,
        val title: String?,
        val trailing: (@Composable () -> Unit)?,
        val tag: String?,
        val groups: List<SheetRows>,
    ) : SheetBlock
}

/** When a search changes the rows, they come and go where they are. Rows that travel past each other can't be read. */
private fun Modifier.rowFade(item: LazyItemScope): Modifier = with(item) {
    val fade = tween<Float>(PocketIonPopupSpec.contentFade)
    this@rowFade.animateItem(fadeInSpec = fade, placementSpec = null, fadeOutSpec = fade)
}

@Composable
internal fun SheetSectionTitle(
    title: String,
    above: Dp,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    tag: String? = null,
) {
    PocketIonPageSectionHeader(
        title = title,
        trailing = trailing,
        modifier = modifier
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .padding(top = above, bottom = PocketIonPopupSpec.underTitle)
            .padding(horizontal = PocketIonPopupSpec.edge),
    )
}

/** One row's piece of the box. */
@Composable
internal fun SheetBoxRow(
    position: PocketIonSegmentedPosition,
    above: Dp,
    tag: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .padding(top = above)
            .padding(horizontal = PocketIonPopupSpec.edge)
            .fillMaxWidth()
            .testTag(tag)
            .clip(pocketIonSegmentedShape(position))
            .background(LocalPocketIonStyle.current.colors.surfacePopover),
    ) { content() }
}
