package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle

/**
 * The outlined text field of the sheets. The label always sits on the border, so an empty field can show
 * its [placeholder] too; Material's own field shows only one of the two until it has the focus.
 */
@Composable
fun PocketIonOutlinedField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    textStyle: TextStyle = LocalPocketIonStyle.current.typography.bodyLarge,
    singleLine: Boolean = true,
    minLines: Int = 1,
    trailingContent: (@Composable () -> Unit)? = null,
    onDone: (() -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        textStyle = textStyle.copy(color = colors.inkReading),
        singleLine = singleLine,
        minLines = minLines,
        keyboardOptions = if (onDone == null) KeyboardOptions.Default else KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        interactionSource = interactionSource,
        cursorBrush = SolidColor(colors.slotIonBlue),
        decorationBox = { innerTextField ->
            Box {
                Row(
                    modifier = Modifier
                        .padding(top = LABEL_RISE)
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = style.metrics.buttonMediumHeight)
                        .border(
                            width = if (isFocused) FOCUSED_BORDER else style.metrics.dividerThickness,
                            color = if (isFocused) colors.slotIonBlue else colors.outlineField,
                            shape = RoundedCornerShape(FIELD_RADIUS),
                        )
                        .padding(start = spacing.s16, end = if (trailingContent == null) spacing.s16 else spacing.s4),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = spacing.s14),
                    ) {
                        if (value.isEmpty() && placeholder != null) {
                            Text(
                                text = placeholder,
                                style = textStyle,
                                color = colors.inkMuted,
                                maxLines = if (singleLine) 1 else Int.MAX_VALUE,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                    trailingContent?.invoke()
                }
                Text(
                    text = label,
                    style = style.typography.bodySmall,
                    color = if (isFocused) colors.slotIonBlueText else colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = spacing.s12)
                        .background(if (LocalIsOnSheet.current) colors.surfaceSheetContainer else colors.canvasObsidian)
                        .padding(horizontal = spacing.s4),
                )
            }
        },
    )
}

/** Half of the label's line, which stands above the border. */
private val LABEL_RISE = 8.dp
private val FIELD_RADIUS = 6.dp
private val FOCUSED_BORDER = 2.dp
