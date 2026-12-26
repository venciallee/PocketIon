package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FeedbackModelsTest {

    @Test
    fun feedbackCommandPlacedLastUnderPocketIonSection() {
        val commands = SlashCommandItem.commands(isRemoteAgent = false, isNewConversation = true)
        val last = commands.last()
        assertEquals("/feedback", last.command)
        assertEquals(SlashCommandCategory.POCKET_ION, last.category)
        assertTrue(last.isPocketIonSection)
        assertEquals(SlashCommandExecutionKind.CLIENT_ACTION, last.executionKind)
        assertTrue(last.insertsDraftOnSelection)
        assertEquals("/feedback ", SlashCommandItem.applySelection(last, "/fe"))
        assertNull(SlashCommandItem.activeSlashContext("/feedback "))
        val modelCmd = commands.first { it.command == "/model" }
        assertFalse(modelCmd.insertsDraftOnSelection)
    }

    @Test
    fun feedbackMatchesStandaloneInlineTitleAndAliases() {
        assertEquals("/feedback", SlashCommandItem.matchImmediateClientAction("/feedback")?.command)
        assertTrue(SlashCommandItem.isFeedbackCommand("/feedback"))
        assertTrue(SlashCommandItem.isFeedbackCommand("/feedback "))
        assertNull(SlashCommandItem.extractFeedbackInitialTitle("/feedback"))

        assertEquals("/feedback", SlashCommandItem.matchImmediateClientAction("/feedback Voice stops on lock")?.command)
        assertTrue(SlashCommandItem.isFeedbackCommand("/feedback Voice stops on lock"))
        assertEquals("Voice stops on lock", SlashCommandItem.extractFeedbackInitialTitle("/feedback Voice stops on lock"))

        assertEquals("/feedback", SlashCommandItem.matchImmediateClientAction("/bug Stream stalls")?.command)
        assertTrue(SlashCommandItem.isFeedbackCommand("/bug Stream stalls"))
        assertEquals("Stream stalls", SlashCommandItem.extractFeedbackInitialTitle("/bug Stream stalls"))

        assertNull(SlashCommandItem.matchImmediateClientAction("/model gemini"))
        assertFalse(SlashCommandItem.isFeedbackCommand("/model"))
    }

    @Test
    fun feedbackMarkdownBuilderAndBrowserFallbackWorkCleanly() {
        val env = FeedbackEnvironmentSnapshot(
            deviceModel = "Pixel 9",
            osVersion = "Android 15",
            appVersion = "1.2.0",
            appBuild = "42",
            desktopVersion = null,
            connectionLabel = "Cloud relay",
            lastErrorCode = "PI-STREAM-RESET",
            lastErrorRelativeTime = "3m ago",
        )
        val draft = FeedbackDraft(
            kind = FeedbackKind.BUG,
            title = "Scroll jumps during streaming",
            details = "Happens in long diffs.",
            includeVersions = true,
            includeLastError = true,
        )
        assertEquals("[Bug] Scroll jumps during streaming", FeedbackMarkdownBuilder.issueTitle(draft))
        val body = FeedbackMarkdownBuilder.issueBody(draft, env)
        assertTrue(body.contains("### What happened"))
        assertTrue(body.contains("Antigravity Desktop:** unknown · Cloud relay"))
        assertTrue(body.contains("`PI-STREAM-RESET · 3m ago`"))
        assertTrue(body.contains("<sub>Sent from PocketIon with /feedback</sub>"))

        val longDraft = draft.copy(details = "x".repeat(7_000))
        val fallback = FeedbackMarkdownBuilder.browserFallbackUrl(longDraft, env)
        assertTrue(fallback.bodyCopiedSeparately)
        assertFalse(fallback.urlString.contains("&body="))
    }

    @Test
    fun remoteHostInstanceDefaultsToEmptyUnknownVersion() {
        val host = RemoteHostInstance(
            instanceId = "host-1",
            hostname = "MacBook Pro",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/host-1",
        )
        assertEquals("", host.version)
    }

    @Test
    fun parseTokenExchangeHandlesDeviceFlowAndRefreshRotation() {
        val authorized = FeedbackMarkdownBuilder.parseTokenExchange(
            accessToken = "ghu_sample_access",
            refreshToken = "ghr_sample_refresh",
            errorCode = null,
            isRefreshGrant = false,
        )
        assertEquals(
            FeedbackTokenExchangeOutcome.Authorized(
                FeedbackOAuthTokenBundle(
                    accessToken = "ghu_sample_access",
                    refreshToken = "ghr_sample_refresh",
                ),
            ),
            authorized,
        )

        assertEquals(
            FeedbackTokenExchangeOutcome.AuthorizationPending,
            FeedbackMarkdownBuilder.parseTokenExchange(null, null, "authorization_pending"),
        )
        assertEquals(
            FeedbackTokenExchangeOutcome.SlowDown,
            FeedbackMarkdownBuilder.parseTokenExchange(null, null, "slow_down"),
        )
        assertEquals(
            FeedbackTokenExchangeOutcome.Failed(FeedbackGitHubError.DeviceCodeExpired),
            FeedbackMarkdownBuilder.parseTokenExchange(null, null, "expired_token", isRefreshGrant = false),
        )
        assertEquals(
            FeedbackTokenExchangeOutcome.Failed(FeedbackGitHubError.Unauthorized),
            FeedbackMarkdownBuilder.parseTokenExchange(null, null, "expired_token", isRefreshGrant = true),
        )
        assertEquals(
            FeedbackTokenExchangeOutcome.Failed(FeedbackGitHubError.Unauthorized),
            FeedbackMarkdownBuilder.parseTokenExchange(null, null, "bad_refresh_token", isRefreshGrant = true),
        )
        assertEquals(
            FeedbackTokenExchangeOutcome.Failed(FeedbackGitHubError.AccessDenied),
            FeedbackMarkdownBuilder.parseTokenExchange(null, null, "access_denied"),
        )
    }

    @Test
    fun feedbackToastFactoriesProduceExpectedCopyAndActions() {
        val posted = ActionFeedback.feedbackPosted(id = "fb-1", issueNumber = 142)
        assertEquals("Issue #142 posted", posted.localizedText(isChinese = false))
        assertEquals("Issue #142 已提交", posted.localizedText(isChinese = true))
        assertEquals("Open", posted.action?.localizedLabel(isChinese = false))
        assertEquals("查看", posted.action?.localizedLabel(isChinese = true))
        assertEquals(ActionFeedback.AUTO_DISMISS_WITH_ACTION_MS, posted.autoDismissMs)

        val copied = ActionFeedback.feedbackBodyCopied(id = "fb-2")
        assertEquals(ActionFeedbackTone.SUCCESS, copied.tone)
        assertEquals(ActionFeedback.AUTO_DISMISS_NO_ACTION_MS, copied.autoDismissMs)
    }

    @Test
    fun aFailedReportSaysWhatHappenedAndNeverACode() {
        val failed = FeedbackGitHubError.OfflineOrServer(503)
        assertEquals("Couldn’t reach GitHub", failed.localizedHeadline(AppLanguage.ENGLISH))
        assertEquals("Nothing was posted. Your report is kept.", failed.localizedDetail(AppLanguage.ENGLISH))
        assertEquals("尚未提交，你的内容已保留。", failed.localizedDetail(AppLanguage.ZH_HANS))
    }
}
