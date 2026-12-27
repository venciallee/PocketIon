package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot

/** Where a [PocketIonStateCard] stands. */
enum class PocketIonStateCardPlace {
    /** On a page: a box with an icon, in the place of the list. */
    PAGE,

    /** In a sheet, which is a box already: only the words and the button. Put it in the middle of the free room. */
    SHEET,
}

/**
 * Nothing is here, or it failed (Board 116): what, why in one line, and the one thing to do about it.
 *
 * @param icon only drawn on a page
 * @param isWorking the button's action runs. The card stays, and the ring takes the place of the button's text
 * @param actionText one button. A second way belongs somewhere else on the page
 */
@Composable
fun PocketIonStateCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconSlot: PocketIonAccentSlot = PocketIonAccentSlot.NEUTRAL,
    place: PocketIonStateCardPlace = PocketIonStateCardPlace.PAGE,
    isWorking: Boolean = false,
    actionText: String? = null,
    actionTestTag: String = "btn-state-action",
    onActionClick: (() -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing

    if (place == PocketIonStateCardPlace.SHEET) {
        PlainStateMessage(
            title = title,
            message = subtitle,
            button = {
                if (!actionText.isNullOrBlank() && onActionClick != null) {
                    SheetMessageButton(SheetAction(actionText, isLoading = isWorking, onClick = onActionClick), actionTestTag)
                }
            },
            modifier = modifier,
        )
        return
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(style.radii.card),
        color = style.colors.surfaceElevated,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s16, vertical = spacing.s20),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (icon != null) {
                AntigravityIconBadge(
                    icon = icon,
                    slot = iconSlot,
                    modifier = Modifier.padding(bottom = spacing.s8),
                )
            }
            StateCardWords(title = title, line = subtitle)
            if (!actionText.isNullOrBlank() && onActionClick != null) {
                PocketIonSecondaryButton(
                    text = actionText,
                    onClick = onActionClick,
                    size = PocketIonButtonSize.REGULAR_48,
                    isLoading = isWorking,
                    modifier = Modifier
                        .padding(top = spacing.s16)
                        .testTag(actionTestTag),
                )
            }
        }
    }
}

/** One element for TalkBack, which reads it when it comes. */
@Composable
private fun StateCardWords(title: String, line: String?) {
    val style = LocalPocketIonStyle.current
    Column(
        modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(style.spacing.s8),
    ) {
        Text(
            text = title,
            style = style.typography.titleMedium,
            color = style.colors.inkReading,
            textAlign = TextAlign.Center,
        )
        if (!line.isNullOrBlank()) {
            Text(
                text = line,
                style = style.typography.bodyMedium,
                color = style.colors.inkSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}
