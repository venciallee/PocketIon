package dev.antigravity.android.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.LocalPocketIonToast
import dev.antigravity.android.core.ui.components.PocketIonFrameButton
import dev.antigravity.android.core.ui.components.PocketIonFrameCopyButton
import dev.antigravity.android.core.ui.components.PocketIonFullScreenFrame
import dev.antigravity.android.core.ui.components.shareText
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.TopBarPolicy
import dev.antigravity.shared.model.UeWords

/** Full-screen presentation payload for reading, scrolling, and partially selecting a chat message. */
data class MessageTextSelectionPresentation(
    val text: String,
    val allowsQuote: Boolean,
)

/** Opens the full-screen scrollable message text selection overlay from any chat message cell. */
val LocalOpenMessageTextSelection = staticCompositionLocalOf<((MessageTextSelectionPresentation) -> Unit)?> { null }

/**
 * Full-screen scrollable text selection overlay for any chat message (assistant reply, user prompt,
 * or side-question message).
 *
 * Uses a read-only [BasicTextField] inside a vertically scrolling container so the complete message
 * is visible without truncation, scrolls smoothly, and provides native Android selection handles plus
 * a custom floating selection bar with Quote (when [onQuote] is provided), Copy, and Select All.
 */
@Composable
fun MessageTextSelectionOverlay(
    presentation: MessageTextSelectionPresentation,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onQuote: ((String) -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val context = LocalContext.current
    val toast = LocalPocketIonToast.current
    val haptics = rememberAntigravityHaptics()
    val hostView = LocalView.current

    val fullText = presentation.text
    var fieldValue by remember(fullText) {
        mutableStateOf(TextFieldValue(text = fullText, selection = TextRange.Zero))
    }
    val selectedExcerpt = remember(fullText, fieldValue.selection) {
        extractSelectedMessageExcerpt(fullText, fieldValue.selection)
    }
    val activeText = selectedExcerpt ?: fullText
    val quoteWord = UeWords.quote(lang)
    val selectTextTitle = UeWords.selectText(lang)

    fun copyActiveText() {
        val mgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        mgr?.setPrimaryClip(ClipData.newPlainText(selectTextTitle, activeText))
    }

    fun shareActiveText() = toast.attempt(whatEn = "share this text", whatZh = "分享这段文本") {
        shareText(context, activeText, chooserTitle = selectTextTitle, subject = selectTextTitle)
    }

    fun commitQuote() {
        val quoteHandler = onQuote ?: return
        val passage = activeText.trim()
        if (passage.isNotEmpty()) {
            haptics.changed()
            quoteHandler(passage)
        }
        onDismiss()
    }

    val latestCommitQuote by rememberUpdatedState(::commitQuote)
    val fallbackToolbar = LocalTextToolbar.current
    val selectionToolbar = remember(hostView, quoteWord, onQuote != null, fallbackToolbar) {
        MessageSelectionTextToolbar(
            view = hostView,
            quoteLabel = if (onQuote != null) quoteWord else null,
            fallback = fallbackToolbar,
            onQuoteAction = { latestCommitQuote() },
        )
    }
    DisposableEffect(selectionToolbar) {
        onDispose { selectionToolbar.hide() }
    }

    val scrollState = rememberScrollState()

    PocketIonFullScreenFrame(
        title = selectTextTitle,
        onClose = onDismiss,
        closeTag = "btn-message-select-close",
        containerTag = "sheet-message-text-selection",
        onShare = ::shareActiveText,
        shareTag = "btn-message-select-share",
        pullDownFromContent = false,
        modifier = modifier,
        bottomBar = {
            if (onQuote != null) {
                PocketIonFrameButton(
                    icon = Icons.Rounded.FormatQuote,
                    label = quoteWord,
                    onClick = ::commitQuote,
                    modifier = Modifier.testTag("btn-message-select-quote"),
                )
            }
            PocketIonFrameCopyButton(
                onCopy = ::copyActiveText,
                modifier = Modifier.testTag("btn-message-select-copy"),
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(scrollState)
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    top = TopBarPolicy.contentTop().dp,
                    bottom = 20.dp,
                )
                .testTag("message-text-selection-scroll"),
        ) {
            CompositionLocalProvider(LocalTextToolbar provides selectionToolbar) {
                BasicTextField(
                    value = fieldValue,
                    onValueChange = { updated ->
                        // Read-only selection field: preserve the message text verbatim while tracking handles.
                        val clampedStart = updated.selection.start.coerceIn(0, fullText.length)
                        val clampedEnd = updated.selection.end.coerceIn(0, fullText.length)
                        fieldValue = TextFieldValue(
                            text = fullText,
                            selection = TextRange(clampedStart, clampedEnd),
                        )
                    },
                    readOnly = true,
                    textStyle = style.typography.bodyLarge.copy(color = colors.inkReading),
                    cursorBrush = SolidColor(colors.slotIonBlue),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("field-message-text-selection"),
                )
            }
        }
    }
}

internal fun extractSelectedMessageExcerpt(source: String, selection: TextRange): String? {
    if (selection.collapsed || source.isEmpty()) return null
    val start = selection.min.coerceIn(0, source.length)
    val end = selection.max.coerceIn(start, source.length)
    if (end <= start) return null
    return source.substring(start, end).trim().takeIf { it.isNotEmpty() }
}

private class MessageSelectionTextToolbar(
    private val view: android.view.View,
    private val quoteLabel: String?,
    private val fallback: TextToolbar,
    private val onQuoteAction: () -> Unit,
) : TextToolbar {
    private var actionMode: ActionMode? = null
    override var status: TextToolbarStatus = TextToolbarStatus.Hidden
        private set

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) {
        val callback = object : ActionMode.Callback2() {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                var order = 0
                if (onCopyRequested != null) {
                    menu.add(Menu.NONE, MENU_COPY, order++, android.R.string.copy)
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                }
                if (quoteLabel != null) {
                    menu.add(Menu.NONE, MENU_QUOTE, order++, quoteLabel)
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                }
                if (onSelectAllRequested != null) {
                    menu.add(Menu.NONE, MENU_SELECT_ALL, order, android.R.string.selectAll)
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                }
                return true
            }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = false

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                return when (item.itemId) {
                    MENU_COPY -> {
                        onCopyRequested?.invoke()
                        mode.finish()
                        true
                    }
                    MENU_QUOTE -> {
                        mode.finish()
                        onQuoteAction()
                        true
                    }
                    MENU_SELECT_ALL -> {
                        onSelectAllRequested?.invoke()
                        true
                    }
                    else -> false
                }
            }

            override fun onDestroyActionMode(mode: ActionMode) {
                actionMode = null
                status = TextToolbarStatus.Hidden
            }

            override fun onGetContentRect(mode: ActionMode, view: android.view.View, outRect: android.graphics.Rect) {
                outRect.set(
                    rect.left.toInt(),
                    rect.top.toInt(),
                    rect.right.toInt(),
                    rect.bottom.toInt(),
                )
            }
        }
        actionMode?.finish()
        val started = runCatching { view.startActionMode(callback, ActionMode.TYPE_FLOATING) }.getOrNull()
        if (started != null) {
            actionMode = started
            status = TextToolbarStatus.Shown
        } else {
            fallback.showMenu(rect, onCopyRequested, onPasteRequested, onCutRequested, onSelectAllRequested)
            status = fallback.status
        }
    }

    override fun hide() {
        actionMode?.finish()
        actionMode = null
        fallback.hide()
        status = TextToolbarStatus.Hidden
    }

    private companion object {
        const val MENU_COPY = 1001
        const val MENU_QUOTE = 1002
        const val MENU_SELECT_ALL = 1003
    }
}
