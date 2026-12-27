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

    private fun summary(status: CortexStepStatus = CortexStepStatus.IN_PROGRESS, isCloud: Boolean = false) = CascadeSummary(
        cascadeId = "cas-1",
        title = "Add rate limiter",
        workspaceUri = "file:///Users/dev/code/ledger-svc",
        status = status,
        stepCount = 1,
        totalSteps = 0,
        isCloud = isCloud,
        originHostName = "MacBook Pro",
        updatedAtEpochMs = nowMs - 2 * 3_600_000,
    )

    private fun widget(
        summary: CascadeSummary,
        language: AppLanguage,
        isOnline: Boolean = true,
        offlineSinceMs: Long? = null,
    ): GlanceWidgetPresentation = buildGlanceWidgetPresentation(
        summaries = listOf(summary),
        isHostOnline = { isOnline },
        isUnsentDraft = { false },
        offlineSinceMs = { offlineSinceMs },
        nowMs = nowMs,
        utcOffsetSeconds = 0,
        language = language,
    )

    private fun offline(sinceMs: Long?, language: AppLanguage) =
        widget(summary(), language, isOnline = false, offlineSinceMs = sinceMs)

    @Test
    fun anOfflineComputerSaysSinceWhenItIsOfflineAndNotWhenTheConversationChanged() {
        val english = offline(nowMs - 4 * 60_000, AppLanguage.ENGLISH)
        assertTrue(english.isOffline)
        assertEquals("MacBook Pro is offline · 4m ago", english.offlineHostLabel)
        assertEquals("MacBook Pro is offline · 4m ago", english.rows.single().compactSubtitle)
        assertEquals("4m", english.rows.single().trailingLabel)

        val chinese = offline(nowMs - 4 * 60_000, AppLanguage.ZH_HANS)
        assertEquals("MacBook Pro 已离线 · 4 分钟前", chinese.offlineHostLabel)
        assertEquals("MacBook Pro 已离线 · 4 分钟前", chinese.rows.single().compactSubtitle)
        assertEquals("4 分钟前", chinese.rows.single().trailingLabel)
    }

    @Test
    fun whenNobodyKnowsSinceWhenItSaysOnlyOffline() {
        for (sinceMs in listOf(null, nowMs + 3_600_000)) {
            val english = offline(sinceMs, AppLanguage.ENGLISH)
            assertEquals("MacBook Pro is offline", english.offlineHostLabel)
            assertEquals("MacBook Pro is offline", english.rows.single().compactSubtitle)
            assertEquals("", english.rows.single().trailingLabel)
            assertEquals("MacBook Pro 已离线", offline(sinceMs, AppLanguage.ZH_HANS).offlineHostLabel)
        }
    }

    @Test
    fun theWordsOfARowAreInTheLanguageOfTheApp() {
        fun words(summary: CascadeSummary, language: AppLanguage): Pair<String, String> =
            widget(summary, language).rows.single().let { it.compactSubtitle to it.trailingLabel }

        val waiting = summary(CortexStepStatus.WAITING)
        assertEquals("Needs approval" to "Review", words(waiting, AppLanguage.ENGLISH))
        assertEquals("需要确认" to "查看", words(waiting, AppLanguage.ZH_HANS))
        assertEquals("Running" to "Running", words(summary(), AppLanguage.ENGLISH))
        assertEquals("运行中" to "运行中", words(summary(), AppLanguage.ZH_HANS))
        assertEquals("运行中 · 云端" to "运行中", words(summary(isCloud = true), AppLanguage.ZH_HANS))
        assertEquals("3/7 · 云端" to "3/7", words(summary(isCloud = true).copy(currentStepIndex = 3, totalSteps = 7), AppLanguage.ZH_HANS))
        assertEquals("已完成" to "已完成", words(summary(CortexStepStatus.DONE), AppLanguage.ZH_HANS))
        assertEquals("对话", widget(summary().copy(title = ""), AppLanguage.ZH_HANS).rows.single().title)
    }
}
