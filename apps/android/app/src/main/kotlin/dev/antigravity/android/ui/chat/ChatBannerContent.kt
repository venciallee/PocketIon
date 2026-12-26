package dev.antigravity.android.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import dev.antigravity.android.core.ui.components.isLargeText
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle

/**
 * The inside of a banner above the composer: [mark], [text] and [buttons] in one line.
 * With large text the buttons stand under the words, which would have no room beside them.
 */
@Composable
internal fun ChatBannerContent(
    text: String,
    textColor: Color,
    mark: @Composable () -> Unit,
    buttons: @Composable () -> Unit,
) {
    val spacing = LocalPocketIonStyle.current.spacing
    val isLargeText = isLargeText()
    Column(Modifier.fillMaxWidth().padding(horizontal = spacing.s12, vertical = spacing.s8)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            mark()
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = textColor,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!isLargeText) buttons()
        }
        if (isLargeText) {
            Row(
                modifier = Modifier.align(Alignment.End),
                horizontalArrangement = Arrangement.spacedBy(spacing.s8),
            ) { buttons() }
        }
    }
}
