package dev.antigravity.android.ui.liveprogress

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The widget never invents a time: with one it says it, without one only the computer's name and that it is offline. */
class GlanceWidgetTimesTest {

    private val nowMs = 1_790_000_000_000L

    private fun offline(updatedAtMs: Long, language: AppLanguage): GlanceWidgetPresentation = buildGlanceWidgetPresentation(
        summaries = listOf(
            CascadeSummary(
                cascadeId = "cas-1",
                title = "Add rate limiter",
                workspaceUri = "file:///Users/dev/code/ledger-svc",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = 1,
                originHostName = "MacBook Pro",
                updatedAtEpochMs = updatedAtMs,
            ),
        ),
        isHostOnline = { false },
        isUnsentDraft = { false },
        nowMs = nowMs,
        utcOffsetSeconds = 0,
        language = language,
    )

    @Test
    fun anOfflineComputerSaysSinceWhen() {
        val english = offline(nowMs - 4 * 60_000, AppLanguage.ENGLISH)
        assertTrue(english.isOffline)
        assertEquals("MacBook Pro offline · 4m ago", english.offlineHostLabel)
        assertEquals("MacBook Pro offline · 4m ago", english.rows.single().compactSubtitle)
        assertEquals("4m", english.rows.single().trailingLabel)

        val chinese = offline(nowMs - 4 * 60_000, AppLanguage.ZH_HANS)
        assertEquals("MacBook Pro 离线 · 4 分钟前", chinese.offlineHostLabel)
        assertEquals("MacBook Pro 离线 · 4 分钟前", chinese.rows.single().compactSubtitle)
        assertEquals("4 分钟前", chinese.rows.single().trailingLabel)
    }

    @Test
    fun withoutATimeItSaysOnlyOffline() {
        for (updatedAtMs in listOf(0L, nowMs + 3_600_000)) {
            val english = offline(updatedAtMs, AppLanguage.ENGLISH)
            assertEquals("MacBook Pro offline", english.offlineHostLabel)
            assertEquals("MacBook Pro offline", english.rows.single().compactSubtitle)
            assertEquals("", english.rows.single().trailingLabel)
            assertEquals("MacBook Pro 离线", offline(updatedAtMs, AppLanguage.ZH_HANS).offlineHostLabel)
        }
    }
}
