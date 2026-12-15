package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.StructuredQuestionStepItem
import kotlinx.coroutines.launch

/**
 * Native Material 3 multi-step `/plan interview` screen styled with PocketIon v2 design tokens
 * (Board 062 alignment: Violet question lead, r16 option cards, Ion Blue filled radio/checkboxes,
 * monochrome Primary CTA, and 56dp r28 freeform composer pill).
 */
@Composable
fun StructuredQuestionScreen(
    coordinator: AntigravityCoreCoordinator,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val chatState by coordinator.chatState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val questions = chatState.structuredQuestions.ifEmpty { defaultStructuredQuestionsFallback() }
    val activeIdx = chatState.activeQuestionStepIndex.coerceIn(0, questions.lastIndex)
    val activeQuestion = questions[activeIdx]
    val isLastStep = activeIdx >= questions.lastIndex

    var freeformReply by remember { mutableStateOf("") }
    var submittedBanner by remember { mutableStateOf<String?>(null) }
    val voiceController = rememberVoiceDictationController()

    val ionBlue = PocketIonAccentSlot.ION_BLUE.fillColor(colors)
    val emeraldFill = PocketIonAccentSlot.EMERALD.fillColor(colors)
    val emeraldText = PocketIonAccentSlot.EMERALD.textColor(colors)

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian),
        containerColor = colors.canvasObsidian,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AntigravityBackButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("btn-question-back"),
                )

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = tr("Audit log for admin actions", "管理员操作审计日志"),
                        style = style.typography.titleMedium.copy(fontSize = 18.sp),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = tr("ledger-svc · /plan interview", "ledger-svc · /plan 需求访谈"),
                        style = style.typography.bodySmall,
                        color = colors.inkSecondary,
                        maxLines = 1,
                    )
                }

                IconButton(
                    onClick = {},
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = tr("More", "更多"),
                        tint = colors.inkReading,
                    )
                }
            }
        },
        bottomBar = {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                shape = RoundedCornerShape(28.dp),
                color = colors.surfaceElevated,
                border = BorderStroke(1.dp, colors.cardBorder),
                shadowElevation = 0.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp)
                        .padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val freeformHint = tr("Or reply in your own words…", "或直接用自己的话回复…")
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
                        cursorBrush = SolidColor(colors.inkReading),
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
                            colors.surfaceWell
                        },
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .size(40.dp)
                            .clickable(role = Role.Button) {
                                if (isSendMode) {
                                    voiceController.stopRecording()
                                    submittedBanner = lang.t(
                                        "Sent reply: $freeformReply",
                                        "已发送回复：$freeformReply",
                                    )
                                    freeformReply = ""
                                } else {
                                    val contextHint = listOf(freeformReply, activeQuestion.questionTitle)
                                        .map { it.trim() }
                                        .filter { it.isNotEmpty() }
                                        .joinToString(" ")
                                        .ifBlank { null }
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
                                    else -> Icons.Rounded.Mic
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
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // User `/plan` bubble (asymmetric r20/20/4/20 matching v2 chat user bubble)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Surface(
                    shape = RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 20.dp,
                        bottomStart = 20.dp,
                        bottomEnd = 4.dp,
                    ),
                    color = colors.surfaceBubble,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    shadowElevation = 0.dp,
                ) {
                    Text(
                        text = "/plan Add an audit log for admin actions",
                        style = style.typography.body.copy(fontSize = 15.sp),
                        color = colors.inkReading,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                    )
                }
            }

            // Agent attribution & prompt
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Gemini 4 Neon",
                    style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = colors.inkSecondary,
                )
                Text(
                    text = tr(
                        "Before I draft the plan I need three decisions. Tap to answer — you can also reply in your own words.",
                        "在起草计划前需要你确认三个问题。点选即可作答，也可以直接输入自定义回复。",
                    ),
                    style = style.typography.body,
                    color = colors.inkReading,
                )
            }

            // Answered Step 1 pill
            if (activeIdx > 0) {
                val prevStep = questions.first()
                val answerText = prevStep.selectedOptions.firstOrNull() ?: "Postgres table"
                Surface(
                    onClick = { coordinator.chatStore.setActiveQuestionStepIndex(0) },
                    modifier = Modifier.testTag("question-answered-pill-0"),
                    shape = CircleShape,
                    color = colors.surfaceElevated,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    shadowElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = colors.statusDone,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "${prevStep.shortTabTitle}: $answerText",
                            style = style.typography.secondary,
                            color = colors.inkReading,
                        )
                    }
                }
            }

            // Main Question Card (Board 062 DS styling)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("structured-question-card"),
                shape = RoundedCornerShape(style.radii.drawer),
                color = colors.surfaceSheetContainer,
                border = BorderStroke(1.dp, colors.cardBorder),
                shadowElevation = 0.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PocketIonLeadingIconBox(
                            icon = Icons.Rounded.HelpOutline,
                            slot = PocketIonAccentSlot.VIOLET,
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = tr(
                                    "Question ${activeIdx + 1} of ${questions.size}",
                                    "第 ${activeIdx + 1} / ${questions.size} 题",
                                ),
                                style = style.typography.titleSmall,
                                color = colors.inkReading,
                            )
                            Text(
                                text = if (activeQuestion.isMultiSelect) {
                                    tr("Select all that apply", "可多选")
                                } else {
                                    tr("Choose one", "单选")
                                },
                                style = style.typography.bodySmall,
                                color = colors.inkSecondary,
                            )
                        }
                    }

                    // Segmented progress bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        questions.indices.forEach { stepIdx ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (stepIdx <= activeIdx) ionBlue else colors.ringTrack,
                                    ),
                            )
                        }
                    }

                    // Question Title
                    Text(
                        text = activeQuestion.questionTitle,
                        style = style.typography.headline.copy(
                            fontSize = 19.sp,
                            lineHeight = 25.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = colors.inkReading,
                    )

                    // Options list (r16 cards matching Board 062)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        activeQuestion.options.forEachIndexed { optIdx, option ->
                            val isSelected = option in activeQuestion.selectedOptions
                            val parsed = remember(option) { parseQuestionOptionPresentation(option) }
                            Surface(
                                onClick = {
                                    coordinator.chatStore.toggleQuestionOption(option = option, stepIndex = activeIdx)
                                },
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
                                    .testTag("question-option-$optIdx"),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    if (activeQuestion.isMultiSelect) {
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

                    // Bottom Card Footer: Back | Monochrome Primary Next/Submit
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PocketIonTextActionButton(
                            text = tr("Back", "上一步"),
                            onClick = {
                                if (activeIdx > 0) {
                                    coordinator.chatStore.setActiveQuestionStepIndex(activeIdx - 1)
                                } else {
                                    onBack()
                                }
                            },
                            modifier = Modifier.testTag("btn-question-prev"),
                        )

                        Spacer(modifier = Modifier.weight(1f))

                        val count = activeQuestion.selectedOptions.size
                        PocketIonPrimaryButton(
                            text = if (isLastStep) {
                                tr("Submit", "提交")
                            } else if (activeQuestion.isMultiSelect && count > 0) {
                                tr("Next · $count selected", "下一步 · 已选 $count 项")
                            } else {
                                tr("Next", "下一步")
                            },
                            onClick = {
                                if (!isLastStep) {
                                    coordinator.chatStore.setActiveQuestionStepIndex(activeIdx + 1)
                                } else {
                                    val waiting = chatState.activePendingWaitingStep
                                    val combinedOptions = questions.flatMap { q ->
                                        q.options.filter { it in q.selectedOptions }.ifEmpty { q.selectedOptions.sorted() }
                                    }
                                    val combinedWriteIn = questions
                                        .map { it.customWriteIn.trim() }
                                        .filter { it.isNotEmpty() }
                                        .joinToString("; ")
                                        .takeIf { it.isNotEmpty() }
                                    scope.launch {
                                        if (!coordinator.isVerificationMode && waiting != null) {
                                            runCatching {
                                                coordinator.resolveWaitingInteraction(
                                                    cascadeId = chatState.activeCascadeId,
                                                    stepIndex = waiting.stepIndex,
                                                    decision = InteractionDecision.AnswerQuestion(
                                                        selectedOptions = combinedOptions,
                                                        customWriteIn = combinedWriteIn,
                                                    ),
                                                    stepOverride = waiting,
                                                )
                                            }
                                        }
                                        submittedBanner = lang.t(
                                            "Decisions submitted to Gemini 4 Neon",
                                            "已将选择提交给 Gemini 4 Neon",
                                        )
                                    }
                                    onBack()
                                }
                            },
                            size = PocketIonButtonSize.REGULAR_48,
                            modifier = Modifier.testTag("btn-question-next"),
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
