package dev.antigravity.android.core.ui.components

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.ActionFeedbackAction
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.ActionFeedbackNeed
import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.UeWords
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

private const val RETRY_ACTION_ID = "retry"

/** Counts on when the activity is recreated: the toast before that may still be there. */
private val toastCount = AtomicInteger()

/**
 * The app's one toast. The app says what to show and keeps the time; [PocketIonSnackbarHost] draws it, on the page or on
 * whatever covers the page.
 */
@Stable
class PocketIonToast(
    /** Outlives the page and the activity a toast was started from, or its Retry would do nothing after a rotation. */
    private val scope: CoroutineScope,
    private val onPost: (ActionFeedback, (() -> Unit)?) -> Unit,
    private val onAction: () -> Unit,
    private val onDismiss: (id: String) -> Unit,
    private val onHold: (Boolean) -> Unit,
) {
    var current: ActionFeedback? by mutableStateOf(null)
        private set

    /** The page, and the windows over it in their order: what is full screen draws the toast itself, a sheet covers it. */
    private var layers: List<Any> by mutableStateOf(emptyList())

    private val grounds = mutableStateMapOf<Any, Int>()

    /** In pixels, how much the page needs at its bottom for itself: see [toastGround]. */
    val groundHeight: Int get() = grounds.values.maxOrNull() ?: 0

    /** With a sheet in front the toast waits until it is closed, and then has its whole time (`v2-ds-sheets`). */
    private val isCovered: Boolean get() = layers.lastOrNull() is Sheet

    /** What can be seen of it now: nothing while a sheet covers it. */
    val visible: ActionFeedback? get() = current.takeUnless { isCovered }

    fun show(feedback: ActionFeedback, onAction: (() -> Unit)? = null) = onPost(feedback, onAction)

    /** Says that something worked that can't be seen. */
    fun showDone(textEn: String, textZh: String, kind: ActionFeedbackKind = ActionFeedbackKind.GENERAL) = show(
        ActionFeedback(id = newId(), kind = kind, textEn = textEn, textZh = textZh, tone = ActionFeedbackTone.SUCCESS),
    )

    fun showCopied() = showDone(textEn = "Copied", textZh = "已复制", kind = ActionFeedbackKind.COPY_ID)

    /** Says what didn't work ([whatEn]: "share this table"), with Retry where it can be done again. */
    fun showFailed(whatEn: String, whatZh: String, isAgain: Boolean = false, onRetry: (() -> Unit)? = null): String = showError(
        textEn = UeWords.couldnt(whatEn, AppLanguage.ENGLISH),
        textZh = UeWords.couldnt(whatZh, AppLanguage.ZH_HANS),
        isAgain = isAgain,
        onRetry = onRetry,
    )

    /**
     * For more than the bare "Couldn’t …". Returns the toast's id, for a page that takes it away when it closes.
     *
     * @param needs what the act can't do without
     * @param isAgain it comes from the Retry on such a toast
     */
    fun showError(
        textEn: String,
        textZh: String,
        needs: ActionFeedbackNeed = ActionFeedbackNeed.NOTHING,
        isAgain: Boolean = false,
        onRetry: (() -> Unit)? = null,
    ): String {
        val id = newId()
        show(
            ActionFeedback(
                id = id,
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
                needs = needs,
                isAgain = isAgain,
            ),
            onAction = onRetry,
        )
        return id
    }

    /** Does [action], and when it returns false says so with Retry. */
    fun attempt(whatEn: String, whatZh: String, action: suspend () -> Boolean) {
        attempt(whatEn, whatZh, isAgain = false, action)
    }

    private fun attempt(whatEn: String, whatZh: String, isAgain: Boolean, action: suspend () -> Boolean) {
        scope.launch {
            if (!action()) showFailed(whatEn, whatZh, isAgain) { attempt(whatEn, whatZh, isAgain = true, action) }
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
    }

    /** Draws the toast from now on, instead of what is behind it. The page is the first, also when a sheet came up with it. */
    internal fun hostOpened(host: Any) = change(if (layers.all { it is Sheet }) listOf(host) + layers else layers + host)

    internal fun sheetOpened(sheet: Sheet) = change(layers + sheet)

    internal fun layerClosed(layer: Any) = change(layers - layer)

    /** Only the front one draws, or the toast would be read out twice. */
    internal fun isInFront(host: Any): Boolean = layers.lastOrNull() === host

    private fun change(next: List<Any>) {
        val wasCovered = isCovered
        layers = next
        if (isCovered != wasCovered) onHold(isCovered)
    }

    internal fun groundMeasured(ground: Any, height: Int) {
        grounds[ground] = height
    }

    internal fun groundGone(ground: Any) {
        grounds.remove(ground)
    }

    private fun newId(): String = "toast-${toastCount.incrementAndGet()}"

    /** One open sheet. */
    internal class Sheet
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
        val sheet = PocketIonToast.Sheet()
        toast.sheetOpened(sheet)
        onDispose { toast.layerClosed(sheet) }
    }
}

/** What a toast must not cover: the composer of a page and what stands on it, down to the bottom of the page. */
@Composable
fun Modifier.toastGround(): Modifier {
    val toast = LocalPocketIonToast.current
    val ground = remember { Any() }
    DisposableEffect(toast, ground) {
        onDispose { toast.groundGone(ground) }
    }
    return onSizeChanged { toast.groundMeasured(ground, it.height) }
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
