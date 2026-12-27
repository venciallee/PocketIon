package dev.antigravity.android.ui.chat

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.isAccessibilityTextSize
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.StructuredQuestionStepItem
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords

/** Composer placeholder while an agent question panel is docked (`v2-and-ask-question`). */
internal const val AGENT_QUESTION_COMPOSER_PLACEHOLDER_EN: String = "Or type your own answer…"
internal const val AGENT_QUESTION_COMPOSER_PLACEHOLDER_ZH: String = "或直接输入你的回答…"

/** Shared v3 Simple docked panel shape matching the v3 approval surface (`r28`). */
internal val DockedQuestionPanelShape: RoundedCornerShape = RoundedCornerShape(28.dp)

private val OptionRowShape: RoundedCornerShape = RoundedCornerShape(14.dp)
private val CheckboxShape: RoundedCornerShape = RoundedCornerShape(6.dp)
internal val QuestionBackMinWidth = 104.dp

private data class ModalQuestionStep(
    val index: Int,
    val prompt: String,
    val options: List<ParsedQuestionOption>,
    val preselectedOptions: Set<String>,
    val isMultiSelect: Boolean,
)

internal data class ParsedQuestionOption(
    val rawOption: String,
    val title: String,
    val subtitle: String?,
    val isRecommended: Boolean,
)

private val RecommendedTagRegex = Regex(
    """[ \t]*[(（][ \t]*(?:recommended|推荐)[ \t]*[)）][ \t]*""",
    RegexOption.IGNORE_CASE,
)

internal fun parseQuestionOptionPresentation(raw: String): ParsedQuestionOption {
    val trimmed = raw.trim()
    val isRecommended = RecommendedTagRegex.containsMatchIn(trimmed)
    val cleaned = trimmed
        .replace(RecommendedTagRegex, " ")
        .replace(Regex("[ \\t]{2,}"), " ")
        .trim()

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
 * Parses and orders question options so the agent's recommended pick(s) always appear first
 * while preserving the relative order of all remaining choices.
 */
internal fun orderQuestionOptions(options: List<String>): List<ParsedQuestionOption> {
    val parsed = options.map(::parseQuestionOptionPresentation)
    val (recommended, others) = parsed.partition { it.isRecommended }
    return if (recommended.isEmpty()) parsed else recommended + others
}

private fun initialRecommendedSelection(
    orderedOptions: List<ParsedQuestionOption>,
    isMultiSelect: Boolean,
): Set<String> {
    val recommended = orderedOptions.filter { it.isRecommended }
    if (recommended.isEmpty()) return emptySet()
    return if (isMultiSelect) {
        recommended.map { it.rawOption }.toSet()
    } else {
        setOf(recommended.first().rawOption)
    }
}

/**
 * Elevated M3 docked surface color shared by v3 approval and agent question panels:
 * `#222326` (`colors.surfacePopover`) in dark mode and `MaterialTheme.colorScheme.surfaceContainerHigh` in light mode.
 */
@Composable
internal fun dockedQuestionSurfaceColor(): Color {
    val colors = LocalPocketIonStyle.current.colors
    return if (colors.isDark) colors.surfacePopover else MaterialTheme.colorScheme.surfaceContainerHigh
}

/**
 * PocketIon UE v3 Simple inline docked agent question panel (`v2-and-ask-question`).
 *
 * Uses the exact same docked elevated surface above the composer as the v3 approval panel
 * (`RoundedCornerShape(28.dp)`, `16.dp` padding, `12.dp` spacing, `#222326` dark / light
 * `surfaceContainerHigh`):
 * - Title: agent's question (`16.sp` Medium `inkReading`, optional `"1 of N"` muted counter)
 * - Options: `20.dp` monochrome radio/checkbox rows with `14.dp` rounded subtle row highlight,
 *   recommended option first and pre-selected with muted inline `· Recommended` (`· 推荐`) suffix,
 *   and `14.sp` `inkSecondary` description underneath
 * - Primary CTA: full-width `48.dp` height, `24.dp` pill radius prominent monochrome `Submit` (`提交`)
 *
 * Intentionally omits any ModalBottomSheet wrapper, `"Question pending"` header, icon badge,
 * close button, and `"Something else…"` write-in input — typing directly in the composer below
 * IS the free-form answer.
 */
@Composable
internal fun DockedAgentQuestionPanel(
    step: CascadeStep,
    requested: RequestedInteraction,
    structuredSteps: List<StructuredQuestionStepItem> = emptyList(),
    onSubmit: (InteractionDecision.AnswerQuestion) -> Unit,
    modifier: Modifier = Modifier,
    queueCountLabel: String? = null,
    isSubmitting: Boolean = false,
    failureMessage: String? = null,
    picks: QuestionPicks = remember(step.waitingInteractionKey) { QuestionPicks() },
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("card-docked-question-${step.stepIndex}"),
        shape = DockedQuestionPanelShape,
        color = dockedQuestionSurfaceColor(),
        shadowElevation = 0.dp,
    ) {
        AgentQuestionPanelContent(
            step = step,
            requested = requested,
            structuredSteps = structuredSteps,
            onSubmit = onSubmit,
            queueCountLabel = queueCountLabel,
            isSubmitting = isSubmitting,
            failureMessage = failureMessage,
            picks = picks,
        )
    }
}

/** What was picked so far. The page keeps it, so the card can step aside for a list of suggestions and come back. */
internal class QuestionPicks {
    var stepIndex by mutableIntStateOf(0)

    /** Only what was picked by hand. Until then what the agent recommends counts. */
    val byStep = mutableStateMapOf<Int, Set<String>>()
}

/**
 * The question and what can be picked. The options get the room that is left and scroll in it: Submit and the field to write in
 * stay in sight over the keyboard. With large text the question alone can fill that room, so it scrolls along with them.
 *
 * @param questionKey the next question starts at its top.
 * @param options null when there is nothing to pick, only something to write.
 */
@Composable
internal fun ColumnScope.QuestionOverOptions(
    questionKey: Any?,
    optionsHeight: Dp,
    question: @Composable () -> Unit,
    options: (@Composable ColumnScope.() -> Unit)?,
) {
    val spacing = LocalPocketIonStyle.current.spacing
    val scroll = remember(questionKey) { ScrollState(0) }
    val inRoomLeft = Modifier.weight(1f, fill = false).fillMaxWidth()
    // 6dp outer + 10dp inner horizontal padding aligns the radio circles at 16dp with the title and Submit.
    val inset = Modifier.padding(horizontal = spacing.s6)
    if (isAccessibilityTextSize()) {
        Column(
            modifier = inRoomLeft.testTag("question-scroll").verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(spacing.s12),
        ) {
            question()
            if (options != null) Column(modifier = inset, verticalArrangement = Arrangement.spacedBy(spacing.s2), content = options)
        }
    } else {
        question()
        if (options != null) {
            Column(
                modifier = inRoomLeft.heightIn(max = optionsHeight).verticalScroll(scroll).then(inset),
                verticalArrangement = Arrangement.spacedBy(spacing.s2),
                content = options,
            )
        }
    }
}

@Composable
private fun AgentQuestionPanelContent(
    step: CascadeStep,
    requested: RequestedInteraction,
    structuredSteps: List<StructuredQuestionStepItem>,
    onSubmit: (InteractionDecision.AnswerQuestion) -> Unit,
    queueCountLabel: String? = null,
    isSubmitting: Boolean = false,
    failureMessage: String? = null,
    picks: QuestionPicks,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val fallbackQuestionPrompt = UeWords.agentNeedsInput(LocalAppLanguage.current)

    val modalSteps = remember(step.waitingInteractionKey, requested, structuredSteps, fallbackQuestionPrompt) {
        val askSpec = requested.askQuestion
        if (askSpec != null) {
            val promptText = askSpec.question.trim().takeIf { it.isNotEmpty() }
                ?: requested.rawSummary?.trim()?.takeIf { it.isNotEmpty() }
                ?: fallbackQuestionPrompt
            val ordered = orderQuestionOptions(askSpec.options)
            listOf(
                ModalQuestionStep(
                    index = 0,
                    prompt = promptText,
                    options = ordered,
                    preselectedOptions = initialRecommendedSelection(ordered, askSpec.isMultiSelect),
                    isMultiSelect = askSpec.isMultiSelect,
                ),
            )
        } else if (structuredSteps.isNotEmpty()) {
            structuredSteps.mapIndexed { idx, item ->
                val ordered = orderQuestionOptions(item.options)
                val preselected = item.selectedOptions.ifEmpty {
                    initialRecommendedSelection(ordered, item.isMultiSelect)
                }
                ModalQuestionStep(
                    index = idx,
                    prompt = item.questionTitle,
                    options = ordered,
                    preselectedOptions = preselected,
                    isMultiSelect = item.isMultiSelect,
                )
            }
        } else {
            val promptText = requested.rawSummary?.trim()?.takeIf { it.isNotEmpty() }
                ?: fallbackQuestionPrompt
            listOf(
                ModalQuestionStep(
                    index = 0,
                    prompt = promptText,
                    options = emptyList(),
                    preselectedOptions = emptySet(),
                    isMultiSelect = false,
                ),
            )
        }
    }

    val recommended = remember(step.waitingInteractionKey) { modalSteps.associate { it.index to it.preselectedOptions } }
    fun picked(index: Int): Set<String> = picks.byStep[index] ?: recommended[index].orEmpty()

    val safeIndex = picks.stepIndex.coerceIn(0, modalSteps.lastIndex)
    val activeStep = modalSteps[safeIndex]
    val isMultiStep = modalSteps.size > 1
    val isLastStep = safeIndex >= modalSteps.lastIndex
    val currentSelections = picked(safeIndex)
    val hasCurrentAnswer = currentSelections.isNotEmpty()

    val counterText = when {
        isMultiStep -> tr("${safeIndex + 1} of ${modalSteps.size}", "${safeIndex + 1} / ${modalSteps.size}")
        !queueCountLabel.isNullOrBlank() -> queueCountLabel
        else -> null
    }

    val promptSplit = remember(activeStep.prompt) {
        val parts = activeStep.prompt.split("\n\n", limit = 2)
        parts[0].trim() to parts.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
    }

    val haptics = rememberAntigravityHaptics()

    fun submitAllAnswers() {
        haptics.sent()
        val orderedAnswers = buildList {
            for (item in modalSteps) {
                val chosen = picked(item.index)
                if (chosen.isNotEmpty()) {
                    val orderedForStep = item.options
                        .map { it.rawOption }
                        .filter { it in chosen }
                    if (orderedForStep.isNotEmpty()) {
                        addAll(orderedForStep)
                    } else {
                        addAll(chosen.sorted())
                    }
                }
            }
        }
        onSubmit(
            InteractionDecision.AnswerQuestion(
                selectedOptions = orderedAnswers,
                customWriteIn = null,
            ),
        )
    }

    fun handlePrimaryAction() {
        if (!hasCurrentAnswer || isSubmitting) return
        if (!isLastStep) {
            picks.stepIndex = (safeIndex + 1).coerceAtMost(modalSteps.lastIndex)
        } else {
            submitAllAnswers()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        QuestionOverOptions(
            questionKey = step.waitingInteractionKey to safeIndex,
            optionsHeight = 320.dp,
            question = {
                // Question title (+ optional muted "1 of N" counter when multi-question or queued)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AgentQuestionTitleRow(
                        title = promptSplit.first,
                        counterText = counterText,
                    )
                    promptSplit.second?.let { sub ->
                        Text(
                            text = sub,
                            style = style.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
                            color = colors.inkSecondary,
                        )
                    }
                }
            },
            options = if (activeStep.options.isEmpty()) {
                null
            } else {
                {
                    activeStep.options.forEachIndexed { optionIdx, parsed ->
                        val rawOption = parsed.rawOption
                        val isSelected = rawOption in currentSelections
                        AgentQuestionOptionRow(
                            parsed = parsed,
                            isSelected = isSelected,
                            isMultiSelect = activeStep.isMultiSelect,
                            enabled = !isSubmitting,
                            onClick = {
                                if (activeStep.isMultiSelect) {
                                    val updated = currentSelections.toMutableSet()
                                    if (isSelected) {
                                        updated.remove(rawOption)
                                    } else {
                                        updated.add(rawOption)
                                    }
                                    picks.byStep[safeIndex] = updated
                                } else {
                                    picks.byStep[safeIndex] = setOf(rawOption)
                                }
                            },
                            modifier = Modifier.testTag("q-opt-live-$safeIndex-$optionIdx"),
                        )
                    }
                }
            },
        )
        if (activeStep.options.isEmpty()) {
            Text(
                text = UeWords.answerBelow(LocalAppLanguage.current),
                style = style.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
                color = colors.inkSecondary,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        if (!failureMessage.isNullOrBlank()) {
            Text(
                text = failureMessage,
                style = style.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = colors.destructiveForeground,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        // Primary CTA row (48dp height, 24dp pill radius prominent monochrome Submit / Next)
        if (activeStep.options.isNotEmpty() || !isLastStep) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isMultiStep && safeIndex > 0) {
                    PocketIonSecondaryButton(
                        text = tr("Back", "上一步"),
                        onClick = { picks.stepIndex = (safeIndex - 1).coerceAtLeast(0) },
                        enabled = !isSubmitting,
                        containerColor = Color.Transparent,
                        borderColor = colors.hairlineStrong,
                        labelStyle = style.typography.titleMedium,
                        modifier = Modifier
                            .widthIn(min = QuestionBackMinWidth)
                            .testTag("q-btn-back"),
                    )
                }

                PocketIonPrimaryButton(
                    text = if (isLastStep) tr("Submit", "提交") else tr("Next", "下一步"),
                    onClick = { handlePrimaryAction() },
                    enabled = hasCurrentAnswer,
                    isLoading = isSubmitting,
                    labelStyle = style.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("q-btn-next"),
                )
            }
        }
    }
}

@Composable
internal fun AgentQuestionTitleRow(
    title: String,
    counterText: String?,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    if (counterText.isNullOrBlank()) {
        Text(
            text = title,
            style = style.typography.titleMedium.copy(
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 21.sp,
            ),
            color = colors.inkReading,
            modifier = modifier.fillMaxWidth(),
        )
    } else {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = title,
                style = style.typography.titleMedium.copy(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 21.sp,
                ),
                color = colors.inkReading,
                modifier = Modifier
                    .weight(1f)
                    .alignByBaseline(),
            )
            Text(
                text = counterText,
                style = style.typography.bodyMedium,
                color = colors.inkMuted,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.alignByBaseline(),
            )
        }
    }
}

@Composable
internal fun AgentQuestionOptionRow(
    parsed: ParsedQuestionOption,
    isSelected: Boolean,
    isMultiSelect: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val style = LocalPocketIonStyle.current
    val haptics = rememberAntigravityHaptics()
    val colors = style.colors
    val selectedHighlight = if (colors.isDark) {
        Color.White.copy(alpha = 0.06f)
    } else {
        Color(UeSpec.Palette.INK_LIGHT).copy(alpha = 0.04f)
    }
    val recommendedSuffix = tr(" · Recommended", " · 推荐")
    val optionTitleAnnotated = remember(parsed.title, parsed.isRecommended, recommendedSuffix, colors.inkMuted) {
        buildAnnotatedString {
            append(parsed.title)
            if (parsed.isRecommended) {
                withStyle(
                    SpanStyle(
                        fontWeight = FontWeight.Normal,
                        color = colors.inkMuted,
                    ),
                ) {
                    append(recommendedSuffix)
                }
            }
        }
    }

    Surface(
        onClick = {
            if (isMultiSelect || !isSelected) haptics.changed()
            onClick()
        },
        enabled = enabled,
        shape = OptionRowShape,
        color = if (isSelected) selectedHighlight else Color.Transparent,
        shadowElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .semantics {
                selected = isSelected
                role = if (isMultiSelect) Role.Checkbox else Role.RadioButton
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // One line alone sits in the middle of its 48dp.
                .padding(horizontal = 10.dp, vertical = if (parsed.subtitle == null) 13.dp else 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (isMultiSelect) {
                Box(
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(20.dp)
                        .clip(CheckboxShape)
                        .then(
                            if (isSelected) {
                                Modifier.background(colors.inkReading)
                            } else {
                                Modifier.border(
                                    width = 1.6.dp,
                                    color = colors.inkMuted,
                                    shape = CheckboxShape,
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
                Box(
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .then(
                            if (isSelected) {
                                Modifier.background(colors.inkReading)
                            } else {
                                Modifier.border(
                                    width = 1.6.dp,
                                    color = colors.inkMuted,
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
                Text(
                    text = optionTitleAnnotated,
                    style = style.typography.titleMedium.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 21.sp,
                    ),
                    color = colors.inkReading,
                )
                parsed.subtitle?.let { sub ->
                    Text(
                        text = sub,
                        style = style.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                        ),
                        color = colors.inkSecondary,
                    )
                }
            }
        }
    }
}
