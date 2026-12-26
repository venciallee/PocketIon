package dev.antigravity.android

import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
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

/** The page is one, a sheet over it is another. More would be a sheet over a sheet. */
internal fun ComposeTestRule.windowCount(): Int = onAllNodes(isRoot()).fetchSemanticsNodes().size
