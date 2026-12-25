package dev.antigravity.android.core.ui.components

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.ActionFeedbackAction
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

private const val RETRY_ACTION_ID = "retry"

/**
 * The app's one toast. The app says what to show and keeps the time; [PocketIonSnackbarHost] draws it, on the page or on
 * whatever covers the page.
 */
@Stable
class PocketIonToast(
    /** Outlives the page a toast was started from, so its Retry still does something there. */
    val scope: CoroutineScope,
    private val onPost: (ActionFeedback, (() -> Unit)?) -> Unit,
    private val onAction: () -> Unit,
    private val onDismiss: (id: String) -> Unit,
    private val onHold: (Boolean) -> Unit,
) {
    var current: ActionFeedback? by mutableStateOf(null)
        private set

    /** The toast a sheet has covered. It waits, and is there again when the sheet is closed. */
    private var coveredId: String? by mutableStateOf(null)

    /** The page, and what covers it with a window of its own. */
    private var hosts: List<Any> by mutableStateOf(emptyList())

    /** A sheet can open another one. */
    private var openSheets = 0
    private var nextId = 0

    /** What can be seen now. A toast that comes while a sheet is open stands on the sheet. */
    val visible: ActionFeedback? get() = current?.takeIf { it.id != coveredId }

    fun show(feedback: ActionFeedback, onAction: (() -> Unit)? = null) = onPost(feedback, onAction)

    /** Says that something worked that can't be seen. */
    fun showDone(textEn: String, textZh: String, kind: ActionFeedbackKind = ActionFeedbackKind.GENERAL) = show(
        ActionFeedback(id = newId(), kind = kind, textEn = textEn, textZh = textZh, tone = ActionFeedbackTone.SUCCESS),
    )

    fun showCopied() = showDone(textEn = "Copied", textZh = "已复制", kind = ActionFeedbackKind.COPY_ID)

    /** Says what didn't work ([whatEn]: "share this table"), with Retry where it can be done again. */
    fun showFailed(whatEn: String, whatZh: String, onRetry: (() -> Unit)? = null) = showError(
        textEn = UeWords.couldnt(whatEn, AppLanguage.ENGLISH),
        textZh = UeWords.couldnt(whatZh, AppLanguage.ZH_HANS),
        onRetry = onRetry,
    )

    /** For the sentences that don't start with "Couldn’t". */
    fun showError(textEn: String, textZh: String, onRetry: (() -> Unit)? = null) = show(
        ActionFeedback(
            id = newId(),
            kind = ActionFeedbackKind.GENERAL,
            textEn = textEn,
            textZh = textZh,
            action = onRetry?.let {
                ActionFeedbackAction(
                    id = RETRY_ACTION_ID,
                    labelEn = UeWords.retry(AppLanguage.ENGLISH),
                    labelZh = UeWords.retry(AppLanguage.ZH_HANS),
                )
            },
            tone = ActionFeedbackTone.ERROR,
        ),
        onAction = onRetry,
    )

    /** Does [action], and when it returns false says so with Retry. */
    fun attempt(whatEn: String, whatZh: String, action: suspend () -> Boolean) {
        scope.launch {
            if (!action()) showFailed(whatEn, whatZh, onRetry = { attempt(whatEn, whatZh, action) })
        }
    }

    /** A toast that is on its way out no longer does anything. */
    fun performAction(id: String) {
        if (current?.id == id) onAction()
    }

    fun dismiss(id: String) = onDismiss(id)

    /** The app's toast has changed. */
    fun update(feedback: ActionFeedback?) {
        current = feedback
        if (coveredId != null && feedback?.id != coveredId) cover(null)
    }

    /** Draws the toast from now on, instead of what is behind it. */
    internal fun hostOpened(host: Any) {
        hosts = hosts + host
    }

    internal fun hostClosed(host: Any) {
        hosts = hosts - host
    }

    /** Only the front one draws, or the toast would be read out twice. */
    internal fun isInFront(host: Any): Boolean = hosts.lastOrNull() === host

    fun sheetOpened() {
        openSheets += 1
        if (openSheets == 1) current?.let { cover(it.id) }
    }

    fun sheetClosed() {
        openSheets = (openSheets - 1).coerceAtLeast(0)
        if (openSheets == 0 && coveredId != null) cover(null)
    }

    private fun cover(id: String?) {
        coveredId = id
        onHold(id != null)
    }

    private fun newId(): String {
        nextId += 1
        return "toast-$nextId"
    }
}

/** Shows a toast from anywhere. Without the app around it, as in a preview, nothing is shown. */
val LocalPocketIonToast = staticCompositionLocalOf {
    PocketIonToast(scope = MainScope(), onPost = { _, _ -> }, onAction = {}, onDismiss = {}, onHold = {})
}

/** Tells the toast that a sheet covers it for as long as this is on the screen. */
@Composable
internal fun PocketIonToastCover() {
    val toast = LocalPocketIonToast.current
    DisposableEffect(toast) {
        toast.sheetOpened()
        onDispose { toast.sheetClosed() }
    }
}

/** Whether TalkBack, or another reader that explores by touch, is on. */
@Composable
fun rememberIsScreenReaderOn(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) {
        context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
    }
    var isOn by remember(manager) { mutableStateOf(manager?.isTouchExplorationEnabled == true) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { isOn = it }
        manager?.addTouchExplorationStateChangeListener(listener)
        isOn = manager?.isTouchExplorationEnabled == true
        onDispose { manager?.removeTouchExplorationStateChangeListener(listener) }
    }
    return isOn
}
