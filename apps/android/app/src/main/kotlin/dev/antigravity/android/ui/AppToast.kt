package dev.antigravity.android.ui

import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import dev.antigravity.android.core.ui.components.LocalPocketIonToast
import dev.antigravity.android.core.ui.components.PocketIonSnackbarHost
import dev.antigravity.android.core.ui.components.PocketIonToast
import dev.antigravity.android.core.ui.components.rememberIsScreenReaderOn
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.UeSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Lives as long as the app, like the coordinator that keeps the toast: a Retry has to work after a rotation too. */
private val ToastScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

/** The app's one toast. The coordinator keeps its time and its Undo; the screens only see [PocketIonToast]. */
@Composable
internal fun rememberPocketIonToast(coordinator: AntigravityCoreCoordinator): PocketIonToast {
    val toast = remember(coordinator) {
        PocketIonToast(
            scope = ToastScope,
            onPost = coordinator::postActionFeedback,
            onAction = coordinator::invokeCurrentActionFeedbackAction,
            onDismiss = coordinator::dismissActionFeedback,
            onHold = coordinator::setActionFeedbackHeld,
        )
    }
    LaunchedEffect(toast) {
        coordinator.currentActionFeedback.collect(toast::update)
    }
    val isScreenReaderOn = rememberIsScreenReaderOn()
    LaunchedEffect(coordinator, isScreenReaderOn) {
        coordinator.setScreenReaderOn(isScreenReaderOn)
    }
    return toast
}

/** The toast over the app's pages: above the composer of the page and what stands on it, but always in the lower half. */
@Composable
internal fun AppToastHost(modifier: Modifier = Modifier) {
    val toast = LocalPocketIonToast.current
    val middle = (LocalConfiguration.current.screenHeightDp / 2).dp
    PocketIonSnackbarHost(
        modifier = modifier
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = UeSpec.Distance.EDGE.dp)
            .layout { measurable, constraints ->
                // Read only here: a composer that opens grows on every frame, and that must not compose anything again.
                val bottom = minOf(toast.groundHeight + UeSpec.Distance.INLINE.dp.roundToPx(), middle.roundToPx())
                    .coerceAtLeast(UeSpec.Distance.EDGE.dp.roundToPx())
                val placeable = measurable.measure(constraints.offset(vertical = -bottom))
                layout(placeable.width, placeable.height + bottom) { placeable.place(0, 0) }
            },
    )
}
