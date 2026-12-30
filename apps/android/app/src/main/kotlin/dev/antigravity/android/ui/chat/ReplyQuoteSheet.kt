package dev.antigravity.android.ui.chat

import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.SheetContentState
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.UeWords

/**
 * Native passage-selection sheet for quoting any part (or all) of an assistant reply.
 *
 * Uses a read-only [BasicTextField] so Android provides native selection handles and live
 * [TextFieldValue.selection] without putting per-row selection overhead into the chat LazyColumn.
 * A scoped [TextToolbar] injects a native "Quote" action directly into the floating selection bar
 * alongside Copy, backed by a single pinned CTA at the bottom of the sheet.
 */
@Composable
internal fun ReplyQuoteSheet(
    replyText: String,
    onQuote: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val haptics = rememberAntigravityHaptics()
    val hostView = LocalView.current

    var fieldValue by remember(replyText) {
        mutableStateOf(TextFieldValue(text = replyText, selection = TextRange.Zero))
    }

    val selectedExcerpt = remember(replyText, fieldValue.selection) {
        extractSelectedExcerpt(replyText, fieldValue.selection)
    }
    val hasSelection = selectedExcerpt != null
    val quoteWord = UeWords.quote(lang)

    fun commitQuote() {
        val passage = selectedExcerpt ?: replyText.trim()
        if (passage.isEmpty()) {
            onDismiss()
            return
        }
        haptics.changed()
        onQuote(passage)
    }

    val latestCommitQuote by rememberUpdatedState(::commitQuote)
    val fallbackToolbar = LocalTextToolbar.current
    val quoteToolbar = remember(hostView, quoteWord, fallbackToolbar) {
        ReplyQuoteTextToolbar(
            view = hostView,
            quoteLabel = quoteWord,
            fallback = fallbackToolbar,
            onQuoteAction = { latestCommitQuote() },
        )
    }
    DisposableEffect(quoteToolbar) {
        onDispose { quoteToolbar.hide() }
    }

    PocketIonModalSheet(
        kind = SheetKind.List,
        header = SheetHeader.Title(quoteWord),
        onDismiss = onDismiss,
        modifier = modifier.testTag("sheet-reply-quote"),
        state = SheetContentState.Content,
        pinned = {
            PocketIonPrimaryButton(
                text = if (hasSelection) UeWords.quoteSelection(lang) else UeWords.quoteAll(lang),
                onClick = ::commitQuote,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("btn-confirm-reply-quote"),
            )
        },
    ) {
        item(key = "quote-body") {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(style.spacing.s12),
            ) {
                Text(
                    text = UeWords.selectTextToQuote(lang),
                    style = style.typography.bodySmall,
                    color = colors.inkSecondary,
                )
                CompositionLocalProvider(LocalTextToolbar provides quoteToolbar) {
                    BasicTextField(
                        value = fieldValue,
                        onValueChange = { updated ->
                            // Read-only selection field: preserve the original reply text verbatim while tracking handles.
                            val clampedStart = updated.selection.start.coerceIn(0, replyText.length)
                            val clampedEnd = updated.selection.end.coerceIn(0, replyText.length)
                            fieldValue = TextFieldValue(
                                text = replyText,
                                selection = TextRange(clampedStart, clampedEnd),
                            )
                        },
                        readOnly = true,
                        textStyle = style.typography.bodyLarge.copy(color = colors.inkReading),
                        cursorBrush = SolidColor(colors.accentPeriwinkle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = style.spacing.s8)
                            .testTag("field-reply-quote-selectable"),
                    )
                }
            }
        }
    }
}

internal fun extractSelectedExcerpt(source: String, selection: TextRange): String? {
    if (selection.collapsed || source.isEmpty()) return null
    val start = selection.min.coerceIn(0, source.length)
    val end = selection.max.coerceIn(start, source.length)
    if (end <= start) return null
    return source.substring(start, end).trim().takeIf { it.isNotEmpty() }
}

private class ReplyQuoteTextToolbar(
    private val view: android.view.View,
    private val quoteLabel: String,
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
                menu.add(Menu.NONE, MENU_QUOTE, 0, quoteLabel)
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                if (onCopyRequested != null) {
                    menu.add(Menu.NONE, MENU_COPY, 1, android.R.string.copy)
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                }
                if (onSelectAllRequested != null) {
                    menu.add(Menu.NONE, MENU_SELECT_ALL, 2, android.R.string.selectAll)
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                }
                return true
            }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = false

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                return when (item.itemId) {
                    MENU_QUOTE -> {
                        mode.finish()
                        onQuoteAction()
                        true
                    }
                    MENU_COPY -> {
                        onCopyRequested?.invoke()
                        mode.finish()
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
        const val MENU_QUOTE = 1001
        const val MENU_COPY = 1002
        const val MENU_SELECT_ALL = 1003
    }
}
