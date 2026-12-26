package dev.antigravity.android.core.ui.components

import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.shared.model.UeSpec

/**
 * Every number of a sheet, a toast, a banner and the suggestions. Only the popup parts read it; a sheet that uses them
 * has no number of its own. The iPhone has the same names. How high a list opens isn't here: Material opens it at half.
 */
object PocketIonPopupSpec {
    /** The sheet's side to its boxes, its header and what is pinned. A test changes it to see that every sheet follows. */
    var edge: Dp by mutableStateOf(UeSpec.Distance.EDGE.dp)
        @VisibleForTesting set

    /** The header when it has a button. A title alone is as high as its text. */
    val headerHeight: Dp = UeSpec.Button.BAR.dp
    /** The header when it is a search field. */
    val fieldHeight: Dp = UeSpec.Sheet.FIELD.dp
    val underHeader: Dp = UeSpec.Sheet.UNDER_HEADER.dp
    /** A section's title to its box. */
    val underTitle: Dp = UeSpec.Distance.UNDER_TITLE.dp
    /** Between sections. */
    val section: Dp = UeSpec.Distance.SECTION.dp
    val pinnedTop: Dp = UeSpec.Sheet.PINNED_TOP.dp
    val pinnedBottom: Dp = UeSpec.Sheet.PINNED_BOTTOM.dp
    /** The list fades out above what is pinned over this. */
    val pinnedFade: Dp = UeSpec.Sheet.PINNED_FADE.dp
    /** Grey rows while a list loads. */
    const val skeletonRows: Int = UeSpec.Limit.SKELETON_ROWS
    /** How long the grey title over them is. */
    val greyTitle: Dp = UeSpec.Sheet.GREY_TITLE.dp
    /** Grey rows become content, in milliseconds. */
    const val contentFade: Int = UeSpec.Motion.Base.FADE
    /** A toast and suggestions come up by this. */
    val rise: Dp = UeSpec.Motion.Base.RISE.dp
    /** Milliseconds a toast stays. */
    const val toast: Long = UeSpec.Toast.PLAIN
    const val toastWithAction: Long = UeSpec.Toast.WITH_ACTION
}
