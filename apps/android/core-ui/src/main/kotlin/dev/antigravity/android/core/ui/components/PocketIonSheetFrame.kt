package dev.antigravity.android.core.ui.components

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle

/** Rows on a sheet are one step lighter than rows on a page. */
internal val LocalIsOnSheet = staticCompositionLocalOf { false }

/** Where Material has the sheet, in pixels. For drawing and layout only: it changes with every drag. */
@OptIn(ExperimentalMaterial3Api::class)
@Stable
internal class SheetPlace(val state: SheetState) {
    /** The room a sheet has when it is full: under the status bar, over the keyboard. */
    var fullHeight by mutableIntStateOf(0)
        private set
    private var sheetHeight by mutableIntStateOf(0)

    /** How much of the sheet's lower end is off the screen while it stands at half. While it comes and goes it moves as one. */
    val hiddenHeight: Float
        get() {
            if (fullHeight == 0 || !state.hasPartiallyExpandedState) return 0f
            val top = state.requireOffset().coerceAtMost(fullHeight / 2f)
            return (top - (fullHeight - sheetHeight).coerceAtLeast(0)).coerceAtLeast(0f)
        }

    val measured: Modifier = Modifier.layout { measurable, constraints ->
        // First: what is inside measures itself against it.
        fullHeight = constraints.maxHeight
        val placeable = measurable.measure(constraints)
        sheetHeight = placeable.height
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberSheetPlace(opensAtHalf: Boolean): SheetPlace {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = !opensAtHalf)
    return remember(state) { SheetPlace(state) }
}

/**
 * Material's sheet in PocketIon's colours. [PocketIonModalSheet] is what a screen calls; this is what it and the sheets
 * from before it share. The sheet is a window of its own: Back, dialogs and anything else that belongs to it must be
 * composed inside [content].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PocketIonSheetFrame(
    onDismiss: () -> Unit,
    place: SheetPlace = rememberSheetPlace(opensAtHalf = false),
    showsHandle: Boolean = true,
    /** Off: no swipe and no tap outside closes it. Back still does. */
    closesByTouch: Boolean = true,
    closesByBack: Boolean = true,
    containerColor: Color = LocalPocketIonStyle.current.colors.surfaceSheetContainer,
    scrimColor: Color = LocalPocketIonStyle.current.glass.sheetScrimColor,
    handleTag: String = SheetTags().handle,
    content: @Composable ColumnScope.() -> Unit,
) {
    PocketIonToastCover()
    val style = LocalPocketIonStyle.current
    val radius = style.profile.sheetCornerRadius
    // A new window starts with the system's own of these, not with the ones around the caller.
    val density = LocalDensity.current
    val uriHandler = LocalUriHandler.current
    @Suppress("DEPRECATION") val clipboard = LocalClipboardManager.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // No test tag here: a tag outside Material's own modifiers is measured where the sheet isn't.
        modifier = Modifier.statusBarsPadding().then(place.measured),
        sheetState = place.state,
        sheetGesturesEnabled = closesByTouch,
        shape = RoundedCornerShape(topStart = radius, topEnd = radius),
        containerColor = containerColor,
        contentColor = style.colors.inkReading,
        tonalElevation = 0.dp,
        scrimColor = scrimColor,
        dragHandle = if (showsHandle) ({ SheetHandle(handleTag) }) else null,
        contentWindowInsets = { WindowInsets(0) },
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = closesByBack,
            shouldDismissOnClickOutside = closesByTouch,
        ),
    ) {
        @Suppress("DEPRECATION")
        CompositionLocalProvider(
            LocalIsOnSheet provides true,
            LocalDensity provides density,
            LocalUriHandler provides uriHandler,
            LocalClipboardManager provides clipboard,
        ) {
            Column(content = content)
        }
    }
}

/**
 * For a view in a sheet that scrolls by itself, such as a web page: a drag that starts on it is its own and doesn't move
 * the sheet. Asked for at every touch, because Compose forgets it when the finger goes up.
 */
@SuppressLint("ClickableViewAccessibility") // It only listens. The view still gets the touch, and its click.
fun View.keepsItsDrags(onTouch: () -> Unit = {}) = setOnTouchListener { view, event ->
    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
        view.parent?.requestDisallowInterceptTouchEvent(true)
        onTouch()
    }
    false
}

/** The handle with the room above and under it. */
@Composable
internal fun sheetHandleRoom(): Dp = with(LocalPocketIonStyle.current) { spacing.s16 * 2 + metrics.sheetHandleHeight }

@Composable
private fun SheetHandle(tag: String) {
    val style = LocalPocketIonStyle.current
    Box(
        modifier = Modifier
            .testTag(tag)
            .padding(vertical = style.spacing.s16)
            .size(width = style.metrics.sheetHandleWidth, height = style.metrics.sheetHandleHeight)
            .background(style.colors.sheetHandle, CircleShape),
    )
}
