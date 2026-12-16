package dev.antigravity.android.ui.chat

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.WrapText
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.CommandOutputFormatter
import kotlinx.coroutines.delay

internal data class CommandOutputFullScreenPayload(
    val commandLine: String,
    val output: String,
    val exitCode: Int?,
    val durationMs: Int?,
    val cwd: String?,
)

/**
 * Full-screen command output dialog (`v2-ds-turn-expanded` panel ④):
 * - Shows full command + metadata (`cwd · exit N · duration · N lines`) at top.
 * - Renders all output lines with line numbers, scrolled to the bottom on open.
 * - Footer contains only `Wrap` toggle and `Copy output`.
 */
@Composable
internal fun CommandOutputFullScreenDialog(
    payload: CommandOutputFullScreenPayload,
    onDismiss: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val clipboard = LocalClipboardManager.current
    val view = LocalView.current

    val parsed = remember(payload.output) {
        CommandOutputFormatter.computeTail(payload.output)
    }
    val lines = parsed.allLines
    var wrapLines by remember { mutableStateOf(true) }
    var didCopy by remember { mutableStateOf(false) }

    LaunchedEffect(didCopy) {
        if (didCopy) {
            delay(1_400L)
            didCopy = false
        }
    }

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = lines.lastIndex.coerceAtLeast(0),
    )
    val horizontalScrollState = rememberScrollState()
    val lineNumberWidth = remember(lines.size) {
        val digits = maxOf(1, lines.size).toString().length
        maxOf(28, digits * 9 + 8).dp
    }
    val shortCwd = remember(payload.cwd) {
        payload.cwd?.trim()?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }
    val metaLine = remember(payload.durationMs, parsed.totalLineCount, lang) {
        CommandOutputFormatter.formatMetadataLine(
            durationMs = payload.durationMs,
            totalLineCount = parsed.totalLineCount,
            isChinese = lang.isChinese,
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("command-output-fullscreen-dialog"),
            color = colors.surfaceSheetContainer,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                // Header bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = tr("Command output", "命令输出"),
                        style = style.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            onDismiss()
                        },
                        modifier = Modifier.testTag("btn-close-command-output"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = tr("Close command output", "关闭命令输出"),
                            tint = colors.inkReading,
                        )
                    }
                }

                // Command + metadata well
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surfaceCodeBlock,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    shadowElevation = 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 10.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = "$ ${payload.commandLine}",
                            style = style.typography.mono.copy(fontSize = 12.sp, lineHeight = 18.sp),
                            color = colors.inkReading,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (shortCwd != null) {
                                Text(
                                    text = shortCwd,
                                    style = style.typography.bodySmall,
                                    color = colors.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(text = "·", style = style.typography.bodySmall, color = colors.inkMuted)
                            }
                            payload.exitCode?.let { code ->
                                Text(
                                    text = "exit $code",
                                    style = style.typography.mono.copy(
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = if (code == 0) colors.slotEmeraldText else colors.slotCoralText,
                                )
                            }
                            if (metaLine.isNotEmpty()) {
                                if (payload.exitCode != null) {
                                    Text(text = "·", style = style.typography.bodySmall, color = colors.inkMuted)
                                }
                                Text(
                                    text = metaLine,
                                    style = style.typography.bodySmall,
                                    color = colors.inkSecondary,
                                )
                            }
                        }
                    }
                }

                // Output lines with line numbers, opened at the bottom
                if (lines.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tr("No output", "无输出内容"),
                            style = style.typography.bodySmall,
                            color = colors.inkSecondary,
                        )
                    }
                } else {
                    val listModifier = if (wrapLines) {
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .horizontalScroll(horizontalScrollState)
                    }
                    LazyColumn(
                        state = listState,
                        modifier = listModifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        itemsIndexed(lines, key = { idx, _ -> idx }) { idx, line ->
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    style = style.typography.mono.copy(
                                        fontSize = 11.sp,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = colors.inkMuted,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.width(lineNumberWidth),
                                )
                                Text(
                                    text = line.ifEmpty { " " },
                                    style = style.typography.mono.copy(
                                        fontSize = 11.5.sp,
                                        lineHeight = 17.sp,
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = colors.inkBody,
                                    softWrap = wrapLines,
                                )
                            }
                        }
                    }
                }

                // Bottom action bar: Wrap + Copy output only
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (wrapLines) colors.tonalButtonBackground else colors.surfaceCard,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (wrapLines) colors.inkMuted.copy(alpha = 0.45f) else colors.cardBorder,
                        ),
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .height(44.dp)
                            .clip(CircleShape)
                            .clickable {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                wrapLines = !wrapLines
                            }
                            .testTag("btn-command-output-wrap"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WrapText,
                                contentDescription = null,
                                tint = if (wrapLines) colors.inkReading else colors.inkSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = tr("Wrap", "自动换行"),
                                style = style.typography.labelLarge.copy(fontSize = 13.5.sp),
                                color = if (wrapLines) colors.inkReading else colors.inkSecondary,
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = colors.tonalButtonBackground,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(CircleShape)
                            .clickable {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                clipboard.setText(AnnotatedString(payload.output))
                                didCopy = true
                            }
                            .testTag("btn-command-output-copy"),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (didCopy) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                tint = if (didCopy) colors.slotEmeraldText else colors.tonalButtonForeground,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (didCopy) tr("Copied", "已复制") else tr("Copy output", "复制输出"),
                                style = style.typography.labelLarge.copy(fontSize = 13.5.sp),
                                color = if (didCopy) colors.slotEmeraldText else colors.tonalButtonForeground,
                            )
                        }
                    }
                }
            }
        }
    }
}
