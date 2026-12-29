package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.review.couldntBecause
import dev.antigravity.android.ui.review.rememberConversationComputerName
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.StructuredQuestionStepItem
import dev.antigravity.shared.model.TopBarPolicy
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * PocketIon UE v3 Simple multi-step `/plan interview` screen (`v2-and-ask-question`):
 * docks the elevated `r28` question panel directly above the live freeform composer
 * (no `"Question pending"` chrome, no icon badge, no segmented bar, no `"Something else…"` row).
 */
@Composable
fun StructuredQuestionScreen(
    coordinator: AntigravityCoreCoordinator,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Outlives this screen, so leaving it does not cancel an answer that is being sent. */
    sendScope: CoroutineScope? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val chatState by coordinator.chatState.collectAsStateWithLifecycle()
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val computerName = rememberConversationComputerName(coordinator, chatState.activeCascadeId)
    val screenScope = rememberCoroutineScope()
    val scope = sendScope ?: screenScope
    val activeSummary = syncState.summaries.firstOrNull { it.cascadeId == chatState.activeCascadeId }
    val headerTitle = activeSummary?.let { coordinator.displayTitleForSummary(it) }?.takeIf { it.isNotBlank() }
        ?: if (coordinator.isVerificationMode) {
            tr("Audit log for admin actions", "管理员操作审计日志")
        } else {
            tr("Plan interview", "规划访谈")
        }
    val headerProject = activeSummary?.projectSlug?.trim().orEmpty()
    val headerSubtitle = when {
        headerProject.isNotBlank() -> "$headerProject · ${tr("/plan interview", "/plan 需求访谈")}"
        coordinator.isVerificationMode -> tr("ledger-svc · /plan interview", "ledger-svc · /plan 需求访谈")
        else -> tr("/plan interview", "/plan 需求访谈")
    }

    val questions = chatState.structuredQuestions.ifEmpty { defaultStructuredQuestionsFallback() }
    val activeIdx = chatState.activeQuestionStepIndex.coerceIn(0, questions.lastIndex)
    val activeQuestion = questions[activeIdx]
    val isLastStep = activeIdx >= questions.lastIndex
    val orderedOptions = remember(activeQuestion.options) {
        orderQuestionOptions(activeQuestion.options)
    }

    var freeformReply by remember { mutableStateOf("") }
    var submittedBanner by remember { mutableStateOf<String?>(null) }
    var answerError by remember { mutableStateOf<String?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }
    // The button that was tapped has the ring. The other one is only turned off.
    var isSubmittingChoices by remember { mutableStateOf(false) }
    val voiceController = rememberVoiceDictationController()
    val haptics = rememberAntigravityHaptics()
    val topBarHeight = remember { mutableIntStateOf(0) }

    /** Says that the answer was sent only once it was. Returns false when there was nothing to answer. */
    fun sendAnswer(
        answer: InteractionDecision.AnswerQuestion,
        sentText: String,
        onSent: () -> Unit = {},
    ): Boolean {
        if (isSubmitting) return false
        answerError = null
        submittedBanner = null
        if (coordinator.isVerificationMode) {
            haptics.sent()
            submittedBanner = sentText
            onSent()
            if (coordinator.isInteractiveDemoMode) {
                chatState.activePendingWaitingStep?.let {
                    coordinator.answerRequestLocally(chatState.activeCascadeId, it.stepIndex, approved = true, it.waitingInteractionKey)
                }
            }
            return true
        }
        val waiting = chatState.activePendingWaitingStep
        if (waiting == null) {
            haptics.failed()
            answerError = "${UeWords.couldnt(lang.t("send your answer", "发送回答"), lang)} · ${UeWords.requestIsOver(lang)}"
            return false
        }
        haptics.sent()
        isSubmitting = true
        scope.launch {
            try {
                coordinator.resolveWaitingInteraction(
                    cascadeId = chatState.activeCascadeId,
                    stepIndex = waiting.stepIndex,
                    decision = answer,
                    stepOverride = waiting,
                )
                submittedBanner = sentText
                onSent()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (coordinator.isComputerThere) haptics.failed()
                answerError = couldntBecause(
                    what = lang.t("send your answer", "发送回答"),
                    error = e,
                    computerName = computerName,
                    isCloudRelay = coordinator.connectionState.value.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY,
                    lang = lang,
                )
            } finally {
                isSubmitting = false
                isSubmittingChoices = false
            }
        }
        return true
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian),
        containerColor = colors.canvasObsidian,
        topBar = {
            PocketIonTopAppBar(
                title = headerTitle,
                subtitle = headerSubtitle,
                modifier = Modifier
                    .onSizeChanged { topBarHeight.intValue = it.height }
                    .statusBarsPadding(),
                navigationIcon = {
                    AntigravityBackButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("btn-question-back"),
                    )
                },
            )
        },
        bottomBar = {
            val spacing = style.spacing
            Column(
                modifier = Modifier
                    .endBelow { topBarHeight.intValue }
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = spacing.screenHorizontal, vertical = spacing.s12),
                verticalArrangement = Arrangement.spacedBy(spacing.s16),
            ) {
                // UE v3 Simple Docked Question Panel directly above the composer
                Surface(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .testTag("structured-question-card"),
                    shape = DockedQuestionPanelShape,
                    color = dockedQuestionSurfaceColor(),
                    shadowElevation = 0.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = spacing.s16),
                        verticalArrangement = Arrangement.spacedBy(spacing.s12),
                    ) {
                        QuestionOverOptions(
                            questionKey = activeIdx,
                            optionsHeight = 280.dp,
                            question = {
                                AgentQuestionTitleRow(
                                    title = activeQuestion.questionTitle,
                                    counterText = if (questions.size > 1) {
                                        tr("${activeIdx + 1} of ${questions.size}", "${activeIdx + 1} / ${questions.size}")
                                    } else {
                                        null
                                    },
                                    modifier = Modifier.padding(horizontal = spacing.s16),
                                )
                            },
                            options = {
                                orderedOptions.forEachIndexed { optIdx, parsed ->
                                    val isSelected = parsed.rawOption in activeQuestion.selectedOptions
                                    AgentQuestionOptionRow(
                                        parsed = parsed,
                                        isSelected = isSelected,
                                        isMultiSelect = activeQuestion.isMultiSelect,
                                        onClick = {
                                            coordinator.chatStore.toggleQuestionOption(
                                                option = parsed.rawOption,
                                                stepIndex = activeIdx,
                                            )
                                        },
                                        modifier = Modifier.testTag("question-option-$optIdx"),
                                    )
                                }
                            },
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = spacing.s16),
                            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (activeIdx > 0) {
                                PocketIonSecondaryButton(
                                    text = tr("Back", "上一步"),
                                    onClick = {
                                        coordinator.chatStore.setActiveQuestionStepIndex(activeIdx - 1)
                                    },
                                    containerColor = Color.Transparent,
                                    borderColor = colors.hairlineStrong,
                                    labelStyle = style.typography.titleMedium,
                                    modifier = Modifier
                                        .widthIn(min = QuestionBackMinWidth)
                                        .testTag("btn-question-prev"),
                                )
                            }

                            PocketIonPrimaryButton(
                                text = if (isLastStep) tr("Submit", "提交") else tr("Next", "下一步"),
                                onClick = {
                                    if (!isLastStep) {
                                        coordinator.chatStore.setActiveQuestionStepIndex(activeIdx + 1)
                                    } else if (!isSubmitting) {
                                        val combinedOptions = questions.flatMap { q ->
                                            q.options.filter { it in q.selectedOptions }.ifEmpty { q.selectedOptions.sorted() }
                                        }
                                        val combinedWriteIn = questions
                                            .map { it.customWriteIn.trim() }
                                            .filter { it.isNotEmpty() }
                                            .joinToString("; ")
                                            .takeIf { it.isNotEmpty() }
                                        val isSending = sendAnswer(
                                            answer = InteractionDecision.AnswerQuestion(
                                                selectedOptions = combinedOptions,
                                                customWriteIn = combinedWriteIn,
                                            ),
                                            sentText = lang.t(
                                                "Decisions submitted to Gemini 4 Neon",
                                                "已将选择提交给 Gemini 4 Neon",
                                            ),
                                        )
                                        isSubmittingChoices = isSending && isSubmitting
                                        // The conversation shows the error if sending fails after this.
                                        if (isSending) onBack()
                                    }
                                },
                                enabled = !isSubmitting,
                                isLoading = isSubmittingChoices,
                                labelStyle = style.typography.titleMedium,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("btn-question-next"),
                            )
                        }
                    }
                }

                answerError?.let { errorText ->
                    Text(
                        text = errorText,
                        style = style.typography.bodySmall,
                        color = colors.statusError,
                        modifier = Modifier.testTag("question-answer-error"),
                    )
                }
                // Live free-form composer pill — typing here IS the custom answer
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(style.radii.composerPill),
                    color = colors.surfacePopover,
                    shadowElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = style.metrics.composerHeight)
                            .padding(start = spacing.s16, end = spacing.s8, top = spacing.s8, bottom = spacing.s8),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                    ) {
                        val freeformHint = tr(
                            AGENT_QUESTION_COMPOSER_PLACEHOLDER_EN,
                            AGENT_QUESTION_COMPOSER_PLACEHOLDER_ZH,
                        )
                        BasicTextField(
                            value = freeformReply,
                            onValueChange = { updated ->
                                voiceController.handleUserDraftChanged(updated)
                                freeformReply = updated
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("question-freeform-input"),
                            singleLine = true,
                            textStyle = style.typography.body.copy(color = colors.inkReading),
                            cursorBrush = SolidColor(colors.slotIonBlue),
                            decorationBox = { inner ->
                                if (freeformReply.isEmpty()) {
                                    Text(
                                        text = freeformHint,
                                        style = style.typography.body,
                                        color = colors.inkMuted,
                                    )
                                }
                                inner()
                            },
                        )
                        val isSendMode = freeformReply.isNotBlank() && !voiceController.isRecording && !voiceController.isStarting
                        Surface(
                            shape = CircleShape,
                            color = if (isSendMode) {
                                colors.monochromeCtaBackground
                            } else if (voiceController.isRecording) {
                                colors.statusError
                            } else {
                                Color.Transparent
                            },
                            shadowElevation = 0.dp,
                            modifier = Modifier
                                .size(40.dp)
                                .testTag("btn-question-send")
                                .clickable(role = Role.Button) {
                                    if (isSendMode) {
                                        val trimmed = freeformReply.trim()
                                        voiceController.stopRecording()
                                        sendAnswer(
                                            answer = InteractionDecision.AnswerQuestion(
                                                selectedOptions = emptyList(),
                                                customWriteIn = trimmed,
                                            ),
                                            sentText = lang.t(
                                                "Sent reply: $trimmed",
                                                "已发送回复：$trimmed",
                                            ),
                                            onSent = { if (freeformReply.trim() == trimmed) freeformReply = "" },
                                        )
                                    } else {
                                        val contextHint = listOf(freeformReply, activeQuestion.questionTitle)
                                            .map { it.trim() }
                                            .filter { it.isNotEmpty() }
                                            .joinToString(" ")
                                            .ifBlank { null }
                                        haptics.sent()
                                        voiceController.toggleRecording(
                                            existingDraft = freeformReply,
                                            appLanguage = lang,
                                            contextTextHint = contextHint,
                                        ) { updated ->
                                            freeformReply = updated
                                        }
                                    }
                                },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = when {
                                        isSendMode -> Icons.Rounded.ArrowUpward
                                        voiceController.isRecording -> Icons.Rounded.Stop
                                        else -> LineGlyphs.Mic
                                    },
                                    contentDescription = when {
                                        isSendMode -> tr("Send reply", "发送回复")
                                        voiceController.isRecording -> tr("Stop voice reply", "停止语音回复")
                                        else -> tr("Voice reply", "语音回复")
                                    },
                                    tint = when {
                                        isSendMode -> colors.monochromeCtaForeground
                                        voiceController.isRecording -> colors.canvasObsidian
                                        else -> colors.inkReading
                                    },
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        val spacing = style.spacing
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState(), reverseScrolling = true)
                .padding(horizontal = spacing.screenHorizontal)
                .padding(top = TopBarPolicy.contentTop().dp, bottom = spacing.s12),
            verticalArrangement = Arrangement.spacedBy(spacing.s12, Alignment.Bottom),
        ) {
            // User `/plan` bubble (asymmetric r20/20/4/20 matching v3 chat user bubble)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Surface(
                    shape = RoundedCornerShape(
                        topStart = style.radii.card,
                        topEnd = style.radii.card,
                        bottomStart = style.radii.card,
                        bottomEnd = style.radii.xs4,
                    ),
                    color = colors.surfaceBubble,
                    shadowElevation = 0.dp,
                ) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = colors.slotIonBlueText)) { append("/plan") }
                            append(" Add an audit log for admin actions")
                        },
                        style = style.typography.body,
                        color = colors.inkReading,
                        modifier = Modifier.padding(horizontal = spacing.s16, vertical = spacing.s12),
                    )
                }
            }

            // Agent prose
            Text(
                text = tr(
                    "Before I draft the plan I need three decisions. Tap to answer — or type your own answer below.",
                    "在起草计划前需要你确认三个问题。点选即可作答，也可以直接在下方输入回答。",
                ),
                style = style.typography.body,
                color = colors.inkBody,
            )

            // Answered Step 1 pill
            if (activeIdx > 0) {
                val prevStep = questions.first()
                val answerText = prevStep.selectedOptions.firstOrNull()
                    ?.let { parseQuestionOptionPresentation(it).title }
                    ?: "Postgres table"
                Surface(
                    onClick = { coordinator.chatStore.setActiveQuestionStepIndex(0) },
                    modifier = Modifier.testTag("question-answered-pill-0"),
                    shape = CircleShape,
                    color = colors.surfaceCard,
                    border = BorderStroke(1.dp, colors.outlineControl),
                    shadowElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = style.metrics.filterPillHeight)
                            .padding(start = spacing.s12, end = spacing.s16),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                    ) {
                        Icon(
                            imageVector = LineGlyphs.Tick,
                            contentDescription = null,
                            tint = colors.statusDone,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "${prevStep.shortTabTitle}: $answerText",
                            style = style.typography.bodyMedium,
                            color = colors.inkReading,
                        )
                    }
                }
            }

            if (submittedBanner != null) {
                Text(
                    text = submittedBanner.orEmpty(),
                    style = style.typography.bodySmall,
                    color = colors.statusDone,
                    modifier = Modifier.testTag("question-submitted-banner"),
                )
            }
        }
    }
}

private fun defaultStructuredQuestionsFallback(): List<StructuredQuestionStepItem> = listOf(
    StructuredQuestionStepItem(
        id = "q-storage",
        stepNumber = 1,
        shortTabTitle = "Storage",
        questionTitle = "Where should audit events be persisted?",
        options = listOf("Postgres table (Recommended)", "Append-only S3 bucket", "Kafka topic"),
        isMultiSelect = false,
        selectedOptions = setOf("Postgres table (Recommended)"),
    ),
    StructuredQuestionStepItem(
        id = "q-actions",
        stepNumber = 2,
        shortTabTitle = "Actions",
        questionTitle = "Which admin actions should be audited?",
        options = listOf(
            "Account freeze / unfreeze",
            "Limit changes",
            "Manual ledger adjustments",
            "Role & permission changes",
        ),
        isMultiSelect = true,
        selectedOptions = setOf(
            "Account freeze / unfreeze",
            "Limit changes",
            "Manual ledger adjustments",
        ),
    ),
    StructuredQuestionStepItem(
        id = "q-retention",
        stepNumber = 3,
        shortTabTitle = "Retention",
        questionTitle = "How long should audit logs be retained?",
        options = listOf("90 days", "1 year", "7 years (compliance)"),
        isMultiSelect = false,
        selectedOptions = setOf("7 years (compliance)"),
    ),
)
