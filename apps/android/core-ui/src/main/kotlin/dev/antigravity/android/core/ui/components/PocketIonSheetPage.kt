package dev.antigravity.android.core.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle

/** What a page has to know about the sheet it is in. */
internal class SheetPageRoom(val place: SheetPlace, val hasHandle: Boolean)

internal val LocalSheetPageRoom = staticCompositionLocalOf<SheetPageRoom?> { null }

/**
 * What was opened inside a sheet, for [PocketIonModalSheet]'s `page`: a header like the sheet's own, whatever it shows,
 * and what is [pinned]. The arrow and Back both lead one page back.
 *
 * @param content gets the height that is left, and scrolls by itself. Its boxes stand [PocketIonPopupSpec.edge] from the side.
 */
@Composable
fun PocketIonSheetPage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    action: SheetAction? = null,
    tags: SheetTags = SheetTags(),
    pinned: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val room = checkNotNull(LocalSheetPageRoom.current) { "A sheet page is shown by PocketIonModalSheet" }
    BackHandler(onBack = onBack)
    Column(modifier = modifier.fillMaxSize().semantics { paneTitle = title }) {
        SheetHeaderRow(
            header = SheetHeader.Title(title, subtitle, onBack),
            action = action,
            hasHandle = room.hasHandle,
            tags = tags,
            onFieldFocus = {},
            modifier = Modifier.semantics { isTraversalGroup = true },
        )
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).semantics { isTraversalGroup = true },
            content = content,
        )
        if (pinned != null) SheetPinned(room.place, tags.pinned, pinned)
    }
}

/**
 * One place in a sheet after the other: a higher [step] comes in from the right, a lower one from the left. For a `page` that
 * leads to another one.
 */
@Composable
fun PocketIonSheetSteps(step: Int, modifier: Modifier = Modifier, content: @Composable (step: Int) -> Unit) {
    val style = LocalPocketIonStyle.current
    val slide = with(LocalDensity.current) { AntigravityMotion.Navigation.SharedAxisOffset.roundToPx() }
    AnimatedContent(
        targetState = step,
        modifier = modifier,
        transitionSpec = {
            AntigravityMotion.Navigation.sharedAxisXTransition(
                forward = targetState > initialState,
                slideOffsetPx = slide,
                reducedMotion = style.reducedMotion,
            )
        },
        label = "sheet-step",
    ) { content(it) }
}
