package dev.antigravity.android.core.ui.components

import dev.antigravity.shared.model.SheetListState

/** What the shared rule says a list shows, as the sheet draws it. Use it with [toLastRow] and the same [onRetry]. */
fun SheetListState.toContentState(
    emptyTitle: String,
    emptyMessage: String?,
    emptyAction: SheetAction? = null,
    onRetry: () -> Unit,
): SheetContentState =
    when (val body = body) {
        SheetListState.Body.Loading -> SheetContentState.Loading
        SheetListState.Body.Content -> SheetContentState.Content
        SheetListState.Body.Empty -> SheetContentState.Empty(emptyTitle, emptyMessage, emptyAction)
        is SheetListState.Body.Failed -> SheetContentState.Failed(body.title, body.message, onRetry)
    }

fun SheetListState.toLastRow(onRetry: () -> Unit): SheetLastRow? = when (val row = lastRow) {
    null -> null
    SheetListState.LastRow.Loading -> SheetLastRow.Loading
    is SheetListState.LastRow.Note -> SheetLastRow.Note(row.text)
    is SheetListState.LastRow.Failed -> SheetLastRow.Failed(row.text, onRetry)
}
