package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle

/**
 * The one on/off switch of the app: emerald with a check mark when on, a quiet outline when off. A tap on it plays
 * `changed`.
 *
 * @param isFelt false where a tap may only ask first: then whoever changes the value plays it
 */
@Composable
fun PocketIonSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isFelt: Boolean = true,
) {
    val colors = LocalPocketIonStyle.current.colors
    val haptics = rememberAntigravityHaptics()
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange?.let { onChange ->
            { isOn ->
                if (isFelt) haptics.changed(isOn)
                onChange(isOn)
            }
        },
        modifier = modifier,
        enabled = enabled,
        thumbContent = if (checked) {
            {
                Icon(
                    imageVector = LineGlyphs.Check,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
            }
        } else {
            null
        },
        colors = SwitchDefaults.colors(
            // ui-standard-allow: android-color dark emerald switch thumb contrasting with slotEmerald track
            checkedThumbColor = if (colors.isDark) Color(0xFF08290F) else Color.White,
            checkedIconColor = colors.slotEmerald,
            checkedTrackColor = colors.slotEmerald,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = colors.inkMuted,
            uncheckedTrackColor = colors.surfaceWell,
            uncheckedBorderColor = colors.inkMuted,
        ),
    )
}
