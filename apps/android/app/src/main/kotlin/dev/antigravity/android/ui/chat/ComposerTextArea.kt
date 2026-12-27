package dev.antigravity.android.ui.chat

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonComposerTextLine
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.isAccessibilityTextSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** More lines than this scroll in the composer. */
internal const val COMPOSER_MAX_LINES = 6

private const val LIT_MS = 260L
private const val LIGHT_UP_MS = 160
private const val GO_OUT_MS = 340
private const val LIT_ALPHA = 0.10f
private val OneLineHeight = 40.dp
private val FirstLineHeight = 28.dp

/** After speaking, the text is lit for a moment and the keyboard is there to change it. */
@Stable
internal class DictationHandoff(
    private val scope: CoroutineScope,
    private val focusRequester: FocusRequester,
    private val showKeyboard: () -> Unit,
) {
    var isLit by mutableStateOf(false)
        private set
    private var light: Job? = null

    fun start() {
        focusRequester.requestFocus()
        showKeyboard()
        light?.cancel()
        light = scope.launch {
            isLit = true
            delay(LIT_MS)
            isLit = false
        }
    }
}

@Composable
internal fun rememberDictationHandoff(focusRequester: FocusRequester): DictationHandoff {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    return remember(scope, focusRequester, keyboard) {
        DictationHandoff(scope, focusRequester, showKeyboard = { keyboard?.show() })
    }
}

/**
 * The text of the composer, on Home and in a conversation. While someone speaks, what was said stands over [field],
 * which stays where it is: it holds the keyboard and a half-typed Chinese word.
 */
@Composable
internal fun ComposerTextArea(
    isExpanded: Boolean,
    isLit: Boolean,
    voiceController: VoiceDictationController,
    draftText: String,
    isUnderChips: Boolean = false,
    field: @Composable (minHeight: Dp) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val isVoiceActive = voiceController.isVoiceSessionUiActive
    val minHeight = if (isExpanded) FirstLineHeight else OneLineHeight
    val light = animateFloatAsState(
        targetValue = if (isLit) LIT_ALPHA else 0f,
        animationSpec = tween(durationMillis = if (isLit) LIGHT_UP_MS else GO_OUT_MS),
        label = "composer-dictation-handoff",
    )
    PocketIonComposerTextLine(isExpanded = isExpanded, isUnderChips = isUnderChips && !isVoiceActive) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    if (light.value == 0f) return@drawBehind
                    val beside = style.spacing.s6.toPx()
                    drawRoundRect(
                        color = style.colors.inkReading.copy(alpha = light.value),
                        topLeft = Offset(-beside, 0f),
                        size = size.copy(width = size.width + beside * 2),
                        cornerRadius = CornerRadius(style.radii.codeBlock.toPx()),
                    )
                },
        ) {
            Box(modifier = if (isVoiceActive) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier) {
                field(minHeight)
            }
            if (isVoiceActive) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = minHeight)
                        // A tap on the words must not reach the field under them.
                        .pointerInput(Unit) {},
                ) {
                    ComposerVoiceTranscript(voiceController, draftText)
                }
            }
        }
    }
}

/** What stands in the field while it is empty, and where the line stands in it. */
@Composable
internal fun ComposerFieldFrame(
    isExpanded: Boolean,
    minHeight: Dp,
    placeholder: String?,
    innerTextField: @Composable () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = minHeight),
        contentAlignment = if (isExpanded) Alignment.TopStart else Alignment.CenterStart,
    ) {
        if (placeholder != null) {
            Text(
                text = placeholder,
                style = style.typography.bodyLarge,
                color = style.colors.inkMuted,
                maxLines = if (isAccessibilityTextSize()) COMPOSER_MAX_LINES else 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        innerTextField()
    }
}
