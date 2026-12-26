package dev.antigravity.android.ui.launch

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.model.LaunchMark
import dev.antigravity.shared.model.LaunchMarkKind
import dev.antigravity.shared.model.LaunchPage
import dev.antigravity.shared.model.LaunchPoint
import dev.antigravity.shared.model.LaunchShow
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.protocol.ConnectionLifecyclePhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/** When the launch picture goes, what it shows on the way and what is left of it, on a clock that the test sets. */
class LaunchMotionTest {
    private var now = 0f

    private fun startOf(
        isFirst: Boolean = true,
        startedInBackground: Boolean = false,
        isStaged: Boolean = false,
        isFromIcon: Boolean = true,
        reduceMotion: Boolean = false,
    ) = LaunchStart(isFirst, startedInBackground, isStaged, isFromIcon, reduceMotion)

    private fun motionOf(start: LaunchStart = startOf()): LaunchMotion? =
        LaunchMotion.of(start, showsMark = true, showsWords = true) { now }?.also { it.measured(PAGE) }

    /** A start from the icon whose launch screen has just gone. */
    private fun running(start: LaunchStart = startOf()): LaunchMotion =
        requireNotNull(motionOf(start)).also { it.start(LaunchPicture(MIDDLE)) }

    /** Frame by frame, 60 a second, until [ms]. */
    private fun LaunchMotion.runTo(ms: Float) {
        while (now < ms) {
            now = minOf(now + 16f, ms)
            tick()
        }
    }

    private fun LaunchMotion.reportComputer(kind: LaunchMarkKind = LaunchMarkKind.DOT, color: Color = Color.Green) =
        report("computer", LaunchMark(0, 150f, 60f, kind), color)

    private fun LaunchMotion.reportRow(order: Int, x: Float = 40f, y: Float = 200f + order * 60f) =
        report("row $order", LaunchMark(order, x, y, LaunchMarkKind.ICON), Color.Yellow)

    private data class Seen(val color: Color, val at: LaunchPoint, val size: Float)

    private fun LaunchMotion.ionsNow(): List<Seen> = buildList {
        forEachIon(drawnMs) { color, at, size -> add(Seen(color, at, size)) }
    }

    // ---------------------------------------------------------------- when it goes

    @Test
    fun `data after 50 ms goes at 300`() {
        val motion = running()
        motion.runTo(50f)
        motion.dataReady()
        motion.runTo(299f)
        assertNull(motion.go)
        assertTrue(motion.isCovering)
        motion.runTo(300f)
        assertEquals(300f, motion.go)
        assertFalse(motion.isCovering)
        assertEquals(LaunchShow.OPEN, motion.show)
    }

    @Test
    fun `data after 500 ms goes at 500`() {
        val motion = running()
        motion.runTo(500f)
        assertTrue(motion.isCovering)
        motion.dataReady()
        motion.tick()
        assertEquals(500f, motion.go)
    }

    @Test
    fun `without data it goes at 800`() {
        val motion = running()
        motion.runTo(799f)
        assertTrue(motion.isCovering)
        motion.runTo(800f)
        assertEquals(800f, motion.go)
        assertEquals(LaunchShow.OPEN, motion.show)
    }

    @Test
    fun `data that was there before the first picture goes at 300`() {
        val motion = requireNotNull(motionOf())
        motion.dataReady()
        motion.runTo(120f)
        motion.start(LaunchPicture(MIDDLE))
        assertEquals("the clock starts when the system's picture goes", 0f, motion.ms)
        assertEquals(0f, motion.readyAt)
        motion.runTo(120f + 300f)
        assertEquals(300f, motion.go)
    }

    @Test
    fun `a frame that comes late does not skip the opening`() {
        val motion = running()
        motion.dataReady()
        motion.runTo(280f)
        now = 700f
        motion.tick()
        assertEquals(700f - 17f, motion.go)
        assertTrue(motion.isHomeMoving)
    }

    // ---------------------------------------------------------------- what it shows

    @Test
    fun `another page on top fades with the data`() {
        val motion = running()
        motion.reportComputer()
        motion.runTo(48f)
        motion.pageChanged(LaunchPage.OTHER)
        assertEquals(LaunchShow.FADE, motion.show)
        assertEquals("the computer isn't on that page", emptyList<Seen>(), motion.ionsNow())
        motion.runTo(100f)
        assertTrue(motion.isCovering)
        assertEquals("the ring goes on turning while it waits", 100f, motion.drawnMs)
        motion.dataReady()
        motion.tick()
        assertEquals(100f, motion.go)
        assertFalse("nothing of Home moves", motion.isHomeMoving)
        motion.runTo(200f)
        assertTrue(motion.overlayAlpha in 0.4f..0.6f)
        motion.runTo(300f)
        assertTrue(motion.isOver)
    }

    /** The same times as in `LaunchMotionTests.swift`. */
    @Test
    fun `another page that comes with the data does not wait for the ring's first round`() {
        val motion = running()
        motion.runTo(100f)
        motion.dataReady()
        motion.pageChanged(LaunchPage.OTHER)
        motion.tick()
        assertEquals(100f, motion.go)
        assertEquals(LaunchShow.FADE, motion.show)
        motion.runTo(300f)
        assertTrue(motion.isOver)
    }

    /** The same times as in `LaunchMotionTests.swift`. */
    @Test
    fun `it opens after all when Home is back before it goes`() {
        val motion = running()
        motion.reportComputer()
        motion.runTo(50f)
        motion.pageChanged(LaunchPage.OTHER)
        motion.runTo(100f)
        motion.pageChanged(LaunchPage.HOME)
        motion.dataReady()
        motion.runTo(299f)
        assertTrue(motion.isCovering)
        assertEquals(listOf(Color.Green), motion.ionsNow().map { it.color })
        motion.runTo(300f)
        assertEquals(300f, motion.go)
        assertEquals(LaunchShow.OPEN, motion.show)
        assertTrue(motion.isHomeMoving)
    }

    @Test
    fun `a start from somewhere else fades from its first frame on`() {
        val motion = requireNotNull(motionOf(startOf(isFromIcon = false)))
        motion.pageChanged(LaunchPage.HOME)
        motion.reportComputer()
        motion.runTo(32f)
        motion.dataReady()
        motion.tick()
        assertEquals(LaunchShow.FADE, motion.show)
        assertEquals(32f, motion.go)
        assertEquals(emptyList<Seen>(), motion.ionsNow())
    }

    @Test
    fun `without animations it is the same fade and the mark stands still`() {
        val motion = running(startOf(reduceMotion = true))
        motion.pageChanged(LaunchPage.HOME)
        motion.reportComputer()
        motion.reportRow(1)
        motion.runTo(90f)
        assertEquals("it neither turns nor is it pressed", 0f, motion.drawnMs)
        assertEquals(emptyList<Seen>(), motion.ionsNow())
        motion.dataReady()
        motion.tick()
        assertEquals(LaunchShow.FADE, motion.show)
        assertEquals(90f, motion.go)
        assertFalse(motion.hasIon("row 1", 1))
        assertEquals(1f, motion.homeScale)
        motion.runTo(290f)
        assertTrue(motion.isOver)
    }

    @Test
    fun `without animations and without data it fades after 800`() {
        val motion = running(startOf(reduceMotion = true))
        motion.runTo(799f)
        assertTrue(motion.isCovering)
        motion.runTo(1_000f)
        assertTrue(motion.isOver)
    }

    @Test
    fun `only the first page of a process that was started for it shows something`() {
        val gate = LaunchGate()
        gate.processStarted(isForPage = true)
        assertNotNull(motionOf(startOf(isFirst = gate.claimFirstPage(), startedInBackground = gate.startedInBackground)))
        assertNull(motionOf(startOf(isFirst = gate.claimFirstPage(), startedInBackground = gate.startedInBackground)))

        val behind = LaunchGate()
        behind.processStarted(isForPage = false)
        assertNull(motionOf(startOf(isFirst = behind.claimFirstPage(), startedInBackground = behind.startedInBackground)))
    }

    @Test
    fun `verify and showcase scenes show nothing`() {
        assertNull(motionOf(startOf(isStaged = true)))
        assertNull(motionOf(startOf(isStaged = true, isFromIcon = false, reduceMotion = true)))
    }

    @Test
    fun `a launch screen without an icon fades and draws no mark`() {
        val motion = requireNotNull(motionOf())
        motion.runTo(32f)
        motion.start(null)
        assertEquals(LaunchShow.FADE, motion.show)
        assertFalse(motion.showsMark)
        motion.dataReady()
        motion.tick()
        assertEquals(0f, motion.go)
        motion.runTo(32f + 200f)
        assertTrue(motion.isOver)
    }

    @Test
    fun `a system that never says its launch screen is gone still ends`() {
        val motion = requireNotNull(motionOf())
        motion.dataReady()
        motion.runTo(799f)
        assertTrue(motion.isCovering)
        assertEquals("the same still picture as the system's", 0f, motion.drawnMs)
        motion.runTo(800f)
        assertEquals(LaunchShow.FADE, motion.show)
        assertFalse(motion.isCovering)
        motion.runTo(1_000f)
        assertTrue(motion.isOver)
    }

    @Test
    fun `a system that says it late has the same picture under its launch screen, and that fades`() {
        listOf(850f, 1_400f).forEach { late ->
            now = 0f
            val motion = requireNotNull(motionOf())
            motion.dataReady()
            motion.runTo(late)
            motion.start(LaunchPicture(MIDDLE, words = WORDS))
            assertTrue(motion.isOverlayShown)
            assertEquals("nothing of Home shows through yet", 1f, motion.overlayAlpha)
            assertEquals(WORDS, motion.picture.words)
            assertTrue(motion.showsMark)
            assertEquals("neither turned nor pressed, like the system's", 0f, motion.drawnMs)
            assertFalse("the page keeps the finger", motion.isCovering)
            assertFalse(motion.isHomeMoving)
            motion.runTo(late + 100f)
            assertTrue(motion.overlayAlpha in 0.4f..0.6f)
            assertEquals(0f, motion.drawnMs)
            motion.runTo(late + 200f)
            assertTrue(motion.isOver)
            motion.start(LaunchPicture(MIDDLE))
            assertTrue("only once", motion.isOver)
        }
    }

    @Test
    fun `after the background a late word of the system changes nothing`() {
        val motion = requireNotNull(motionOf())
        motion.runTo(820f)
        motion.wentToBackground()
        motion.start(LaunchPicture(MIDDLE))
        assertTrue(motion.isOver)
        assertFalse(motion.isOverlayShown)
    }

    @Test
    fun `the words are in the first drawing, before the system has said where they are`() {
        val motion = requireNotNull(motionOf())
        assertEquals(LaunchPicture(MIDDLE, words = WORDS), motion.picture)
        motion.start(LaunchPicture(MIDDLE))
        assertNull("a system that showed none has the last word", motion.picture.words)
        val before12 = requireNotNull(LaunchMotion.of(startOf(), showsMark = true, showsWords = false) { now })
        assertNull(before12.also { it.measured(PAGE) }.picture.words)
    }

    /** Nothing else draws it again: a picture that only fades never looks at the clock. */
    @Test
    fun `a picture that stands still is drawn again with the place and the words the system had`() {
        listOf(LaunchPicture(MIDDLE, words = WORDS), null).forEach { picture ->
            now = 0f
            val motion = requireNotNull(motionOf(startOf(reduceMotion = true)))
            val drawnWith = mutableSetOf<Any>()
            Snapshot.observe(readObserver = { drawnWith += it }) {
                motion.drawnMs
                motion.picture
                motion.showsMark
            }
            val changed = mutableSetOf<Any>()
            Snapshot.observe(writeObserver = { changed += it }) { motion.start(picture) }
            assertTrue("$picture", drawnWith.any { it in changed })
        }
    }

    // ---------------------------------------------------------------- the ions

    @Test
    fun `the first try is open until it has an answer or there is nobody to ask`() {
        val before = ConnectionState()
        assertTrue(before.isFirstTryOpen(isStoreRead = false))
        assertFalse("there is no computer", before.isFirstTryOpen(isStoreRead = true))
        val stored = ConnectionState(hasPairedBackend = true)
        assertTrue(stored.isFirstTryOpen(isStoreRead = true))
        assertTrue(stored.copy(lifecyclePhase = ConnectionLifecyclePhase.Connecting).isFirstTryOpen(isStoreRead = true))
        assertFalse("no network", stored.copy(isDeviceNetworkReachable = false).isFirstTryOpen(isStoreRead = true))
        assertFalse("the cloud has answered", stored.copy(isCloudOnline = true).isFirstTryOpen(isStoreRead = true))
        listOf(ConnectionLifecyclePhase.OnlineIdle, ConnectionLifecyclePhase.OfflineBackoff(0, 1.0)).forEach { phase ->
            assertFalse("$phase", stored.copy(lifecyclePhase = phase).isFirstTryOpen(isStoreRead = true))
        }
    }

    @Test
    fun `no rows, one ion`() {
        val motion = running()
        motion.reportComputer()
        motion.dataReady()
        motion.runTo(304f)
        assertEquals(listOf(Color.Green), motion.ionsNow().map { it.color })
        assertTrue(motion.hasIon("computer", 0))
    }

    @Test
    fun `five rows, four ions, from the top`() {
        val motion = running()
        listOf(4, 2, 5, 1, 3).forEach { motion.reportRow(it) }
        motion.reportComputer()
        motion.dataReady()
        motion.runTo(300f)
        assertEquals(4, motion.ionsNow().size)
        assertEquals(listOf(true, true, true, false, false), (1..5).map { motion.hasIon("row $it", it) })
        assertEquals("a row without an ion is simply there", 1f, motion.markScale("row 4", 4))
        assertEquals("the others wait for theirs", 0f, motion.markScale("row 1", 1))
    }

    @Test
    fun `a row that was scrolled away leaves its ion to the next one`() {
        val motion = running()
        motion.reportComputer()
        (1..4).forEach { motion.reportRow(it) }
        motion.forget("row 1")
        motion.dataReady()
        motion.runTo(300f)
        assertEquals(listOf(false, true, true, true), (1..4).map { motion.hasIon("row $it", it) })
    }

    @Test
    fun `without the computer the rows still get three`() {
        val motion = running()
        (1..5).forEach { motion.reportRow(it) }
        motion.dataReady()
        motion.runTo(300f)
        assertEquals(3, motion.ionsNow().size)
    }

    @Test
    fun `Welcome opens without ions`() {
        val motion = running()
        motion.pageChanged(LaunchPage.WELCOME)
        motion.reportComputer()
        motion.runTo(200f)
        assertEquals(emptyList<Seen>(), motion.ionsNow())
        motion.dataReady()
        motion.runTo(300f)
        assertEquals(LaunchShow.OPEN, motion.show)
        assertEquals(emptyList<Seen>(), motion.ionsNow())
        assertEquals(1f, motion.markScale("computer", 0))
    }

    @Test
    fun `the computer's ion grows in the gap and turns with the ring while it waits`() {
        val motion = running()
        motion.reportComputer()
        motion.runTo(40f)
        assertEquals(0f, motion.ionsNow().single().size)
        motion.runTo(180f)
        val first = motion.ionsNow().single()
        assertEquals(1f, first.size)
        motion.runTo(600f)
        val later = motion.ionsNow().single()
        assertNotEquals(first.at, later.at)
        // Pressed to 90 % it is on the ring of 41.
        assertEquals(36.9f, hypot(later.at.x, later.at.y), 0.05f)
    }

    @Test
    fun `a computer that is only there after the data grows from then on`() {
        val motion = running()
        motion.runTo(400f)
        motion.reportComputer()
        assertEquals(0f, motion.ionsNow().single().size)
        motion.runTo(470f)
        assertTrue(motion.ionsNow().single().size in 0.3f..0.7f)
        motion.runTo(540f)
        assertEquals(1f, motion.ionsNow().single().size)
    }

    @Test
    fun `every ion ends at its mark, in each corner and at the middle of each edge`() {
        val xs = listOf(6f, PAGE.width / 2f, PAGE.width - 6f)
        val ys = listOf(6f, PAGE.height / 2f, PAGE.height - 6f)
        val places = xs.flatMap { x -> ys.map { y -> Offset(x, y) } } - MIDDLE
        assertEquals(8, places.size)
        places.forEach { place ->
            now = 0f
            val motion = running()
            motion.report("mark", LaunchMark(0, place.x, place.y, LaunchMarkKind.DOT), Color.Green)
            motion.dataReady()
            motion.runTo(300f)
            var last: LaunchPoint? = null
            var scale = 1f
            while (motion.markScale("mark", 0) == 0f) {
                last = motion.ionsNow().singleOrNull()?.at ?: last
                scale = motion.homeScale
                now += 0.25f
                motion.tick()
            }
            // Home is still a little smaller than the page then, and the mark with it.
            val mark = (place - MIDDLE) * scale
            val end = requireNotNull(last)
            assertEquals("$place", 0f, hypot(end.x - mark.x, end.y - mark.y), 1.5f)
            assertEquals("the ion is gone when the mark is there", emptyList<Seen>(), motion.ionsNow())
        }
    }

    @Test
    fun `a mark keeps its ion when it changes its look or its row on the way`() {
        val motion = running()
        motion.reportComputer(LaunchMarkKind.ICON, Color.White)
        motion.reportRow(1)
        motion.dataReady()
        motion.runTo(340f)
        // It has connected: another view, the same place.
        motion.report("computer's dot", LaunchMark(0, 999f, 999f, LaunchMarkKind.DOT), Color.Green)
        assertTrue(motion.hasIon("computer's dot", 0))
        assertEquals(Color.Green, motion.ionsNow().first().color)
        // A new ask came in above: the row that had the ion still has it, the new one is simply there.
        assertTrue(motion.hasIon("row 1", 2))
        assertFalse(motion.hasIon("new row", 1))
        assertEquals(1f, motion.markScale("new row", 1))
    }

    // ---------------------------------------------------------------- the end

    private fun LaunchMotion.assertEverythingIsThere() {
        assertEquals(1f, homeScale)
        assertEquals(0f, badgeTurn)
        listOf("computer", "row 1", "row 2", "row 3").forEachIndexed { order, owner ->
            assertFalse(hasIon(owner, order))
            assertEquals(1f, markScale(owner, order))
        }
    }

    private fun opening(): LaunchMotion = running().also { motion ->
        motion.reportComputer()
        (1..3).forEach { motion.reportRow(it) }
        motion.dataReady()
        motion.runTo(300f)
    }

    @Test
    fun `at the end nothing is scaled, turned or hidden`() {
        val motion = opening()
        assertEquals(UeSpec.Motion.Launch.HOME_SCALE, motion.homeScale)
        assertEquals(-360f, motion.badgeTurn)
        motion.runTo(999f)
        assertTrue(motion.isOverlayShown)
        motion.runTo(1_000f)
        assertFalse(motion.isOverlayShown)
        assertTrue("Home still settles", motion.isHomeMoving)
        motion.runTo(1_300f)
        assertTrue(motion.isOver)
        motion.assertEverythingIsThere()
    }

    @Test
    fun `another page after go ends it, and the rest of the picture fades`() {
        val motion = opening()
        motion.runTo(500f)
        motion.pageChanged(LaunchPage.OTHER)
        motion.assertEverythingIsThere()
        assertTrue(motion.isOverlayShown)
        assertFalse(motion.isCovering)
        motion.runTo(600f)
        assertTrue(motion.overlayAlpha in 0.4f..0.6f)
        motion.runTo(700f)
        assertTrue(motion.isOver)
    }

    @Test
    fun `another page after the picture is gone ends it at once`() {
        val motion = opening()
        motion.runTo(1_100f)
        motion.pageChanged(LaunchPage.OTHER)
        assertTrue(motion.isOver)
        motion.assertEverythingIsThere()
    }

    @Test
    fun `going to the background ends all of it at once, at any moment`() {
        listOf(100f, 450f, 1_100f).forEach { moment ->
            now = 0f
            val motion = running()
            motion.reportComputer()
            (1..3).forEach { motion.reportRow(it) }
            motion.dataReady()
            motion.runTo(moment)
            motion.wentToBackground()
            assertTrue(motion.isOver)
            assertFalse(motion.isOverlayShown)
            assertTrue(motion.hasGone)
            motion.assertEverythingIsThere()
        }
    }

    private companion object {
        val PAGE = Size(412f, 915f)
        val MIDDLE = Offset(206f, 457.5f)
        val WORDS = Rect(106f, 775f, 306f, 855f)
    }
}
