package dev.antigravity.shared.model

import dev.antigravity.shared.model.SheetListState.Body
import dev.antigravity.shared.model.SheetListState.LastRow
import kotlin.test.Test
import kotlin.test.assertEquals

/** The same cases as `SheetListStateTests.swift`. */
class SheetListStateTest {
    private val noAnswer = SheetListFailure(SheetListFailure.Kind.NO_ANSWER, "timeout")
    private val signIn = SheetListFailure(SheetListFailure.Kind.SIGN_IN, "Unauthorized (401/403)")

    private fun state(
        hasRows: Boolean = false,
        isLoading: Boolean = false,
        isOffline: Boolean = false,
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
    fun whatTheComputerSaidIsShownOnlyWhenNothingElseIsKnown() {
        val other = SheetListFailure(SheetListFailure.Kind.OTHER, "HTTP 500: internal")
        assertEquals("HTTP 500: internal", other.message("MacBook Pro", AppLanguage.ENGLISH))
        assertEquals("MacBook Pro didn’t answer.", other.copy(detail = " ").message("MacBook Pro", AppLanguage.ENGLISH))
        assertEquals("The computer didn’t answer.", noAnswer.message(" ", AppLanguage.ENGLISH))
        assertEquals(LastRow.Note("The computer is offline"), state(hasRows = true, isOffline = true, computer = "").lastRow)
    }
}
