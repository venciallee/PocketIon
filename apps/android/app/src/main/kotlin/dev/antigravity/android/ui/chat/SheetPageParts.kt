package dev.antigravity.android.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.ConversationPlace
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.model.UeSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What was copied last, for as long as its button or its row says so. */
@Stable
internal class CopiedMark(private val scope: CoroutineScope, private val clipboard: ClipboardManager) {
    var key by mutableStateOf<String?>(null)
        private set
    private var running: Job? = null

    fun copy(key: String, text: String) {
        clipboard.setText(AnnotatedString(text))
        this.key = key
        running?.cancel()
        running = scope.launch {
            delay(UeSpec.Toast.PLAIN)
            this@CopiedMark.key = null
        }
    }
}

@Composable
internal fun rememberCopiedMark(): CopiedMark {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    return remember(scope, clipboard) { CopiedMark(scope, clipboard) }
}

/** On top of a page inside a sheet: the whole name, and under it how it stands. The header above has only room for one line. */
@Composable
internal fun SheetPageHeading(title: String, line: @Composable () -> Unit) {
    val style = LocalPocketIonStyle.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = style.spacing.s16)
            .semantics(mergeDescendants = true) {},
    ) {
        Text(text = title, style = style.typography.titleMedium, color = style.colors.inkReading)
        line()
    }
}

/** Words in a box of their own: a question, an assignment. */
@Composable
internal fun SheetWords(text: String, color: Color = LocalPocketIonStyle.current.colors.inkReading) {
    val style = LocalPocketIonStyle.current
    Text(
        text = text,
        style = style.typography.bodyMedium,
        color = color,
        modifier = Modifier.fillMaxWidth().padding(style.spacing.s16),
    )
}

/** A plain fact: what it is, and its value at the right. Read as one. */
@Composable
internal fun SheetFactRow(title: String, value: String) {
    PocketIonListRow(title = title, trailingValue = value, modifier = Modifier.semantics(mergeDescendants = true) {})
}

/** A folder: the whole path over as many lines as it needs, read aloud without the places where it may break. */
@Composable
internal fun SheetFolderRow(title: String, path: String) {
    val style = LocalPocketIonStyle.current
    PocketIonListRow(
        title = title,
        subtitleContent = {
            Text(
                text = ConversationPlace.breakable(path),
                style = style.typography.mono12,
                color = style.colors.inkSecondary,
            )
        },
        modifier = Modifier.clearAndSetSemantics { contentDescription = "$title, $path" },
    )
}

/**
 * What a list shows of a text, one block after the other. A selection can't go from one block to the next, and thousands of
 * lines in one would make the sheet stutter.
 */
internal fun blocksOfLines(text: String): List<String> =
    RunCommandPayload.splitOutputLines(text).chunked(LINES_PER_BLOCK).map { it.joinToString("\n") }

private const val LINES_PER_BLOCK = 200

/** A command or its output in a box, with Copy at the right of its title. */
internal fun SheetListScope.codeBlock(
    title: String,
    text: String,
    copied: CopiedMark,
    copyTag: String,
    /** Colours the words of a shell command. */
    isCommand: Boolean = false,
    /** There is nothing yet, and nothing to copy. */
    isPlaceholder: Boolean = false,
) {
    val blocks = blocksOfLines(text).ifEmpty { listOf(text) }
    section(
        title = title,
        key = copyTag,
        isOneText = true,
        isCode = true,
        trailing = if (isPlaceholder) {
            null
        } else {
            { SheetCopyButton(what = title, isCopied = copied.key == copyTag, tag = copyTag) { copied.copy(copyTag, text) } }
        },
    ) {
        items(blocks.withIndex().toList(), key = { it.index }) { (index, block) ->
            SheetCode(block, isCommand, isPlaceholder, isFirst = index == 0, isLast = index == blocks.lastIndex)
        }
    }
}

/** As small as it is drawn, so that the title keeps its height. A touch still has 48. */
@Composable
internal fun SheetCopyButton(what: String, isCopied: Boolean, tag: String, onCopy: () -> Unit) {
    val style = LocalPocketIonStyle.current
    val copiedWord = tr("Copied", "已复制")
    val label = tr("Copy $what", "复制$what")
    Icon(
        imageVector = if (isCopied) LineGlyphs.Tick else LineGlyphs.Copy,
        contentDescription = label,
        tint = style.colors.inkSecondary,
        modifier = Modifier
            .testTag(tag)
            .semantics {
                if (isCopied) {
                    stateDescription = copiedWord
                    liveRegion = LiveRegionMode.Polite
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = style.metrics.minTouchTarget / 2),
                role = Role.Button,
                onClick = onCopy,
            )
            .size(style.iconSizes.toolbar),
    )
}

@Composable
private fun SheetCode(text: String, isCommand: Boolean, isPlaceholder: Boolean, isFirst: Boolean, isLast: Boolean) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    val colors = style.colors
    val shown = if (isCommand) {
        remember(text, colors) {
            highlightShellCommand(
                command = text,
                cmdColor = colors.syntaxFunction,
                strColor = colors.syntaxString,
                kwColor = colors.syntaxKeyword,
                flagColor = colors.syntaxProperty,
            )
        }
    } else {
        AnnotatedString(text)
    }
    SelectionContainer {
        Text(
            text = shown,
            style = style.typography.mono14,
            color = if (isPlaceholder) colors.inkSecondary else colors.inkReading,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s16)
                .padding(top = if (isFirst) spacing.s16 else 0.dp, bottom = if (isLast) spacing.s16 else 0.dp),
        )
    }
}

private val SHELL_CMD_REGEX = Regex("""(?m)(?:^|&&\s*|\|\|\s*|\|\s*|;\s*)([./A-Za-z0-9_-]+)""")
private val SHELL_KW_REGEX = Regex("""\b(for|in|do|done|if|then|else|fi|export|local|return)\b|&&|\|\||\|""")
private val SHELL_FLAG_REGEX = Regex("""(?<=\s)(--?[A-Za-z0-9_-]+)""")
private val SHELL_STR_REGEX = Regex(""""(?:\\.|[^"\\])*"|'[^']*'""")

private fun highlightShellCommand(
    command: String,
    cmdColor: Color,
    strColor: Color,
    kwColor: Color,
    flagColor: Color,
): AnnotatedString {
    return buildAnnotatedString {
        append(command)
        val specs = listOf(
            SHELL_CMD_REGEX to cmdColor,
            SHELL_KW_REGEX to kwColor,
            SHELL_FLAG_REGEX to flagColor,
            SHELL_STR_REGEX to strColor,
        )
        for ((regex, color) in specs) {
            for (match in regex.findAll(command)) {
                val range = (if (match.groups.size > 1) match.groups[1]?.range else null) ?: match.range
                if (!range.isEmpty()) {
                    addStyle(SpanStyle(color = color), range.first, range.last + 1)
                }
            }
        }
    }
}
