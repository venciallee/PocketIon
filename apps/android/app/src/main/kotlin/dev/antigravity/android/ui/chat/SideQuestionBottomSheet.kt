package dev.antigravity.android.ui.chat

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.components.PocketIonMarkdownContentView
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.review.rememberConversationComputerName
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.launch

/**
 * PocketIon UE v3 Simple — `/btw` Side Question Modal Sheet (`v2-and-side-question.png`):
 * A plain, single-focus sheet:
 * - Header: `"Side question"` (20sp) + close `✕` button (no badge, spinner subtitle, or divider).
 * - Asymmetric user bubble + borderless Markdown answer.
 * - One focused action pill under the latest answer: `↑ Add to chat` (`加入对话`).
 * - Single 56dp tonal capsule input bar (`"Ask without stopping the agent"`).
 */
@Composable
fun SideQuestionBottomSheet(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val orchState by coordinator.orchestrationStore.state.collectAsStateWithLifecycle()
    val chatState by coordinator.chatState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val activeCascadeId = chatState.activeCascadeId.ifBlank { "cas-rate-limiter" }
    LaunchedEffect(activeCascadeId) {
        coordinator.orchestrationStore.openSideQuestion(activeCascadeId)
    }

    val lang = LocalAppLanguage.current
    val computerName = rememberConversationComputerName(coordinator, activeCascadeId)
    var draft by remember { mutableStateOf("") }
    val thread = orchState.sideQuestionThread
    val isLiveDesktopUnsupported = !coordinator.isVerificationMode
    val lastAssistantIdx = remember(thread.messages) { thread.messages.indexOfLast { !it.isUser } }

    val sideScrollState = rememberScrollState()
    LaunchedEffect(thread.messages.size) {
        if (thread.messages.isNotEmpty()) {
            withFrameNanos { }
            sideScrollState.animateScrollTo(sideScrollState.maxValue)
        }
    }

    fun sendCurrentDraft() {
        if (isLiveDesktopUnsupported) return
        val text = draft.trim()
        if (text.isEmpty()) return
        draft = ""
        scope.launch {
            val client = coordinator.connectionStore.activeClient()
            coordinator.orchestrationStore.sendSideQuestion(
                client = client,
                prompt = text,
                cascadeId = activeCascadeId,
            )
        }
    }

    AntigravityMaterialSheetContainer(
        onDismiss = onDismiss,
        scrimTestTag = "side-question-sheet-scrim",
        showBorder = false,
        containerColor = colors.surfaceSheetContainer,
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .testTag("sheet-side-question"),
        ) {
            // Plain header: title (20sp) + close button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = tr("Side question", "旁路提问"),
                    style = style.typography.titleLarge.copy(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Normal,
                    ),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = UeWords.close(lang),
                        tint = colors.inkReading,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            // Message thread body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 380.dp)
                    .verticalScroll(sideScrollState)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (thread.messages.isEmpty()) {
                    Text(
                        text = if (isLiveDesktopUnsupported) {
                            ComputerWords.fill(
                                tr("Side questions aren’t available on {name} yet.", "{name} 暂不支持旁路提问。"),
                                computerName,
                                lang,
                            )
                        } else {
                            tr(
                                "Ask a quick question without stopping the agent.",
                                "不中断当前任务，随时提出旁路问题。",
                            )
                        },
                        style = style.typography.secondary,
                        color = colors.inkSecondary,
                    )
                } else {
                    if (isLiveDesktopUnsupported) {
                        Text(
                            text = tr(
                                "Read-only preview · not available on this computer yet",
                                "只读预览 · 这台电脑暂不支持",
                            ),
                            style = style.typography.bodySmall,
                            color = colors.inkMuted,
                        )
                    }
                    thread.messages.forEachIndexed { idx, msg ->
                        if (msg.isUser) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(
                                        topStart = 20.dp,
                                        topEnd = 20.dp,
                                        bottomStart = 20.dp,
                                        bottomEnd = 4.dp,
                                    ),
                                    color = colors.surfaceBubble,
                                    shadowElevation = 0.dp,
                                ) {
                                    Text(
                                        text = msg.text,
                                        style = style.typography.bodyLarge,
                                        color = colors.inkReading,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    )
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                PocketIonMarkdownContentView(
                                    markdown = msg.text,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                if (idx == lastAssistantIdx) {
                                    Surface(
                                        shape = CircleShape,
                                        color = colors.tonalButtonBackground,
                                        shadowElevation = 0.dp,
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 36.dp)
                                            .testTag("btn-insert-btw-into-main")
                                            .clickable(role = Role.Button) {
                                                val snippet = coordinator.orchestrationStore.insertSideQuestionIntoMain()
                                                    ?.takeIf { it.isNotBlank() }
                                                    ?: msg.text
                                                coordinator.chatStore.setDraftInputText(snippet)
                                                onDismiss()
                                            },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ArrowUpward,
                                                contentDescription = null,
                                                tint = colors.inkReading,
                                                modifier = Modifier.size(15.dp),
                                            )
                                            Text(
                                                text = tr("Add to conversation", "添加到对话"),
                                                style = style.typography.labelLarge.copy(
                                                    fontSize = 13.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = colors.inkReading,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 56dp tonal capsule input bar
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                shape = RoundedCornerShape(28.dp),
                color = colors.tonalButtonBackground,
                shadowElevation = 0.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp)
                        .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BasicTextField(
                        value = draft,
                        onValueChange = { if (!isLiveDesktopUnsupported) draft = it },
                        enabled = !isLiveDesktopUnsupported,
                        maxLines = 6,
                        textStyle = style.typography.bodyLarge.copy(
                            color = colors.inkReading,
                        ),
                        cursorBrush = SolidColor(colors.inkReading),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { sendCurrentDraft() }),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("input-side-question"),
                        decorationBox = { inner ->
                            if (draft.isEmpty()) {
                                Text(
                                    text = if (isLiveDesktopUnsupported) {
                                        tr("Unavailable on this computer", "这台电脑暂不支持")
                                    } else {
                                        tr("Ask without stopping the agent", "不中断当前任务直接提问")
                                    },
                                    style = style.typography.bodyLarge,
                                    color = colors.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            inner()
                        },
                    )

                    val canSend = !isLiveDesktopUnsupported && draft.isNotBlank()
                    Surface(
                        shape = CircleShape,
                        color = if (canSend) colors.monochromeCtaBackground else Color.Transparent,
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("btn-send-side-question")
                            .clickable(enabled = canSend, role = Role.Button) { sendCurrentDraft() },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowUpward,
                                contentDescription = tr("Send side question", "发送旁路问题"),
                                tint = if (canSend) colors.monochromeCtaForeground else colors.inkMuted,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
