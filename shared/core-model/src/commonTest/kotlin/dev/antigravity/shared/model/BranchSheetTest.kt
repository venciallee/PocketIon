package dev.antigravity.shared.model

import dev.antigravity.shared.model.BranchSheet.NamePart
import dev.antigravity.shared.model.BranchSheet.NamePart.Look
import dev.antigravity.shared.model.SheetListState.Body
import dev.antigravity.shared.model.SheetListState.LastRow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The same cases as `BranchSheetTests.swift`. */
class BranchSheetTest {
    private val noAnswer = SheetListFailure(SheetListFailure.Kind.NO_ANSWER)
    private val signIn = SheetListFailure(SheetListFailure.Kind.SIGN_IN)
    private val many = snapshot(listOf("main") + (1..213).map { "feat/part-$it" })

    private fun snapshot(names: List<String>) =
        RepoBranchesSnapshot("file:///Users/alex/code/ledger-svc", branches = names.map { RepoBranchInfo(it, isCurrentBranch = it == "main") })

    private fun project(worktrees: List<String> = listOf("main")) = ProjectWorkspace(
        id = "ledger-svc",
        name = "ledger-svc",
        pathDisplay = "~/code/ledger-svc",
        workspaceUri = "file:///Users/alex/code/ledger-svc",
        worktrees = worktrees,
    )

    private fun sheet(
        snapshot: RepoBranchesSnapshot? = null,
        project: ProjectWorkspace = project(),
        needsNoComputer: Boolean = false,
        query: String = "",
        shown: Int = 50,
        firstLoadEnded: Boolean = true,
        isRetrying: Boolean = false,
        isAskingForQuery: Boolean = false,
        isOffline: Boolean = false,
        failure: SheetListFailure? = null,
        language: AppLanguage = AppLanguage.ENGLISH,
    ) = BranchSheet.of(
        project, snapshot, needsNoComputer, query, shown, firstLoadEnded, isRetrying, isAskingForQuery, isOffline, failure, "MacBook Pro", language,
    )

    @Test
    fun nothingStoredWaitsAtOnceThenSaysWhy() {
        assertEquals(SheetListState(Body.Loading), sheet(firstLoadEnded = false).list)
        assertEquals(SheetListState(Body.Loading), sheet(firstLoadEnded = false, failure = noAnswer).list, "An old failure doesn't hide a new try")
        assertEquals(SheetListState(Body.Loading), sheet(isRetrying = true, isOffline = true, failure = noAnswer).list)
        assertNull(sheet(firstLoadEnded = false).total)

        fun failed(message: String) = SheetListState(Body.Failed("Couldn’t load branches", message))
        assertEquals(failed("MacBook Pro didn’t answer. You can start on main."), sheet(failure = noAnswer).list)
        assertEquals(failed("MacBook Pro is offline. You can start on main."), sheet(isOffline = true, firstLoadEnded = false).list)
        assertEquals(failed("Sign in again on MacBook Pro, then retry. You can start on main."), sheet(failure = signIn).list)
        assertEquals(
            SheetListState(Body.Failed("无法加载分支", "MacBook Pro 没有回应。可以先从 main 开始。")),
            sheet(failure = noAnswer, language = AppLanguage.ZH_HANS).list,
        )
        assertEquals(
            SheetListState(Body.Failed("无法加载分支", "MacBook Pro 已离线。可以先从 main 开始。")),
            sheet(isOffline = true, language = AppLanguage.ZH_HANS).list,
        )
        assertTrue(sheet(failure = noAnswer).rows.isEmpty())
    }

    @Test
    fun oneBranchIsOneRow() {
        for (one in listOf(sheet(snapshot(listOf("main"))), sheet(), sheet(needsNoComputer = true, firstLoadEnded = false))) {
            assertEquals(listOf("main"), one.rows.map { it.name })
            assertTrue(one.rows.single().isCurrentBranch)
            assertEquals(SheetListState(Body.Content), one.list)
            assertEquals(1, one.total)
        }
        assertEquals(SheetListState(Body.Content), sheet(needsNoComputer = true, isOffline = true, failure = noAnswer).list, "Cloud has no computer to wait for")
    }

    @Test
    fun whatIsStoredShowsAtOnce() {
        val open = sheet(many, firstLoadEnded = false)
        assertEquals(214, open.total)
        assertEquals("main", open.rows.first().name)
        assertEquals(SheetListState(Body.Content, LastRow.Loading), open.list, "More of them come")

        val remembered = sheet(project = project(listOf("main", "feat/a", "Repo default", "")), firstLoadEnded = false)
        assertEquals(listOf("main", "feat/a"), remembered.rows.map { it.name })
        assertEquals(LastRow.Note("All 2 branches"), remembered.list.lastRow)
    }

    @Test
    fun theLastRow() {
        fun last(
            query: String = "", shown: Int = 214, isRetrying: Boolean = false, isAsking: Boolean = false, isOffline: Boolean = false,
            failure: SheetListFailure? = null, language: AppLanguage = AppLanguage.ENGLISH,
        ) = sheet(many, query = query, shown = shown, isRetrying = isRetrying, isAskingForQuery = isAsking, isOffline = isOffline, failure = failure, language = language).list.lastRow

        assertEquals(LastRow.Note("All 214 branches"), last())
        assertEquals(LastRow.Note("共 214 个分支"), last(language = AppLanguage.ZH_HANS))
        assertEquals(LastRow.Loading, last(shown = 200))
        assertEquals(LastRow.Failed("Couldn’t load more"), last(shown = 200, failure = noAnswer), "Said at once, not after the last page")
        assertEquals(LastRow.Note("MacBook Pro is offline"), last(shown = 50, isOffline = true))
        assertEquals(LastRow.Loading, last(shown = 200, failure = noAnswer, isRetrying = true))
        assertEquals(LastRow.Failed("Couldn’t load more"), last(failure = noAnswer))
        assertEquals(LastRow.Failed("无法加载更多"), last(failure = noAnswer, language = AppLanguage.ZH_HANS))
        assertEquals(LastRow.Failed("Sign in again on MacBook Pro, then retry."), last(failure = signIn))
        assertEquals(LastRow.Loading, last(failure = noAnswer, isRetrying = true))
        assertEquals(LastRow.Note("MacBook Pro is offline"), last(isOffline = true, failure = noAnswer))
        assertNull(last(query = "part-1"))
        assertEquals(LastRow.Loading, last(query = "part-1", isAsking = true))
        assertEquals(LastRow.Note("MacBook Pro is offline"), last(query = "part-1", isOffline = true))
    }

    @Test
    fun aQueryNarrowsWhatIsThereThenWaitsForTheComputer() {
        val wt = RepoBranchInfo("fix/clock", worktreePath = "/Users/alex/code/ledger-svc-wt")
        val some = RepoBranchesSnapshot("file:///r", branches = listOf(RepoBranchInfo("main", true), wt, RepoBranchInfo("feat/Clock-face")))
        assertEquals(listOf("fix/clock", "feat/Clock-face"), sheet(some, query = " clock ").rows.map { it.name })
        assertEquals(listOf("fix/clock"), sheet(some, query = "~/code/ledger-svc-wt").rows.map { it.name })
        assertEquals(3, sheet(some, query = "clock").total, "The field keeps counting all")
        assertEquals(SheetListState(Body.Content, LastRow.Loading), sheet(some, query = "payroll", isAskingForQuery = true).list)
        assertEquals(SheetListState(Body.Empty), sheet(some, query = "payroll").list)
    }

    @Test
    fun nothingFitsIsOnlySaidWhenTheComputerWasAsked() {
        fun list(
            isRetrying: Boolean = false, isAsking: Boolean = false, isOffline: Boolean = false,
            failure: SheetListFailure? = null, language: AppLanguage = AppLanguage.ENGLISH,
        ) = sheet(many, query = "payroll", isRetrying = isRetrying, isAskingForQuery = isAsking, isOffline = isOffline, failure = failure, language = language)

        fun failed(message: String) = SheetListState(Body.Failed("Couldn’t load branches", message))
        assertEquals(SheetListState(Body.Empty), list().list)
        assertEquals(failed("MacBook Pro didn’t answer. You can start on main."), list(failure = noAnswer).list)
        assertEquals(failed("MacBook Pro is offline. You can start on main."), list(isOffline = true).list)
        assertEquals(failed("Sign in again on MacBook Pro, then retry. You can start on main."), list(failure = signIn).list)
        assertEquals(
            SheetListState(Body.Failed("无法加载分支", "MacBook Pro 没有回应。可以先从 main 开始。")),
            list(failure = noAnswer, language = AppLanguage.ZH_HANS).list,
        )
        assertEquals(214, list(failure = noAnswer).total, "The field keeps counting all")

        val waits = SheetListState(Body.Content, LastRow.Loading)
        assertEquals(waits, list(isRetrying = true, failure = noAnswer).list, "Retry shows the ring")
        assertEquals(waits, list(isAsking = true, failure = noAnswer).list, "An old failure doesn't hide a new question")
        assertEquals(SheetListState(Body.Empty), sheet(needsNoComputer = true, query = "payroll", failure = noAnswer).list, "Cloud asks nobody")
    }

    @Test
    fun aListThatHasJustComeAnswersTheQuery() {
        val now = 1_790_000_000_000L
        fun asks(fits: Boolean, ageMs: Long?, hasFailed: Boolean = false) =
            BranchSheet.asksForQuery(fits, ageMs?.let { now - it }, hasFailed, now)
        assertFalse(asks(fits = true, ageMs = 29_999))
        assertTrue(asks(fits = true, ageMs = 30_000))
        assertFalse(asks(fits = false, ageMs = 4_999))
        assertTrue(asks(fits = false, ageMs = 5_000), "A branch that nobody has seen may be new")
        assertTrue(asks(fits = true, ageMs = null))
        assertTrue(asks(fits = true, ageMs = now), "0 is no time")
        assertFalse(asks(fits = false, ageMs = null, hasFailed = true), "There is Retry")
    }

    @Test
    fun everyPageIsAskedForOnce() {
        fun pages(lastVisible: (Int) -> Int): List<Int> {
            val asked = mutableListOf(50)
            while (asked.last() < 214) {
                val at = lastVisible(asked.last())
                val next = BranchSheet.nextShown(asked.last(), 214, at)
                if (next == asked.last()) break
                assertEquals(next, BranchSheet.nextShown(next, 214, at), "The same place doesn't ask twice")
                asked += next
            }
            return asked
        }
        assertEquals(listOf(50, 100, 150, 200, 214), pages { it - 10 })
        assertEquals(listOf(50, 100, 150, 200, 214), pages { it - 1 }, "A fast scroll runs into the end of what is there")
        assertEquals(listOf(50), pages { it - 11 })
        assertEquals(214, BranchSheet.nextShown(214, 214, 213))
        assertEquals(50, BranchSheet.nextShown(50, 9, 8))
    }

    @Test
    fun namesAreDrawnInParts() {
        assertEquals(listOf(NamePart("feat/", Look.QUIET), NamePart("rate-limiter/v2", Look.INK)), BranchSheet.nameParts("feat/rate-limiter/v2", ""))
        assertEquals(listOf(NamePart("main", Look.INK)), BranchSheet.nameParts("main", " "))
        assertEquals(
            listOf(NamePart("fix/", Look.QUIET), NamePart("Rate", Look.MATCH), NamePart("-to-", Look.QUIET), NamePart("rate", Look.MATCH)),
            BranchSheet.nameParts("fix/Rate-to-rate", "rate"),
        )
        assertEquals(listOf(NamePart("feat/", Look.QUIET), NamePart("a", Look.INK)), BranchSheet.nameParts("feat/a", "ledger-svc-wt"), "Found by its folder")
        assertEquals("feat/\u200Ba-\u200Bb_\u200Bc.\u200Bd", BranchSheet.breakable("feat/a-b_c.d"))
        assertEquals("main/", BranchSheet.breakable("main/"))
    }

    @Test
    fun timesFollowTheStandard() {
        // Dec 16, 2026, 12:00 UTC
        val now = 1_797_422_400_000L
        fun time(label: String?, asked: Long = now, style: UeTime.Style = UeTime.Style.ROW, language: AppLanguage = AppLanguage.ENGLISH) =
            BranchSheet.time(RepoBranchInfo("feat/a", lastCommitAgeLabel = label), asked, now, 0, language, style)
        assertEquals("12m", time("12m"))
        assertEquals("5h", time("5h"))
        assertEquals("Yesterday", time("1d"))
        assertEquals("3d", time("3d ago"))
        assertEquals("Dec 9", time("7d"))
        assertEquals("Dec 9", time("1w"))
        assertEquals("Nov 16", time("1mo"))
        assertEquals("Dec 16, 2025", time("1y"))
        assertEquals("now", time("now"))
        assertEquals("3 天前", time("3d", language = AppLanguage.ZH_HANS))
        assertEquals("5 hours ago", time("5h", style = UeTime.Style.VOICE))
        assertEquals("1h", time("12m", asked = now - 48 * 60_000), "Stored for 48 minutes")
        assertEquals("12m", time("12m", asked = 0))
        assertEquals("last spring", time("last spring"))
        assertNull(time(null))
        assertNull(time(" "))
    }
}
