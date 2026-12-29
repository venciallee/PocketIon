package dev.antigravity.android

import dev.antigravity.android.ui.home.HomeApprovalMark
import dev.antigravity.android.ui.home.HomeApprovals
import dev.antigravity.android.ui.home.HomeApproveState
import dev.antigravity.android.ui.home.HomeGreetingPath
import dev.antigravity.android.ui.home.HomeListTiming
import dev.antigravity.android.ui.home.HomeReadWave
import dev.antigravity.android.ui.home.homeDotScale
import dev.antigravity.android.ui.home.homeFoldOrder
import dev.antigravity.android.ui.home.homeMarkOfAll
import dev.antigravity.android.ui.home.homeWaitingRows
import dev.antigravity.android.ui.home.mergeAuthoritativeProjects
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeListsAndGreetingUnitTest {

    private fun row(id: String, title: String = id) = CascadeSummary(
        cascadeId = id,
        title = title,
        workspaceUri = "file:///workspace/demo",
        status = CortexStepStatus.WAITING,
        stepCount = 1,
    )

    private fun ids(rows: List<CascadeSummary>) = rows.map { it.cascadeId }

    // ---------------------------------------------------------------- Approve all

    @Test
    fun approvedRowsKeepTheirPlaceUntilTheyLeaveTogether() {
        val approvals = HomeApprovals()
        val all = listOf(row("a"), row("question"), row("b"))
        approvals.begin(ids = setOf("a", "b"), live = all, isBatch = true)
        assertEquals(HomeApproveState.Busy(done = 0, of = 2), approvals.button)
        assertEquals(HomeApprovalMark.BUSY, approvals.markOf("a"))
        assertNull(approvals.markOf("question"))

        // The store takes an approved conversation out of its list at once.
        approvals.answer("a", isApproved = true, isBatch = true)
        val afterFirst = listOf(row("question"), row("b"))
        assertEquals(HomeApproveState.Busy(done = 1, of = 2), approvals.button)
        assertEquals(HomeApprovalMark.THROUGH, approvals.markOf("a"))
        assertEquals(
            listOf("a", "question", "b"),
            ids(homeWaitingRows(approvals.held, approvals.kept, afterFirst)),
        )

        approvals.answer("b", isApproved = true, isBatch = true)
        approvals.finishBatch(isAllApproved = true)
        assertEquals(HomeApproveState.Through, approvals.button)

        val live = listOf(row("question"))
        approvals.release(setOf("a", "b"))
        assertEquals(listOf("question"), ids(homeWaitingRows(approvals.held, approvals.kept, live)))
        // They leave with their checks, and the button keeps its word until they are gone.
        assertEquals(HomeApprovalMark.THROUGH, approvals.markOf("b"))
        assertEquals(HomeApproveState.Through, approvals.button)
        approvals.forget(setOf("a", "b"), isBatch = true)
        assertNull(approvals.markOf("a"))
        assertEquals(HomeApproveState.Idle, approvals.button)
    }

    @Test
    fun aFailedRowStaysAndTheButtonDoesNotSayApproved() {
        val approvals = HomeApprovals()
        val all = listOf(row("a"), row("b"))
        approvals.begin(ids = setOf("a", "b"), live = all, isBatch = true)
        approvals.answer("a", isApproved = true, isBatch = true)
        approvals.answer("b", isApproved = false, isBatch = true)
        assertNull(approvals.markOf("b"))
        assertEquals(HomeApproveState.Busy(done = 2, of = 2), approvals.button)

        approvals.finishBatch(isAllApproved = false)
        assertEquals(HomeApproveState.Idle, approvals.button)
        val live = listOf(row("b"))
        assertEquals(listOf("a", "b"), ids(homeWaitingRows(approvals.held, approvals.kept, live)))
        approvals.release(setOf("a"))
        assertEquals(listOf("b"), ids(homeWaitingRows(approvals.held, approvals.kept, live)))
    }

    @Test
    fun aRetryDoesNotTouchTheButton() {
        val approvals = HomeApprovals()
        approvals.begin(ids = setOf("a"), live = listOf(row("a")), isBatch = false)
        assertFalse(approvals.isBatchRunning)
        assertEquals(HomeApproveState.Idle, approvals.button)
        approvals.answer("a", isApproved = true, isBatch = false)
        assertEquals(HomeApproveState.Idle, approvals.button)
        assertEquals(HomeApprovalMark.THROUGH, approvals.markOf("a"))
    }

    @Test
    fun abortReleasesInterruptedBatchFromBusyAndThroughStates() {
        val approvals = HomeApprovals()
        val all = listOf(row("a"), row("b"))
        approvals.begin(ids = setOf("a", "b"), live = all, isBatch = true)
        assertEquals(HomeApproveState.Busy(done = 0, of = 2), approvals.button)

        approvals.abort(ids = setOf("a", "b"), isBatch = true)
        assertEquals(HomeApproveState.Idle, approvals.button)
        assertTrue(approvals.kept.isEmpty())
        assertTrue(approvals.held.isEmpty())
        assertNull(approvals.markOf("a"))
        assertNull(approvals.markOf("b"))

        // Cancellation during the "Approved" hold also returns the button to Idle.
        approvals.begin(ids = setOf("a"), live = listOf(row("a")), isBatch = true)
        approvals.answer("a", isApproved = true, isBatch = true)
        approvals.finishBatch(isAllApproved = true)
        assertEquals(HomeApproveState.Through, approvals.button)
        approvals.abort(ids = setOf("a"), isBatch = true)
        assertEquals(HomeApproveState.Idle, approvals.button)
        assertTrue(approvals.kept.isEmpty())
        assertNull(approvals.markOf("a"))
    }

    @Test
    fun abortForSingleRetryDoesNotClearAnActiveBatchButton() {
        val approvals = HomeApprovals()
        val all = listOf(row("a"), row("b"))
        approvals.begin(ids = setOf("a"), live = all, isBatch = true)
        approvals.begin(ids = setOf("b"), live = all, isBatch = false)

        approvals.abort(ids = setOf("b"), isBatch = false)
        assertEquals(HomeApproveState.Busy(done = 0, of = 1), approvals.button)
        assertEquals(setOf("a"), approvals.kept)
        assertEquals(HomeApprovalMark.BUSY, approvals.markOf("a"))
        assertNull(approvals.markOf("b"))
    }

    @Test
    fun heldRowsFollowTheStoreForEverythingElse() {
        val held = listOf(row("a", "old title"), row("answered elsewhere"), row("b"))
        val live = listOf(row("new"), row("a", "new title"))
        val shown = homeWaitingRows(held = held, kept = setOf("b"), live = live)
        assertEquals(listOf("a", "b", "new"), ids(shown))
        assertEquals("new title", shown.first().title)
        // Nothing is held: the store's own list, not a copy.
        assertTrue(homeWaitingRows(emptyList(), emptySet(), live) === live)
    }

    @Test
    fun theMoreRowGetsItsCheckOnlyWhenAllOfThemAreThrough() {
        val busy = HomeApprovalMark.BUSY
        val through = HomeApprovalMark.THROUGH
        assertEquals(busy, homeMarkOfAll(listOf(through, busy)))
        assertEquals(through, homeMarkOfAll(listOf(through, through)))
        assertNull(homeMarkOfAll(listOf(through, null)))
        assertNull(homeMarkOfAll(emptyList()))
    }

    // ---------------------------------------------------------------- Mark all read

    @Test
    fun theDotsGoOutFromTheTop() {
        assertEquals(1f, homeDotScale(elapsedMs = 0f, index = 0), 0f)
        assertEquals(1f, homeDotScale(elapsedMs = 150f, index = 0), 0f)
        assertEquals(0f, homeDotScale(elapsedMs = 370f, index = 0), 0.001f)
        // The next one starts 100 ms later.
        assertEquals(1f, homeDotScale(elapsedMs = 250f, index = 1), 0f)
        assertEquals(homeDotScale(200f, 0), homeDotScale(300f, 1), 0.0001f)
        // Three marks: the list leaves 0.9 s after the tap.
        assertEquals(900, HomeListTiming.readMs(3))
    }

    @Test
    fun undoOrNewRowsEndTheReadPicture() {
        val rows = listOf(row("a"), row("b"))
        val wave = HomeReadWave()
        wave.start(rows)
        wave.onStoreRows(rows) // the write has not come back yet
        assertTrue(wave.isRunning)
        wave.onStoreRows(emptyList())
        assertTrue(wave.isRunning)
        wave.onStoreRows(rows) // Undo
        assertFalse(wave.isRunning)

        wave.start(rows)
        wave.onStoreRows(listOf(row("c")))
        assertFalse(wave.isRunning)
    }

    // ---------------------------------------------------------------- folding

    @Test
    fun leavingRowsFoldWhereTheyStood() {
        assertEquals(listOf("a", "b", "c"), homeFoldOrder(listOf("a", "b", "c"), listOf("a", "c")))
        assertEquals(listOf("a", "b", "c"), homeFoldOrder(listOf("a", "b", "c"), listOf("b", "c")))
        assertEquals(listOf("a", "b", "x"), homeFoldOrder(listOf("a", "b"), listOf("a", "x")))
        assertEquals(listOf("a", "b"), homeFoldOrder(listOf("a", "b"), emptyList()))
        assertEquals(listOf("n"), homeFoldOrder(emptyList(), listOf("n")))
        assertEquals(listOf("b", "a"), homeFoldOrder(listOf("a", "b"), listOf("b", "a")))
    }

    // ---------------------------------------------------------------- the greeting

    /** As HomeCanvas builds it, in dp. [way]: how far down the large greeting stands. */
    private fun path(way: Float, hello: Float = 20f, counts: Float = 28f, headline: Float = 80f, air: Float = 60f): HomeGreetingPath {
        val text = hello + counts
        val small = maxOf(40f, text)
        val smallTop = 8f
        val largeTop = smallTop + way
        return HomeGreetingPath(
            edge = 16f,
            largeIcon = 52f,
            smallIcon = 40f,
            largeIconTop = largeTop,
            smallIconTop = smallTop + (small - 40f) / 2,
            smallTextLeft = 70f,
            largeHelloTop = largeTop + 72f,
            smallHelloTop = smallTop + (small - text) / 2,
            textHeight = text,
            largeListsTop = largeTop + 72f + hello + 8f + headline + air,
            smallListsTop = smallTop + small + 10f,
            listsGap = 10f,
        )
    }

    private val steps = (0..400).map { it / 400f }

    @Test
    fun theGreetingStartsAndEndsWhereTheBoardsHaveIt() {
        val path = path(way = 138f)
        assertEquals(1f, path.iconScale(0f), 0f)
        assertEquals(40f / 52f, path.iconScale(1f), 0.0001f)
        assertEquals(16f, path.helloLeft(0f), 0f)
        assertEquals(70f, path.helloLeft(1f), 0f)
        assertEquals(path.largeHelloTop, path.helloTop(0f), 0f)
        assertEquals(path.smallHelloTop, path.helloTop(1f), 0.001f)
        assertEquals(path.largeListsTop, path.listsTop(0f), 0f)
        assertEquals(path.smallListsTop, path.listsTop(1f), 0f)
        // Halfway the icon is halfway, the text is still close to where it was.
        assertEquals((path.largeIconTop + path.smallIconTop) / 2, path.iconTop(0.5f), 0.001f)
        assertTrue(path.helloTop(0.5f) > path.largeHelloTop - (path.largeHelloTop - path.smallHelloTop) * 0.07f)
    }

    @Test
    fun iconTextAndListsNeverTouchOnTheWay() {
        for (way in listOf(0f, 8f, 20f, 40f, 138f, 300f)) {
            for (scale in listOf(1f, 1.3f, 2f)) {
                val hello = 20f * scale
                val counts = 28f * scale
                val path = path(way, hello, counts, headline = 80f * scale, air = 16f)
                steps.forEach { p ->
                    val iconBottom = path.iconTop(p) + 52f * path.iconScale(p)
                    val iconRight = 16f + 52f * path.iconScale(p)
                    val isBelow = path.helloTop(p) >= iconBottom - 0.5f
                    val isBeside = path.helloLeft(p) >= iconRight - 0.5f
                    assertTrue("text runs into the icon: way $way, scale $scale, p $p", isBelow || isBeside)
                    assertTrue(
                        "lists run over the text: way $way, scale $scale, p $p",
                        path.listsTop(p) >= path.helloTop(p) + hello + counts - 0.5f,
                    )
                }
            }
        }
    }

    @Test
    fun theWayHasNoJumps() {
        for (way in listOf(8f, 138f, 300f)) {
            val path = path(way)
            steps.zipWithNext { a, b ->
                assertTrue(path.helloTop(b) <= path.helloTop(a) + 0.001f)
                assertTrue(path.iconTop(b) <= path.iconTop(a) + 0.001f)
                assertTrue("way $way, p $b", path.listsTop(a) - path.listsTop(b) < 9f)
            }
        }
    }

    @Test
    fun theBigLineGoesFirstAndTheCountsComeLast() {
        assertEquals(1f, HomeGreetingPath.headlineAlpha(0f), 0f)
        assertEquals(0f, HomeGreetingPath.headlineAlpha(0.3f), 0.0001f)
        assertEquals(0f, HomeGreetingPath.countsAlpha(0.72f), 0.0001f)
        assertEquals(1f, HomeGreetingPath.countsAlpha(1f), 0f)
    }

    @Test
    fun mergeAuthoritativeProjectsPrefersRenamedSyncedProjectOverStaleWorkspaceEntry() {
        val stableLocalId = "proj-rename-android-1"
        val syncedRenamed = ProjectWorkspace(
            id = "NewApp",
            name = "NewApp",
            pathDisplay = "/Users/dev/workspace/NewApp",
            workspaceUri = "file:///Users/dev/workspace/NewApp",
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "DemoMac",
            activeBranch = "main",
            localProjectId = stableLocalId,
            originInstanceUuid = "host-1",
        )
        val staleWorkspaceEntry = ProjectWorkspace(
            id = "OldApp",
            name = "OldApp",
            pathDisplay = "/Users/dev/workspace/OldApp",
            workspaceUri = "file:///Users/dev/workspace/OldApp",
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "DemoMac",
            activeBranch = "main",
            localProjectId = stableLocalId,
            originInstanceUuid = "host-1",
        )
        val newlyCreatedLocal = ProjectWorkspace(
            id = "FreshRepo",
            name = "FreshRepo",
            pathDisplay = "/Users/dev/workspace/FreshRepo",
            workspaceUri = "file:///Users/dev/workspace/FreshRepo",
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "DemoMac",
            activeBranch = "main",
            localProjectId = "proj-fresh-2",
            originInstanceUuid = "host-1",
        )

        val merged = mergeAuthoritativeProjects(
            syncedProjects = listOf(syncedRenamed),
            workspaceProjects = listOf(staleWorkspaceEntry, newlyCreatedLocal),
        )
        assertEquals(listOf("NewApp", "FreshRepo"), merged.map { it.name })
    }
}
