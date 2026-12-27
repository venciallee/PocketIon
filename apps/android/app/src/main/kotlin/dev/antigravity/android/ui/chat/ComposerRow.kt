package dev.antigravity.android.ui.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonComposerActionButton
import dev.antigravity.android.core.ui.components.PocketIonComposerActionMode
import dev.antigravity.android.core.ui.components.PocketIonComposerLeadingButton
import dev.antigravity.android.core.ui.components.PocketIonComposerLeadingMode
import dev.antigravity.android.core.ui.components.PocketIonFloatingMenuRow
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.isAccessibilityTextSize
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.VoiceDictationLanguage

/** Everything that decides what the one button of the composer does, on Home and in a conversation. */
internal data class ComposerActionState(
    val hasContent: Boolean,
    val isRunning: Boolean = false,
    val isSendBlocked: Boolean = false,
    val isWaitingForInput: Boolean = false,
    /** A turn that waits for an answer is not over: with nothing written it can be stopped like one that runs. */
    val canStopWaiting: Boolean = false,
    val isHostOffline: Boolean = false,
    val isEditingQueuedMessage: Boolean = false,
    val isVoiceActive: Boolean = false,
    val isVoiceFinishing: Boolean = false,
) {
    val mode: PocketIonComposerActionMode
        get() = when {
            isVoiceActive && isVoiceFinishing -> PocketIonComposerActionMode.FINISHING_VOICE
            isVoiceActive -> PocketIonComposerActionMode.STOP_VOICE
            isEditingQueuedMessage -> PocketIonComposerActionMode.CONFIRM_EDIT
            hasContent -> PocketIonComposerActionMode.SEND
            (isRunning || canStopWaiting) && !isSendBlocked -> PocketIonComposerActionMode.STOP
            else -> PocketIonComposerActionMode.MIC
        }

    val isEnabled: Boolean
        get() = when (mode) {
            PocketIonComposerActionMode.SEND -> !isSendBlocked
            PocketIonComposerActionMode.FINISHING_VOICE -> false
            else -> true
        }

    /** While the agent runs a tap puts the message in the queue and a long press sends it now. */
    val queuesOnTap: Boolean
        get() = mode == PocketIonComposerActionMode.SEND &&
            isEnabled && isRunning && !isWaitingForInput && !isHostOffline
}

/** The one button of the composer with what a long press on it opens. */
@Composable
internal fun ComposerActionSlot(
    state: ComposerActionState,
    dictationLanguage: VoiceDictationLanguage,
    onSelectDictationLanguage: (VoiceDictationLanguage) -> Unit,
    onDictate: () -> Unit,
    onStopDictation: () -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
    onQueueSend: () -> Unit = onSend,
    onSendNow: () -> Unit = onSend,
    onConfirmQueuedEdit: () -> Unit = {},
    onStop: () -> Unit = {},
    dictateTestTag: String = "composer-btn-voice",
    sendTestTag: String = "composer-btn-send",
) {
    val haptics = rememberAntigravityHaptics()
    val mode = state.mode
    val queuesOnTap = state.queuesOnTap
    var isSendNowMenuOpen by remember { mutableStateOf(false) }
    var isLanguageMenuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(queuesOnTap) {
        if (!queuesOnTap) isSendNowMenuOpen = false
    }
    val sendNowLabel = tr("Send now", "立即发送")

    Box(modifier = modifier) {
        PocketIonComposerActionButton(
            mode = mode,
            contentDescription = composerActionDescription(state),
            enabled = state.isEnabled,
            onClick = {
                // Saving a queued message again sends nothing.
                if (mode != PocketIonComposerActionMode.CONFIRM_EDIT) haptics.sent()
                when (mode) {
                    PocketIonComposerActionMode.MIC -> onDictate()
                    PocketIonComposerActionMode.SEND -> if (queuesOnTap) onQueueSend() else onSend()
                    PocketIonComposerActionMode.STOP -> onStop()
                    PocketIonComposerActionMode.CONFIRM_EDIT -> onConfirmQueuedEdit()
                    PocketIonComposerActionMode.STOP_VOICE -> onStopDictation()
                    PocketIonComposerActionMode.FINISHING_VOICE -> Unit
                }
            },
            onLongClickLabel = if (queuesOnTap) sendNowLabel else null,
            onLongClick = when {
                queuesOnTap -> {
                    { isSendNowMenuOpen = true }
                }

                mode == PocketIonComposerActionMode.MIC -> {
                    { isLanguageMenuOpen = true }
                }

                else -> null
            },
            modifier = Modifier
                .testTag(
                    when (mode) {
                        PocketIonComposerActionMode.MIC -> dictateTestTag
                        PocketIonComposerActionMode.SEND -> sendTestTag
                        PocketIonComposerActionMode.STOP -> "composer-btn-stop"
                        PocketIonComposerActionMode.CONFIRM_EDIT -> "composer-btn-confirm-queued-edit"
                        PocketIonComposerActionMode.STOP_VOICE,
                        PocketIonComposerActionMode.FINISHING_VOICE,
                        -> "composer-btn-voice-stop"
                    },
                )
                .semantics {
                    if (queuesOnTap) {
                        customActions = listOf(
                            CustomAccessibilityAction(label = sendNowLabel) {
                                isSendNowMenuOpen = false
                                haptics.sent()
                                onSendNow()
                                true
                            },
                        )
                    }
                },
        )
        SendNowMenu(
            isOpen = isSendNowMenuOpen && queuesOnTap,
            label = sendNowLabel,
            onDismiss = { isSendNowMenuOpen = false },
            onSendNow = {
                isSendNowMenuOpen = false
                haptics.sent()
                onSendNow()
            },
        )
        VoiceLanguageDropdownMenu(
            expanded = isLanguageMenuOpen,
            selectedLanguage = dictationLanguage,
            onDismiss = { isLanguageMenuOpen = false },
            onSelect = { chosen ->
                isLanguageMenuOpen = false
                onSelectDictationLanguage(chosen)
            },
        )
    }
}

@Composable
private fun composerActionDescription(state: ComposerActionState): String = when (state.mode) {
    PocketIonComposerActionMode.MIC -> tr("Dictate message", "语音输入")
    PocketIonComposerActionMode.SEND -> if (state.queuesOnTap) {
        tr("Send (queues while the agent runs). Long-press to send now", "发送（运行中将排队发送，长按立即发送）")
    } else {
        tr("Send message", "发送消息")
    }
    PocketIonComposerActionMode.STOP -> tr("Stop response", "停止回复")
    PocketIonComposerActionMode.CONFIRM_EDIT -> if (state.hasContent) {
        tr("Save", "保存")
    } else {
        tr("Unsend queued message", "撤回排队消息")
    }
    PocketIonComposerActionMode.STOP_VOICE,
    PocketIonComposerActionMode.FINISHING_VOICE,
    -> tr("Stop dictation and edit", "停止收音并编辑")
}

@Composable
private fun SendNowMenu(isOpen: Boolean, label: String, onDismiss: () -> Unit, onSendNow: () -> Unit) {
    val style = LocalPocketIonStyle.current
    DropdownMenu(
        expanded = isOpen,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(style.radii.lg16),
        containerColor = style.colors.surfaceMenu,
        border = BorderStroke(style.metrics.dividerThickness, style.colors.cardBorder),
        shadowElevation = 8.dp,
        modifier = Modifier
            .widthIn(min = 168.dp)
            .testTag("composer-send-now-menu"),
    ) {
        PocketIonFloatingMenuRow(
            title = label,
            leadingIcon = Icons.Rounded.Bolt,
            onClick = onSendNow,
            modifier = Modifier.testTag("composer-send-now-action"),
        )
    }
}

/** `+`, or `✕` in the same place while someone speaks. */
@Composable
internal fun ComposerLeadingSlot(
    isVoiceActive: Boolean,
    permissionPreset: AgentPermissionPreset,
    onAddContext: () -> Unit,
    onCancelVoice: () -> Unit,
    addTestTag: String = "composer-btn-add-context",
    isHighlighted: Boolean = false,
) {
    val colors = LocalPocketIonStyle.current.colors
    val haptics = rememberAntigravityHaptics()
    PocketIonComposerLeadingButton(
        mode = if (isVoiceActive) PocketIonComposerLeadingMode.CANCEL_VOICE else PocketIonComposerLeadingMode.ADD,
        contentDescription = if (isVoiceActive) {
            tr("Cancel dictation", "取消语音输入")
        } else {
            tr("Add context and permissions", "添加上下文与权限")
        },
        onClick = {
            if (isVoiceActive) {
                haptics.sent()
                onCancelVoice()
            } else {
                onAddContext()
            }
        },
        isHighlighted = isHighlighted && !isVoiceActive,
        dotColor = colors.slotAmber.takeIf { permissionPreset == AgentPermissionPreset.TURBO },
        modifier = Modifier.testTag(if (isVoiceActive) "composer-btn-voice-cancel" else addTestTag),
    )
}

private enum class ComposerMiddle { NOTHING, MODEL, VOICE }

/**
 * Tells [content] whether the model stands between the two buttons. At the usual text size it does, and its name shortens
 * there. With larger text nothing more may be cut, so it has a line of its own ([ComposerModelLine]) when it doesn't fit, and
 * always at the largest sizes. Both places ask here, so it is in one of them.
 *
 * @param taken how much of the width here is not free for the model, to the pixel, or it would be in both places or in none.
 */
@Composable
internal fun ComposerModelRoom(
    model: ComposerModelPillParts,
    taken: Density.() -> Int = { 0 },
    content: @Composable (isBetweenButtons: Boolean) -> Unit,
) {
    when {
        isAccessibilityTextSize() -> content(false)
        LocalDensity.current.fontScale <= 1f -> content(true)
        else -> {
            val wanted = composerModelChipWidth(model)
            val notFree = LocalDensity.current.taken()
            BoxWithConstraints { content(wanted <= constraints.maxWidth - notFree) }
        }
    }
}

/** What stands between the two buttons: nothing with one line, the model with two if there is room, the wave while speaking. */
@Composable
internal fun ComposerRowMiddle(
    isExpanded: Boolean,
    voiceController: VoiceDictationController,
    model: ComposerModelPillParts,
    modelTestTag: String,
    onOpenModel: () -> Unit,
) = ComposerModelRoom(model) { isModelHere ->
    val reducedMotion = LocalPocketIonStyle.current.reducedMotion
    AnimatedContent(
        targetState = when {
            voiceController.isVoiceSessionUiActive -> ComposerMiddle.VOICE
            isExpanded && isModelHere -> ComposerMiddle.MODEL
            else -> ComposerMiddle.NOTHING
        },
        transitionSpec = {
            // The text comes back down to the place of the model, so the model is gone at once.
            val exit = if (targetState == ComposerMiddle.NOTHING) {
                ExitTransition.None
            } else {
                fadeOut(AntigravityMotion.Composer.toolbarFadeSpec(expanding = false, reducedMotion = reducedMotion))
            }
            fadeIn(AntigravityMotion.Composer.toolbarFadeSpec(expanding = true, reducedMotion = reducedMotion)) togetherWith exit using null
        },
        contentAlignment = Alignment.CenterStart,
        label = "composer-row-middle",
    ) { shown ->
        when (shown) {
            ComposerMiddle.NOTHING -> Unit
            ComposerMiddle.MODEL -> ComposerModelAssistChip(
                parts = model,
                onClick = onOpenModel,
                modifier = Modifier.testTag(modelTestTag),
            )
            ComposerMiddle.VOICE -> ComposerVoiceWaveAndTime(voiceController)
        }
    }
}

/** The model's own line under the text, when it isn't between the buttons. */
@Composable
internal fun ComposerModelLine(model: ComposerModelPillParts, modelTestTag: String, onOpenModel: () -> Unit) {
    val style = LocalPocketIonStyle.current
    val metrics = style.metrics
    ComposerModelRoom(
        model = model,
        taken = { (metrics.composerInset.roundToPx() + metrics.composerButton.roundToPx() + metrics.composerGap.roundToPx()) * 2 },
    ) { isBetweenButtons ->
        if (!isBetweenButtons) {
            ComposerModelAssistChip(
                parts = model,
                onClick = onOpenModel,
                modifier = Modifier
                    .padding(horizontal = metrics.composerTextInset, vertical = style.spacing.s4)
                    .testTag(modelTestTag),
                wraps = true,
            )
        }
    }
}
