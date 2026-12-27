package dev.antigravity.android.ui.pairing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.UeWords

/** Asks before a pairing link from outside the app connects, over whatever page is open. */
@Composable
fun PairingLinkDialog(coordinator: AntigravityCoreCoordinator) {
    val question by coordinator.pairingLinkQuestion.collectAsStateWithLifecycle()
    val asked = question ?: return
    val language = LocalAppLanguage.current
    PocketIonConfirmDialog(
        title = asked.title(language),
        message = asked.message(language),
        confirmText = UeWords.connect(language),
        onConfirm = coordinator::connectAskedLink,
        onDismiss = coordinator::forgetAskedLink,
        dialogTestTag = "dialog-pairing-link",
        confirmTestTag = "btn-pairing-link-connect",
        cancelTestTag = "btn-pairing-link-cancel",
    )
}
