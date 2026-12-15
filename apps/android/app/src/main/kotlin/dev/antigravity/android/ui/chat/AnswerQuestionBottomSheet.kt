package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.StructuredQuestionStepItem

private data class ModalQuestionStep(
    val index: Int,
    val pillLabel: String,
    val prompt: String,
    val options: List<String>,
    val isMultiSelect: Boolean,
)

internal data class ParsedQuestionOption(
    val rawOption: String,
    val title: String,
    val subtitle: String?,
    val isRecommended: Boolean,
)

internal fun parseQuestionOptionPresentation(raw: String): ParsedQuestionOption {
    val trimmed = raw.trim()
    val recommendedPattern = Regex("""\s*\(recommended\)\s*""", RegexOption.IGNORE_CASE)
    val isRecommended = recommendedPattern.containsMatchIn(trimmed)
    val cleaned = trimmed.replace(recommendedPattern, " ").replace(Regex("\\s{2,}"), " ").trim()

    val (title, subtitle) = when {
        cleaned.contains('\n') -> {
            val parts = cleaned.split('\n', limit = 2)
            parts[0].trim() to parts[1].trim().takeIf { it.isNotEmpty() }
        }
        cleaned.contains(" — ") -> {
            val parts = cleaned.split(" — ", limit = 2)
            parts[0].trim() to parts[1].trim().takeIf { it.isNotEmpty() }
        }
        else -> cleaned to null
    }
    return ParsedQuestionOption(
        rawOption = raw,
        title = title.ifEmpty { raw },
        subtitle = subtitle,
        isRecommended = isRecommended,
    )
}

/**
 * Board 062 — Native Material 3 Expressive modal bottom sheet for live `ASK_QUESTION` /
 * `ELICITATION` gates:
 * - Violet 40×40dp leading icon box + `"Question pending"` + `"Choose one · or write your own"`
 * - 19sp SemiBold prompt + optional description
 * - r16 option cards with Ion Blue filled radio (dark inner dot) / checkbox, Emerald `Recommended` badge
 * - 1.5dp dashed-border `"Something else…"` write-in card
 * - Full-width monochrome `Submit` / `Next` CTA
 */
@Composable
internal fun AnswerQuestionBottomSheet(
    step: CascadeStep,
    requested: RequestedInteraction,
    structuredSteps: List<StructuredQuestionStepItem>,
    onSubmit: (InteractionDecision.AnswerQuestion) -> Unit,
    onDismiss: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val fallbackQuestionPrompt = tr("Agent needs your input to continue.", "Agent 需要你的确认才能继续。")
    val fallbackTabLabel = tr("1 Question", "1 问题")

    val modalSteps = remember(step.waitingInteractionKey, requested, structuredSteps, fallbackQuestionPrompt, fallbackTabLabel) {
        val askSpec = requested.askQuestion
        if (askSpec != null) {
            val promptText = askSpec.question.trim().takeIf { it.isNotEmpty() }
                ?: requested.rawSummary?.trim()?.takeIf { it.isNotEmpty() }
                ?: fallbackQuestionPrompt
            listOf(
                ModalQuestionStep(
                    index = 0,
                    pillLabel = fallbackTabLabel,
                    prompt = promptText,
                    options = askSpec.options,
                    isMultiSelect = askSpec.isMultiSelect,
                ),
            )
        } else if (structuredSteps.isNotEmpty()) {
            structuredSteps.mapIndexed { idx, item ->
                ModalQuestionStep(
                    index = idx,
                    pillLabel = "${item.stepNumber} ${item.shortTabTitle}",
                    prompt = item.questionTitle,
                    options = item.options,
                    isMultiSelect = item.isMultiSelect,
                )
            }
        } else {
            val promptText = requested.rawSummary?.trim()?.takeIf { it.isNotEmpty() }
                ?: fallbackQuestionPrompt
            listOf(
                ModalQuestionStep(
                    index = 0,
                    pillLabel = fallbackTabLabel,
                    prompt = promptText,
                    options = emptyList(),
                    isMultiSelect = false,
                ),
            )
        }
    }

    var currentStepIndex by remember(step.waitingInteractionKey) { mutableIntStateOf(0) }
    val selectedByStep = remember(step.waitingInteractionKey) { mutableStateMapOf<Int, Set<String>>() }
    var customWriteIn by remember(step.waitingInteractionKey) { mutableStateOf("") }

    val safeIndex = currentStepIndex.coerceIn(0, modalSteps.lastIndex)
    val activeStep = modalSteps[safeIndex]
    val isMultiStep = modalSteps.size > 1
    val isLastStep = safeIndex >= modalSteps.lastIndex
    val currentSelections = selectedByStep[safeIndex].orEmpty()
    val hasCurrentAnswer = currentSelections.isNotEmpty() || customWriteIn.trim().isNotEmpty()

    val promptSplit = remember(activeStep.prompt) {
        val parts = activeStep.prompt.split("\n\n", limit = 2)
        parts[0].trim() to parts.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun submitAllAnswers() {
        val orderedAnswers = buildList {
            for (item in modalSteps) {
                val chosen = selectedByStep[item.index].orEmpty()
                if (chosen.isNotEmpty()) {
                    val orderedForStep = item.options.filter { it in chosen }
                    if (orderedForStep.isNotEmpty()) {
                        addAll(orderedForStep)
                    } else {
                        addAll(chosen.sorted())
                    }
                }
            }
        }
        val trimmedWriteIn = customWriteIn.trim().takeIf { it.isNotEmpty() }
        onSubmit(
            InteractionDecision.AnswerQuestion(
                selectedOptions = orderedAnswers,
                customWriteIn = trimmedWriteIn,
            ),
        )
    }

    fun handlePrimaryAction() {
        if (!hasCurrentAnswer) return
        if (!isLastStep) {
            currentStepIndex = (safeIndex + 1).coerceAtMost(modalSteps.lastIndex)
        } else {
            submitAllAnswers()
        }
    }

    val ionBlue = PocketIonAccentSlot.ION_BLUE.fillColor(colors)
    val emeraldFill = PocketIonAccentSlot.EMERALD.fillColor(colors)
    val emeraldText = PocketIonAccentSlot.EMERALD.textColor(colors)
    val dashedBorderColor = colors.inkMuted.copy(alpha = 0.42f)

    AntigravityMaterialSheetContainer(
        onDismiss = onDismiss,
        scrimTestTag = "question-sheet-scrim",
        containerColor = colors.surfaceSheetContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("answer-question-modal-sheet"),
        ) {
            // Board 062 Header: Violet 40×40 box + title/subtitle + 48dp Close
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PocketIonLeadingIconBox(
                    icon = Icons.Rounded.HelpOutline,
                    slot = PocketIonAccentSlot.VIOLET,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = if (isMultiStep) {
                            tr(
                                "Question ${safeIndex + 1} of ${modalSteps.size}",
                                "待回答问题 · 第 ${safeIndex + 1}/${modalSteps.size} 题",
                            )
                        } else {
                            tr("Question pending", "待回答问题")
                        },
                        style = style.typography.titleMedium.copy(fontSize = 16.sp),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (activeStep.isMultiSelect) {
                            tr("Select all that apply · or write your own", "可多选 · 或自行补充")
                        } else {
                            tr("Choose one · or write your own", "单选 · 或自行补充")
                        },
                        style = style.typography.bodySmall,
                        color = colors.inkSecondary,
                        maxLines = 1,
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("btn-close-question-sheet"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = tr("Close", "关闭"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // Scrollable Question Body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (isMultiStep) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        modalSteps.forEach { item ->
                            val isActive = item.index == safeIndex
                            val isDone = selectedByStep[item.index].orEmpty().isNotEmpty() && !isActive
                            Surface(
                                onClick = { currentStepIndex = item.index },
                                shape = CircleShape,
                                color = if (isActive) colors.monochromeCtaBackground else colors.surfaceWell,
                                shadowElevation = 0.dp,
                                modifier = Modifier.testTag("q-step-${item.index + 1}"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (isDone) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = colors.statusDone,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                    Text(
                                        text = item.pillLabel,
                                        style = style.typography.labelMedium.copy(
                                            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                                        ),
                                        color = if (isActive) colors.monochromeCtaForeground else colors.inkSecondary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }

                // 19sp SemiBold Prompt + optional description
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = promptSplit.first,
                        style = style.typography.headline.copy(
                            fontSize = 19.sp,
                            lineHeight = 25.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = colors.inkReading,
                    )
                    promptSplit.second?.let { sub ->
                        Text(
                            text = sub,
                            style = style.typography.secondary,
                            color = colors.inkSecondary,
                        )
                    }
                }

                // Option Cards (r16, Ion Blue filled radio w/ dark center dot, Emerald Recommended badge)
                if (activeStep.options.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        activeStep.options.forEachIndexed { optionIdx, option ->
                            val isSelected = option in currentSelections
                            val parsed = remember(option) { parseQuestionOptionPresentation(option) }
                            val rowInteraction = remember { MutableInteractionSource() }
                            Surface(
                                onClick = {
                                    val updated = currentSelections.toMutableSet()
                                    if (isSelected) {
                                        updated.remove(option)
                                    } else if (activeStep.isMultiSelect) {
                                        updated.add(option)
                                    } else {
                                        updated.clear()
                                        updated.add(option)
                                    }
                                    selectedByStep[safeIndex] = updated
                                },
                                interactionSource = rowInteraction,
                                shape = RoundedCornerShape(style.radii.card),
                                color = if (isSelected) ionBlue.copy(alpha = 0.10f) else colors.surfaceElevated,
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) ionBlue else colors.cardBorder,
                                ),
                                shadowElevation = 0.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 52.dp)
                                    .antigravityTactilePress(rowInteraction)
                                    .testTag("q-opt-live-$safeIndex-$optionIdx"),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    if (activeStep.isMultiSelect) {
                                        Box(
                                            modifier = Modifier
                                                .size(20.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .then(
                                                    if (isSelected) {
                                                        Modifier.background(ionBlue)
                                                    } else {
                                                        Modifier.border(
                                                            width = 1.5.dp,
                                                            color = colors.inkMuted.copy(alpha = 0.55f),
                                                            shape = RoundedCornerShape(6.dp),
                                                        )
                                                    },
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = colors.canvasObsidian,
                                                    modifier = Modifier.size(14.dp),
                                                )
                                            }
                                        }
                                    } else {
                                        // Board 062: Ion Blue filled circle with dark inner dot when selected
                                        Box(
                                            modifier = Modifier
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .then(
                                                    if (isSelected) {
                                                        Modifier.background(ionBlue)
                                                    } else {
                                                        Modifier.border(
                                                            width = 1.5.dp,
                                                            color = colors.inkMuted.copy(alpha = 0.55f),
                                                            shape = CircleShape,
                                                        )
                                                    },
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (isSelected) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(7.dp)
                                                        .clip(CircleShape)
                                                        .background(colors.canvasObsidian),
                                                )
                                            }
                                        }
                                    }

                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                text = parsed.title,
                                                style = style.typography.titleSmall.copy(
                                                    fontSize = 14.5.sp,
                                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                ),
                                                color = colors.inkReading,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (parsed.isRecommended) {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = emeraldFill.copy(alpha = 0.14f),
                                                    shadowElevation = 0.dp,
                                                ) {
                                                    Text(
                                                        text = tr("Recommended", "推荐"),
                                                        style = style.typography.bodySmall.copy(
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                        ),
                                                        color = emeraldText,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                        }
                                        parsed.subtitle?.let { sub ->
                                            Text(
                                                text = sub,
                                                style = style.typography.bodySmall,
                                                color = colors.inkSecondary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Board 062: 1.5dp dashed-border "Something else…" write-in box
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(style.radii.card))
                        .background(colors.surfaceObsidian)
                        .drawBehind {
                            val strokePx = 1.5.dp.toPx()
                            val cornerPx = style.radii.card.toPx()
                            drawRoundRect(
                                color = if (customWriteIn.isNotBlank()) ionBlue else dashedBorderColor,
                                cornerRadius = CornerRadius(cornerPx, cornerPx),
                                style = Stroke(
                                    width = strokePx,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f),
                                ),
                            )
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 50.dp)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                        val placeholder = tr("Something else…", "其他补充…")
                        BasicTextField(
                            value = customWriteIn,
                            onValueChange = { customWriteIn = it },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("q-input-something-else"),
                            maxLines = 3,
                            textStyle = style.typography.body.copy(
                                fontSize = 14.5.sp,
                                color = colors.inkReading,
                            ),
                            cursorBrush = SolidColor(colors.inkReading),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = { handlePrimaryAction() },
                            ),
                            decorationBox = { inner ->
                                if (customWriteIn.isEmpty()) {
                                    Text(
                                        text = placeholder,
                                        style = style.typography.body.copy(fontSize = 14.5.sp),
                                        color = colors.inkMuted,
                                    )
                                }
                                inner()
                            },
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = colors.subtleDivider)

            // Monochrome Footer Action Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isMultiStep && safeIndex > 0) {
                    PocketIonSecondaryButton(
                        text = tr("Back", "上一步"),
                        onClick = { currentStepIndex = (safeIndex - 1).coerceAtLeast(0) },
                        size = PocketIonButtonSize.REGULAR_48,
                        modifier = Modifier.testTag("q-btn-back"),
                    )
                }

                PocketIonPrimaryButton(
                    text = if (isLastStep) tr("Submit", "提交回答") else tr("Next", "下一步"),
                    onClick = { handlePrimaryAction() },
                    enabled = hasCurrentAnswer,
                    size = PocketIonButtonSize.REGULAR_48,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("q-btn-next"),
                )
            }
        }
    }
}
