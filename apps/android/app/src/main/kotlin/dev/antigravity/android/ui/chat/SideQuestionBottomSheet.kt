package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonMarkdownContentView
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Board 063 — `/btw` Read-Only Side Question Modal Sheet:
 * - Cyan 40×40dp leading icon box + `"Side question"` + 11dp ring spinner `"Read-only · main run continues"`
 * - Asymmetric r20/20/4/20 user bubble & borderless v2 Markdown assistant answers
 * - 36dp `"↑ Insert into main conversation"` pill + circular Copy button
 * - 56dp r28 capsule input bar (honestly capability-gated when live Desktop lacks `/btw` RPC)
 */
@Composable
fun SideQuestionBottomSheet(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val clipboard = LocalClipboardManager.current
    val orchState by coordinator.orchestrationStore.state.collectAsStateWithLifecycle()
    val chatState by coordinator.chatState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val activeCascadeId = chatState.activeCascadeId.ifBlank { "cas-rate-limiter" }
    LaunchedEffect(activeCascadeId) {
        coordinator.orchestrationStore.openSideQuestion(activeCascadeId)
    }

    var draft by remember { mutableStateOf("") }
    var copiedMessageId by remember { mutableStateOf<String?>(null) }
    val thread = orchState.sideQuestionThread
    val isLiveDesktopUnsupported = !coordinator.isVerificationMode
    val lastAssistantIdx = remember(thread.messages) { thread.messages.indexOfLast { !it.isUser } }

    LaunchedEffect(copiedMessageId) {
        if (copiedMessageId != null) {
            delay(1_500L)
            copiedMessageId = null
        }
    }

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
        containerColor = colors.surfaceSheetContainer,
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .imePadding()
                .testTag("sheet-side-question"),
        ) {
            // Board 063 Header: Cyan 40×40dp box + title + 11dp spinner subtitle + Close
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PocketIonLeadingIconBox(
                    icon = Icons.Rounded.Forum,
                    slot = PocketIonAccentSlot.CYAN,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = tr("Side question", "旁路提问"),
                        style = style.typography.titleMedium.copy(fontSize = 16.sp),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PocketIonBrandRingSpinner(size = 11.dp)
                        Text(
                            text = tr("Read-only · main run continues", "只读 · 主任务继续运行"),
                            style = style.typography.bodySmall,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = tr("Close", "关闭"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = colors.subtleDivider)

            // Message Thread Body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 220.dp, max = 420.dp)
                    .verticalScroll(sideScrollState)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (isLiveDesktopUnsupported) {
                    Surface(
                        shape = RoundedCornerShape(style.radii.card),
                        color = colors.surfaceElevated,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        shadowElevation = 0.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = PocketIonAccentSlot.CYAN.fillColor(colors),
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = tr(
                                    "/btw side questions are not yet exposed by Antigravity Desktop. This thread stays read-only until host support is available.",
                                    "Antigravity 桌面端暂未开放 /btw 旁路提问接口。在主机端支持前，此会话保持只读预览。",
                                ),
                                style = style.typography.secondary,
                                color = colors.inkSecondary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                if (thread.messages.isEmpty()) {
                    Text(
                        text = tr(
                            "Ask a quick /btw question to inspect code or clarify edge cases without interrupting the active agent run.",
                            "快速发起 /btw 旁路提问，在不中断当前智能体运行的情况下查看代码或确认细节。",
                        ),
                        style = style.typography.secondary,
                        color = colors.inkSecondary,
                    )
                } else {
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
                                    border = BorderStroke(1.dp, colors.cardBorder),
                                    shadowElevation = 0.dp,
                                    modifier = Modifier.widthIn(max = 300.dp),
                                ) {
                                    Text(
                                        text = msg.text,
                                        style = style.typography.body.copy(fontSize = 14.5.sp),
                                        color = colors.inkReading,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    )
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                PocketIonMarkdownContentView(
                                    markdown = msg.text,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                val isLatestAssistant = idx == lastAssistantIdx
                                val isCopied = copiedMessageId == msg.id
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = colors.surfaceWell,
                                        border = BorderStroke(1.dp, colors.cardBorder),
                                        shadowElevation = 0.dp,
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 36.dp)
                                            .then(
                                                if (isLatestAssistant) {
                                                    Modifier.testTag("btn-insert-btw-into-main")
                                                } else {
                                                    Modifier
                                                },
                                            )
                                            .clickable(role = Role.Button) {
                                                val snippet = coordinator.orchestrationStore.insertSideQuestionIntoMain()
                                                    ?.takeIf { it.isNotBlank() }
                                                    ?: msg.text
                                                coordinator.chatStore.setDraftInputText(snippet)
                                                onDismiss()
                                            },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ArrowUpward,
                                                contentDescription = null,
                                                tint = colors.inkReading,
                                                modifier = Modifier.size(15.dp),
                                            )
                                            Text(
                                                text = tr("Insert into main conversation", "插入主对话"),
                                                style = style.typography.labelMedium,
                                                color = colors.inkReading,
                                            )
                                        }
                                    }

                                    Surface(
                                        shape = CircleShape,
                                        color = colors.surfaceWell,
                                        border = BorderStroke(1.dp, colors.cardBorder),
                                        shadowElevation = 0.dp,
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clickable(role = Role.Button) {
                                                clipboard.setText(AnnotatedString(msg.text))
                                                copiedMessageId = msg.id
                                            },
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = if (isCopied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                                contentDescription = tr("Copy answer", "复制回答"),
                                                tint = if (isCopied) colors.statusDone else colors.inkSecondary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Board 063: 56dp r28 capsule composer pill
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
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
                    BasicTextField(
                        value = draft,
                        onValueChange = { if (!isLiveDesktopUnsupported) draft = it },
                        enabled = !isLiveDesktopUnsupported,
                        maxLines = 3,
                        textStyle = style.typography.body.copy(
                            fontSize = 14.5.sp,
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
                                        tr("Unavailable on current host", "当前主机暂不支持")
                                    } else {
                                        tr("Ask a side question…", "输入旁路问题…")
                                    },
                                    style = style.typography.body.copy(fontSize = 14.5.sp),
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
                        color = if (canSend) colors.monochromeCtaBackground else colors.surfaceWell,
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
