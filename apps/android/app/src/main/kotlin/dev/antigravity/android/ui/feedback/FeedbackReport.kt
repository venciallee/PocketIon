package dev.antigravity.android.ui.feedback

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.text.AnnotatedString
import dev.antigravity.android.core.ui.haptics.AntigravityHaptics
import dev.antigravity.android.core.ui.haptics.ended
import dev.antigravity.android.ui.links.LinkOpener
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.FeedbackDeviceFlowCode
import dev.antigravity.shared.model.FeedbackDraft
import dev.antigravity.shared.model.FeedbackEnvironmentSnapshot
import dev.antigravity.shared.model.FeedbackGitHubError
import dev.antigravity.shared.model.FeedbackMarkdownBuilder
import dev.antigravity.shared.model.FeedbackSubmissionOutcome
import dev.antigravity.shared.model.PocketIonAppMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class FeedbackPage { FORM, PREVIEW, CONNECT }

/** What is typed in the report, and its way to GitHub: posted from here, or opened in the browser. */
@Stable
internal class FeedbackReport(
    private val context: Context,
    private val scope: CoroutineScope,
    private val clipboard: ClipboardManager,
    private val links: LinkOpener,
    private val firstDraft: FeedbackDraft,
    environment: FeedbackEnvironmentSnapshot,
    private val haptics: AntigravityHaptics,
    private val onSent: (FeedbackSubmissionOutcome) -> Unit,
) {
    var environment by mutableStateOf(environment)
    var draft by mutableStateOf(firstDraft)
    var page by mutableStateOf(FeedbackPage.FORM)
        private set
    var isSubmitting by mutableStateOf(false)
        private set
    var error by mutableStateOf<FeedbackGitHubError?>(null)
        private set
    var code by mutableStateOf<FeedbackDeviceFlowCode?>(null)
        private set
    var secondsLeft by mutableIntStateOf(0)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    private var work: Job? = null
    private var countdown: Job? = null

    val isDirty: Boolean get() = draft != firstDraft
    val canConnect: Boolean = GitHubFeedbackClient.isDeviceFlowConfigured(context)

    fun showPreview() {
        page = FeedbackPage.PREVIEW
    }

    fun backToForm() {
        if (page == FeedbackPage.CONNECT) stop()
        page = FeedbackPage.FORM
    }

    fun stop() {
        work?.cancel()
        countdown?.cancel()
    }

    fun submit() {
        page = FeedbackPage.FORM
        if (!draft.canSubmit || isSubmitting) return
        error = null
        notice = null
        when {
            GitHubFeedbackClient.isConnected(context) -> post()
            canConnect -> connect()
            else -> openInBrowser()
        }
    }

    private fun post() {
        isSubmitting = true
        work?.cancel()
        val askedAtMs = SystemClock.elapsedRealtime()
        work = scope.launch {
            try {
                GitHubFeedbackClient.postIssue(context, draft, environment)
                    .onSuccess { posted ->
                        haptics.ended(hasWorked = true, waitedMs = SystemClock.elapsedRealtime() - askedAtMs)
                        onSent(FeedbackSubmissionOutcome.Posted(posted))
                    }
                    .onFailure(::showFailure)
            } finally {
                isSubmitting = false
            }
        }
    }

    private fun connect() {
        code = null
        page = FeedbackPage.CONNECT
        stop()
        work = scope.launch {
            try {
                val received = GitHubFeedbackClient.startDeviceFlow(context).getOrElse { failure ->
                    showFailure(failure)
                    page = FeedbackPage.FORM
                    return@launch
                }
                code = received
                countDown(from = received.expiresInSeconds)
                val approval = GitHubFeedbackClient.pollForAuthorization(context, received)
                page = FeedbackPage.FORM
                approval.onSuccess { post() }.onFailure(::showFailure)
            } finally {
                countdown?.cancel()
            }
        }
    }

    private fun showFailure(failure: Throwable) {
        error = failure.asFeedbackError()
        haptics.failed()
    }

    private fun countDown(from: Int) {
        secondsLeft = from
        countdown = scope.launch {
            while (secondsLeft > 0) {
                delay(ONE_SECOND_MS)
                secondsLeft -= 1
            }
        }
    }

    /** The report is only gone from here once an app has opened it. */
    fun openInBrowser() {
        val fallback = FeedbackMarkdownBuilder.browserFallbackUrl(draft, environment)
        if (fallback.bodyCopiedSeparately) clipboard.setText(AnnotatedString(fallback.fullBodyMarkdown))
        if (!links.open(fallback.urlString, name = GITHUB, retry = ::openInBrowser)) return
        stop()
        onSent(FeedbackSubmissionOutcome.OpenedInBrowser(bodyCopiedSeparately = fallback.bodyCopiedSeparately))
    }

    fun openIssues() {
        links.open(PocketIonAppMetadata.FEEDBACK_URL, name = GITHUB)
    }

    fun openApproval(code: FeedbackDeviceFlowCode) {
        clipboard.setText(AnnotatedString(code.userCode))
        links.open(code.verificationUri, name = GITHUB)
    }

    fun copyCode(code: FeedbackDeviceFlowCode, language: AppLanguage) {
        clipboard.setText(AnnotatedString(code.userCode))
        notice = language.t("Code copied", "验证码已复制")
    }

    fun copyReport(language: AppLanguage) {
        val title = FeedbackMarkdownBuilder.issueTitle(draft)
        clipboard.setText(AnnotatedString("$title\n\n${FeedbackMarkdownBuilder.issueBody(draft, environment)}"))
        notice = language.t("Report copied", "已复制反馈内容")
    }

    private companion object {
        const val GITHUB = "GitHub"
        const val ONE_SECOND_MS = 1_000L
    }
}

private fun Throwable.asFeedbackError(): FeedbackGitHubError {
    if (this is CancellationException) throw this
    return (this as? FeedbackErrorException)?.error ?: FeedbackGitHubError.Unknown(message.orEmpty())
}
