package dev.antigravity.android.ui.time

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalWithComputedDefaultOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.antigravity.android.core.ui.components.spokenAs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.UeTime
import java.util.TimeZone
import kotlinx.coroutines.delay

/** The phone's clock and time zone, read once for every time a page shows. */
@Immutable
internal data class PageNow(val nowMs: Long, val utcOffsetSeconds: Int, private val clock: () -> Long = { nowMs }) {
    /** What came in since the page last read the clock is measured at the clock itself. It would look like the future. */
    private fun nowFor(thenMs: Long?): Long = if (thenMs != null && thenMs > nowMs) clock() else nowMs

    /** Whether [ago] has a text for it: false when there is no time or it is in the future. */
    fun isKnown(thenMs: Long?): Boolean = UeTime.isKnown(thenMs, nowFor(thenMs))

    /** `null`, so no text and no space for it, when there is no time or it is in the future. */
    fun ago(thenMs: Long?, language: AppLanguage, style: UeTime.Style = UeTime.Style.ROW): String? =
        UeTime.agoOrNull(thenMs, nowFor(thenMs), utcOffsetSeconds, language, style)

    /** [words] and how long ago, `Failed · 3h ago`. Only the words when there is no time. */
    fun after(words: String, thenMs: Long?, language: AppLanguage, style: UeTime.Style = UeTime.Style.LINE): String =
        listOfNotNull(words.takeIf { it.isNotBlank() }, ago(thenMs, language, style)).joinToString(" · ")

    /** [after] as TalkBack says it. `null` when there is no time: then nothing differs from what is shown. */
    fun spokenAfter(words: String, thenMs: Long?, language: AppLanguage): String? =
        if (isKnown(thenMs)) after(words, thenMs, language, UeTime.Style.VOICE) else null

    companion object {
        fun read(
            clock: () -> Long = System::currentTimeMillis,
            timeZone: () -> TimeZone = TimeZone::getDefault,
        ): PageNow {
            val nowMs = clock()
            return PageNow(nowMs, timeZone().getOffset(nowMs) / 1_000, clock)
        }
    }
}

/** Without a page around it, in a preview or a test of one row, it is read each time somebody asks. */
internal val LocalPageNow = compositionLocalWithComputedDefaultOf { PageNow.read() }

/** Where the page reads the time. Only tests change it. */
internal val LocalPageClock = staticCompositionLocalOf<() -> Long> { System::currentTimeMillis }

/** The page's one timer: reads at once when the page comes to the screen, then every minute, and never in the background. */
@Composable
internal fun rememberPageNow(
    clock: () -> Long = System::currentTimeMillis,
    timeZone: () -> TimeZone = TimeZone::getDefault,
): State<PageNow> {
    val now = remember { mutableStateOf(PageNow.read(clock, timeZone)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, clock, timeZone) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now.value = PageNow.read(clock, timeZone)
                delay(UeTime.EVERY_MS)
            }
        }
    }
    return now
}

/** Gives [content] the time of the page. A new minute redraws only what reads [LocalPageNow], not [content] itself. */
@Composable
internal fun ProvidePageNow(
    clock: () -> Long = System::currentTimeMillis,
    timeZone: () -> TimeZone = TimeZone::getDefault,
    content: @Composable () -> Unit,
) {
    val now by rememberPageNow(clock, timeZone)
    CompositionLocalProvider(LocalPageNow provides now, LocalPageClock provides clock, content = content)
}

/** How long ago something was. Without a time there is no text and no space for it; the words beside it give way, never the time. */
@Composable
internal fun TimeText(
    thenMs: Long?,
    modifier: Modifier = Modifier,
    style: UeTime.Style = UeTime.Style.ROW,
    spokenBefore: String? = null,
) {
    val now = LocalPageNow.current
    val language = LocalAppLanguage.current
    val text = now.ago(thenMs, language, style) ?: return
    val spoken = listOfNotNull(spokenBefore, now.ago(thenMs, language, UeTime.Style.VOICE)).joinToString(language.t(", ", "，"))
    TimeLabel(text = text, spoken = spoken, modifier = modifier)
}

/** The time alone at the right of a conversation's row. [state] is only for TalkBack, before the time: `Not live, 5 minutes ago`. */
@Composable
internal fun RowTime(cascadeId: String, thenMs: Long?, modifier: Modifier = Modifier, state: String? = null) {
    TimeText(thenMs = thenMs, modifier = modifier.testTag(rowTimeTag(cascadeId)), spokenBefore = state)
}

internal fun rowTimeTag(cascadeId: String): String = "row-time-$cascadeId"

/** One line in the second colour, with digits of one width, so that nothing moves when the number changes. */
@Composable
internal fun TimeLabel(
    text: String,
    spoken: String?,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = LocalPocketIonStyle.current.typography.bodySmall,
) {
    Text(
        text = text,
        style = textStyle.copy(fontFeatureSettings = "tnum"),
        color = LocalPocketIonStyle.current.colors.inkSecondary,
        maxLines = 1,
        softWrap = false,
        modifier = modifier.spokenAs(text, spoken),
    )
}
