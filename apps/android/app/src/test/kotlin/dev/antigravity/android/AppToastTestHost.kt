package dev.antigravity.android

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.antigravity.android.core.ui.components.LocalPocketIonToast
import dev.antigravity.android.ui.AppToastHost
import dev.antigravity.android.ui.ToastHaptics
import dev.antigravity.android.ui.rememberPocketIonToast
import dev.antigravity.shared.domain.AntigravityCoreCoordinator

/** The app's one toast around a single screen or component, as the app puts it around everything. */
@Composable
internal fun AppToastTestHost(coordinator: AntigravityCoreCoordinator, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPocketIonToast provides rememberPocketIonToast(coordinator)) {
        Box {
            content()
            AppToastHost(Modifier.align(Alignment.BottomCenter))
            ToastHaptics(coordinator)
        }
    }
}
