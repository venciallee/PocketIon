package dev.antigravity.android

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.espresso.Espresso

/** Android's sheets have no close button. From full, Back goes to half first. */
internal fun ComposeTestRule.closeSheetWithBack(sheetTag: String) {
    repeat(2) {
        if (onAllNodesWithTag(sheetTag).fetchSemanticsNodes().isNotEmpty()) {
            Espresso.pressBack()
            waitForIdle()
        }
    }
    onNodeWithTag(sheetTag).assertDoesNotExist()
}

/** A list opens at half, so its lower rows are under the screen until it is pulled up. */
internal fun ComposeTestRule.pullSheetToFull(listTag: String = "sheet-list") {
    onNodeWithTag(listTag).performTouchInput { swipeUp() }
    waitForIdle()
}

/** Brings a row of a list in sight, also one that isn't drawn yet. Pull the sheet to full first: half of it hides the rest. */
internal fun ComposeTestRule.scrollSheetTo(tag: String, listTag: String = "sheet-list"): SemanticsNodeInteraction {
    onNodeWithTag(listTag).performScrollToNode(hasTestTag(tag))
    waitForIdle()
    return onNodeWithTag(tag)
}

/** Not `hasVisualOverflow`: that measures against the row's width, so every short line would count as cut. */
internal fun TextLayoutResult.isCut(): Boolean =
    didOverflowHeight || (0 until lineCount).any { isLineEllipsized(it) || getLineRight(it) - getLineLeft(it) > size.width + 1 }

/** The page is one, a sheet over it is another. More would be a sheet over a sheet. */
internal fun ComposeTestRule.windowCount(): Int = onAllNodes(isRoot()).fetchSemanticsNodes().size
