package dev.antigravity.android.core.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/** The sheets that are open. Each is a window over the page, so a toast on the page waits until they are closed (`v2-ds-sheets`). */
@Stable
class OpenSheets {
    private var count by mutableIntStateOf(0)

    val isAnyOpen: Boolean by derivedStateOf { count > 0 }

    internal fun opened() {
        count += 1
    }

    internal fun closed() {
        count -= 1
    }
}

/** The app's root provides the one it asks. */
val LocalOpenSheets = staticCompositionLocalOf { OpenSheets() }

@Composable
internal fun CountsAsOpenSheet() {
    val openSheets = LocalOpenSheets.current
    DisposableEffect(openSheets) {
        openSheets.opened()
        onDispose { openSheets.closed() }
    }
}
