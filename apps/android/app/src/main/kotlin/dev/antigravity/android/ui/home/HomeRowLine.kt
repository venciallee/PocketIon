package dev.antigravity.android.ui.home

import androidx.compose.ui.graphics.vector.ImageVector
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.shared.domain.BatchApprovalItem
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.UeConversationState
import dev.antigravity.shared.model.UeWords

/**
 * The second line of a conversation in Home's lists: first its state or what it does now, then the computer, then the rest
 * (`STANDARD.md`, Row and box). `place` is the computer where the capsule above doesn't say it.
 *
 * Swift twin: `HomeRowLine`.
 */
internal object HomeRowLine {
    private const val SEPARATOR = " · "
    private val onlyTheState = setOf("done", "idle", "new reply", "error", "failed")
    private val stepNumber = Regex("""step .*|\d+ steps?""")

    fun unread(summary: CascadeSummary, place: String?, language: AppLanguage): String {
        val state = if (summary.status == CortexStepStatus.ERROR) UeConversationState.FAILED else UeConversationState.UNREAD
        return joined(state.word(language), place, detail(summary, language))
    }

    fun running(work: String, place: String?): String = joined(work, place)

    /** What was said last, else what the computer adds to the state, else the number of steps. */
    fun detail(summary: CascadeSummary, language: AppLanguage): String? {
        summary.lastMessagePreview?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val notes = summary.statusSubtitle.split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() && !saysOnlyTheState(it) }
        return when {
            notes.isNotEmpty() -> notes.joinToString(SEPARATOR)
            summary.status == CortexStepStatus.ERROR || summary.stepCount <= 0 -> null
            else -> UeWords.steps(summary.stepCount, language)
        }
    }

    /** `Done · New reply · 18 steps`: the computer's line is English and names the state and the steps itself. */
    private fun saysOnlyTheState(part: String): Boolean =
        part.lowercase().let { it in onlyTheState || stepNumber.matches(it) }

    private fun joined(vararg parts: String?): String =
        parts.mapNotNull { part -> part?.trim()?.takeIf { it.isNotEmpty() } }.joinToString(SEPARATOR)
}

/** What a waiting conversation asks for. Its mark and its words both come from here. */
internal enum class HomeAsk(val glyph: ImageVector) {
    QUESTION(HomeRowGlyphs.Question),
    COMMAND(HomeRowGlyphs.Command),
    PAGE(HomeRowGlyphs.Page),
    OTHER(SolidGlyphs.ShieldCheck),
    ;

    fun words(language: AppLanguage): String = when (this) {
        QUESTION -> language.t("Answer a question", "回答问题")
        COMMAND -> language.t("Run a command", "运行命令")
        PAGE -> language.t("Open a page", "打开页面")
        OTHER -> language.t("Review request", "查看请求")
    }

    companion object {
        private val pageHints = listOf("browser", "url", "http", "page")

        fun of(summary: CascadeSummary, request: BatchApprovalItem?): HomeAsk = when {
            request == null -> OTHER
            request.isQuestionOnly -> QUESTION
            request.isCommandPreview -> COMMAND
            else -> {
                val hint = "${summary.pendingInteractionTitle.orEmpty()} ${request.commandPreview}".lowercase()
                if (pageHints.any { it in hint }) PAGE else OTHER
            }
        }
    }
}
