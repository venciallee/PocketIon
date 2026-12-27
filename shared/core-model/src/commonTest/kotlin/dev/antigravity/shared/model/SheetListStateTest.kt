package dev.antigravity.shared.model

import dev.antigravity.shared.model.SheetListState.Body
import dev.antigravity.shared.model.SheetListState.LastRow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The same cases as `SheetListStateTests.swift`. */
class SheetListStateTest {
    private val noAnswer = SheetListFailure(SheetListFailure.Kind.NO_ANSWER, "timeout")
    private val signIn = SheetListFailure(SheetListFailure.Kind.SIGN_IN, "Unauthorized (401/403)")
    private val googleSignIn = signIn.copy(isHostRefusal = false)

    private fun state(
        hasRows: Boolean = false,
        isLoading: Boolean = false,
        isOffline: Boolean = false,
        isPhoneOffline: Boolean = false,
        failure: SheetListFailure? = null,
        computer: String = "MacBook Pro",
        language: AppLanguage = AppLanguage.ENGLISH,
    ) = SheetListState.of(
        hasRows = hasRows,
        isLoading = isLoading,
        isOffline = isOffline,
        failure = failure,
        what = language.t("load artifacts", "加载产物"),
        computer = computer,
        language = language,
        isPhoneOffline = isPhoneOffline,
    )

    @Test
    fun withoutRows() {
        assertEquals(SheetListState(Body.Empty), state())
        assertEquals(SheetListState(Body.Loading), state(isLoading = true))
        assertEquals(SheetListState(Body.Loading), state(isLoading = true, isOffline = true, failure = noAnswer), "Retry shows that it tries")
        assertEquals(SheetListState(Body.Failed("Couldn’t load artifacts", "MacBook Pro is offline")), state(isOffline = true, failure = noAnswer))
        assertEquals(SheetListState(Body.Failed("Couldn’t load artifacts", "MacBook Pro didn’t answer.")), state(failure = noAnswer))
        assertEquals(
            SheetListState(Body.Failed("无法加载产物", "MacBook Pro 没有回应。")),
            state(failure = noAnswer, language = AppLanguage.ZH_HANS),
        )
    }

    @Test
    fun aRejectedSessionIsNeverAnEmptyList() {
        assertEquals(SheetListState(Body.Failed("Couldn’t load artifacts", "Sign in again on MacBook Pro, then retry.")), state(failure = signIn))
        assertEquals(
            SheetListState(Body.Failed("无法加载产物", "请在 MacBook Pro 上重新登录，然后重试。")),
            state(failure = signIn, language = AppLanguage.ZH_HANS),
        )
        assertEquals(LastRow.Failed("Sign in again on MacBook Pro, then retry."), state(hasRows = true, failure = signIn).lastRow)
    }

    @Test
    fun rowsStayAndTheLastOneSaysWhatIsWrong() {
        assertEquals(SheetListState(Body.Content), state(hasRows = true))
        assertEquals(SheetListState(Body.Content), state(hasRows = true, isLoading = true), "A quiet refresh shows nothing")
        assertEquals(SheetListState(Body.Content, LastRow.Note("MacBook Pro is offline")), state(hasRows = true, isOffline = true, failure = noAnswer))
        assertEquals(LastRow.Note("MacBook Pro 已离线"), state(hasRows = true, isOffline = true, language = AppLanguage.ZH_HANS).lastRow)
        assertEquals(SheetListState(Body.Content, LastRow.Failed("Couldn’t load artifacts")), state(hasRows = true, failure = noAnswer))
        assertEquals(SheetListState(Body.Content, LastRow.Loading), state(hasRows = true, isLoading = true, isOffline = true, failure = noAnswer))
    }

    @Test
    fun anExpiredGoogleSignInDoesNotBlameTheComputer() {
        val said = "Your Google sign-in has expired. Sign in again, then retry."
        assertEquals(SheetListState(Body.Failed("Couldn’t load artifacts", said)), state(failure = googleSignIn))
        assertEquals(LastRow.Failed(said), state(hasRows = true, failure = googleSignIn).lastRow)
        assertEquals("Google 登录已过期。请重新登录，然后重试。", googleSignIn.message("MacBook Pro", AppLanguage.ZH_HANS))
        assertEquals(true, googleSignIn.isGoogleSignIn)
        assertEquals(false, googleSignIn.isRefusal, "The Google sign-in ran out: the computer refused nothing")
        assertEquals(true, signIn.isRefusal)
        assertEquals(false, signIn.isGoogleSignIn, "Signing in to Google changes nothing there")
        assertEquals(false, noAnswer.isRefusal || noAnswer.copy(isHostRefusal = false).isGoogleSignIn)
    }

    @Test
    fun aRejectedSignInMakesTheComputerLookOfflineAndStillAsksToSignIn() {
        listOf(signIn, googleSignIn).forEach { failure ->
            val said = failure.message("MacBook Pro", AppLanguage.ENGLISH)
            assertEquals(SheetListState(Body.Failed("Couldn’t load artifacts", said)), state(isOffline = true, failure = failure))
            assertEquals(LastRow.Failed(said), state(hasRows = true, isOffline = true, failure = failure).lastRow)
        }
    }

    @Test
    fun withoutANetworkNobodyCanSignIn() {
        val failed = state(isOffline = true, isPhoneOffline = true, failure = googleSignIn)
        assertEquals(SheetListState(Body.Failed("Couldn’t load artifacts", "MacBook Pro is offline")), failed)
        assertEquals(
            LastRow.Note("MacBook Pro is offline"),
            state(hasRows = true, isPhoneOffline = true, failure = googleSignIn).lastRow,
        )
    }

    @Test
    fun whatTheComputerSaidIsNeverShown() {
        val other = SheetListFailure(SheetListFailure.Kind.OTHER, "HTTP 500: internal")
        assertEquals("MacBook Pro answered with an error.", other.message("MacBook Pro", AppLanguage.ENGLISH))
        assertEquals("MacBook Pro 返回了错误。", other.message("MacBook Pro", AppLanguage.ZH_HANS))
        assertEquals("Your computer answered with an error.", other.message("", AppLanguage.ENGLISH))
    }

    @Test
    fun theReasonAfterWhatWentWrong() {
        assertEquals("MacBook Pro didn’t answer.", noAnswer.why("MacBook Pro", isOffline = false, AppLanguage.ENGLISH))
        assertEquals("MacBook Pro is offline", noAnswer.why("MacBook Pro", isOffline = true, AppLanguage.ENGLISH))
        assertEquals("Your computer is offline", noAnswer.why("", isOffline = true, AppLanguage.ENGLISH))
        assertEquals(
            signIn.message("MacBook Pro", AppLanguage.ENGLISH),
            signIn.why("MacBook Pro", isOffline = true, AppLanguage.ENGLISH),
            "Signing in again is what helps",
        )
    }

    @Test
    fun aComputerWithoutAName() {
        assertEquals("Your computer didn’t answer.", noAnswer.message(" ", AppLanguage.ENGLISH))
        assertEquals("Sign in again on your computer, then retry.", signIn.message(" ", AppLanguage.ENGLISH))
        assertEquals("请在你的电脑上重新登录，然后重试。", signIn.message("", AppLanguage.ZH_HANS))
        assertEquals(LastRow.Note("Your computer is offline"), state(hasRows = true, isOffline = true, computer = "").lastRow)
        assertEquals(
            "Sign in again on your computer, then retry.",
            (state(failure = signIn, computer = "").body as Body.Failed).message,
        )
    }

    /** A folder that couldn't be read comes back as words only. A rejected sign-in must not end as an empty folder. */
    @Test
    fun aFailureThatIsOnlyWords() {
        fun kind(words: String) = SheetListFailure.from(words)?.kind
        assertNull(SheetListFailure.from(null))
        assertNull(SheetListFailure.from("  \n"))
        listOf("Unauthorized", "Unauthorized (401/403)", "HTTP 401", "http error 403: forbidden").forEach {
            assertEquals(SheetListFailure.Kind.SIGN_IN, kind(it), it)
        }
        listOf(
            "The request timed out.",
            "Request timed out (504). Tap Retry to try again.",
            "Host is offline",
            "The network connection was lost.",
            "HTTP 503",
            "HTTP -1: reset",
        ).forEach { assertEquals(SheetListFailure.Kind.NO_ANSWER, kind(it), it) }
        val google = SheetListFailure.from("Session expired", needsGoogleSignIn = true)
        assertEquals(googleSignIn.message("MacBook Pro", AppLanguage.ENGLISH), google?.message("MacBook Pro", AppLanguage.ENGLISH))
    }

    @Test
    fun whatAPathIsCalledSaysNothingAboutTheFailure() {
        listOf(
            "HTTP 500: internal",
            "HTTP 500: open /Users/dev/app-403: permission denied",
            "HTTP 404: no such folder: /srv/connection-pool/401",
            "Couldn’t read /Users/dev/app-403",
            "No folder /srv/offline-maps",
        ).forEach { assertEquals(SheetListFailure.Kind.OTHER, SheetListFailure.from(it)?.kind, it) }
        assertEquals(SheetListFailure.Kind.SIGN_IN, SheetListFailure.from("HTTP 403: /srv/connection-pool")?.kind)
    }
}
