package dev.antigravity.android.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonLabelOrRing
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.CancellationException

internal suspend fun AntigravityCoreCoordinator.reloadMissingConversationList(scope: AgentsHostFilterScope) {
    try {
        refreshWorkspacesAndSummaries(hostScope = scope, userInitiated = true)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // The notice stays until the list arrives.
    }
}

/** Says that the conversations on screen are old or missing, so an empty list is not taken for the truth. */
@Composable
internal fun MissingConversationListNotice(
    isReloading: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val language = LocalAppLanguage.current
    val loadingLabel = UeWords.loading(tr("conversations", "对话"), language)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("missing-conversation-list-notice"),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceCard,
        border = BorderStroke(1.dp, colors.statusError.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(start = spacing.s14, end = spacing.s6),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            StatusDot(color = colors.statusError, size = 7.dp, glow = false)
            Text(
                text = UeWords.couldnt(tr("load conversations", "加载对话"), language),
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkReading,
                modifier = Modifier
                    .weight(1f)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
            TextButton(
                onClick = onRetry,
                enabled = !isReloading,
                modifier = Modifier
                    .testTag("btn-missing-conversation-list-retry")
                    .then(if (isReloading) Modifier.semantics { stateDescription = loadingLabel } else Modifier),
            ) {
                PocketIonLabelOrRing(isWorking = isReloading, ringTint = colors.inkReading) {
                    Text(
                        text = UeWords.retry(language),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.accentPeriwinkle,
                    )
                }
            }
        }
    }
}
