package dev.antigravity.android.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.withContext

/**
 * What [make] makes of [parts]. The first one is made at once, so that a page opens with it. Later ones are made off the
 * main thread, one after the other, and only the newest [parts] wait: a page over an answer that grows doesn't hold up its frames.
 *
 * @param key a new one starts over
 */
@Composable
internal fun <P : Any, R> rememberMadeInTurn(key: Any?, parts: P, make: (P) -> R): R {
    val first = remember(key) { parts }
    var made by remember(key) { mutableStateOf(make(first)) }
    val newest by rememberUpdatedState(parts)
    LaunchedEffect(key) {
        snapshotFlow { newest }
            .dropWhile { it === first }
            .collect { wanted -> made = withContext(Dispatchers.Default) { make(wanted) } }
    }
    return made
}
