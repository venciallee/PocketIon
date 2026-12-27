package dev.antigravity.shared.model

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LaunchPlanTest {
    private val width = 390f
    private val height = 844f

    private fun ring(go: Float?) = LaunchRing(startRadius = 24.6f, startLine = 6.6f, reach = hypot(width, height) / 2f, go = go)

    private fun show(
        isFirst: Boolean = true,
        startedInBackground: Boolean = false,
        isStaged: Boolean = false,
        page: LaunchPage = LaunchPage.HOME,
        reduceMotion: Boolean = false,
    ) = LaunchShow.of(isFirst, startedInBackground, isStaged, page, reduceMotion)

    private fun rows(count: Int) = List(count + 1) { LaunchMark(order = it, x = 40f, y = 80f * it, kind = LaunchMarkKind.DOT) }

    private fun assertNear(expected: Float, actual: Float, within: Float, message: String = "") =
        assertTrue(abs(expected - actual) <= within, "$message: expected $expected, was $actual")

    // ------------------------------------------------------------ what a start shows

    @Test
    fun whatAStartShows() {
        assertEquals(LaunchShow.OPEN, show())
        assertEquals(LaunchShow.OPEN, show(page = LaunchPage.WELCOME))
        assertEquals(LaunchShow.FADE, show(page = LaunchPage.OTHER))
        assertEquals(LaunchShow.FADE, show(reduceMotion = true))
        assertEquals(LaunchShow.NOTHING, show(isFirst = false))
        assertEquals(LaunchShow.NOTHING, show(startedInBackground = true))
        assertEquals(LaunchShow.NOTHING, show(isStaged = true))
        assertEquals(LaunchShow.NOTHING, show(isFirst = false, page = LaunchPage.OTHER, reduceMotion = true))
    }

    @Test
    fun itGoesWithTheStoredData() {
        assertEquals(300f, LaunchPlan.goAt(LaunchShow.OPEN, readyAt = 50f))
        assertEquals(500f, LaunchPlan.goAt(LaunchShow.OPEN, readyAt = 500f))
        assertEquals(800f, LaunchPlan.goAt(LaunchShow.OPEN, readyAt = null))
        assertEquals(800f, LaunchPlan.goAt(LaunchShow.OPEN, readyAt = 2_000f))
        assertEquals(50f, LaunchPlan.goAt(LaunchShow.FADE, readyAt = 50f))
        assertEquals(800f, LaunchPlan.goAt(LaunchShow.FADE, readyAt = null))
    }

    @Test
    fun onlyWhatWaitsGetsAnIon() {
        assertEquals(listOf(0), LaunchPlan.ions(rows(0), LaunchPage.HOME).map { it.order })
        assertEquals(listOf(0, 1), LaunchPlan.ions(rows(1), LaunchPage.HOME).map { it.order })
        assertEquals(listOf(0, 1, 2, 3), LaunchPlan.ions(rows(5).reversed(), LaunchPage.HOME).map { it.order })
        assertTrue(LaunchPlan.ions(rows(5), LaunchPage.WELCOME).isEmpty())
        assertTrue(LaunchPlan.ions(rows(5), LaunchPage.OTHER).isEmpty())
    }

    // ------------------------------------------------------------ the ring

    @Test
    fun theRingIsPressedThenOpensPastTheCorners() {
        val ring = ring(go = 300f)
        assertNear(24.6f, ring.radius(0f), 0.001f)
        assertNear(6.6f, ring.line(0f), 0.001f)
        assertNear(22.14f, ring.radius(240f), 0.001f)
        assertNear(22.14f, ring.radius(300f), 0.001f)
        assertNear(5.94f, ring.line(300f), 0.001f)
        assertNear(hypot(width, height) / 2f + 24f, ring.radius(1_000f), 0.01f)
        assertTrue(ring.line(1_000f) in 1.5f..2f)
        val radii = (300..1_000 step 4).map { ring.radius(it.toFloat()) }
        assertEquals(radii.sorted(), radii)
        assertFalse(LaunchPlan.isOpen(699f))
        assertTrue(LaunchPlan.isOpen(700f))
        assertTrue(LaunchPlan.isDone(1_000f))
    }

    @Test
    fun oneRoundAndTwoHundredDegreesMore() {
        assertNear(0f, LaunchPlan.turn(0f, 300f), 0.001f)
        assertNear(180f, LaunchPlan.turn(180f, 300f), 0.1f)
        assertNear(560f, LaunchPlan.turn(1_000f, 300f), 0.01f)
    }

    @Test
    fun theRingNeverStopsOrJumpsWhereverItGoes() {
        for (go in listOf(300f, 301f, 340f, 420f, 500f, 799f, 800f)) {
            var before = LaunchPlan.turn(0f, null)
            for (ms in 1..(go.toInt() + 700)) {
                val now = LaunchPlan.turn(ms.toFloat(), if (ms <= go) null else go)
                assertTrue(now >= before - 0.01f, "goes back at $ms, go $go")
                assertTrue(now - before < 4f, "jumps at $ms, go $go: ${now - before}")
                if (ms in 60..go.toInt()) assertTrue(now - before > 0.35f, "stands still at $ms, go $go: ${now - before}")
                before = now
            }
        }
        assertNear(360f, LaunchPlan.turn(1_700f, null) - LaunchPlan.turn(800f, null), 0.1f)
    }

    // ------------------------------------------------------------ the ions

    @Test
    fun everyIonEndsAtItsMark() {
        val x = width / 2f
        val y = height / 2f
        val edges = listOf(-x to -y, 0f to -y, x to -y, x to 0f, x to y, 0f to y, -x to y, -x to 0f)
        for (go in listOf(300f, 500f, 800f)) for ((n, edge) in edges.withIndex()) for (ion in 0..3) {
            val ring = ring(go)
            val (markX, markY) = edge
            val lands = ring.landsAt(markX, markY)
            assertTrue(lands > go && lands < go + 700f, "mark $n lands at $lands")
            val scale = LaunchPlan.homeScale(lands - go)
            val last = ring.ion(ion, lands, markX, markY, lands)
            assertNear(markX * scale, last.x, 0.6f, "mark $n, ion $ion, x")
            assertNear(markY * scale, last.y, 0.6f, "mark $n, ion $ion, y")
            assertEquals(0f, ring.ionScale(ion, lands, lands))
        }
    }

    @Test
    fun anIonStaysOnTheRingAndGoesRoundOneWay() {
        val ring = ring(300f)
        val lands = ring.landsAt(-154f, -180f)
        for (ion in 0..3) {
            var before: LaunchPoint? = null
            var way = 0.0
            var ms = 300f
            while (ms <= lands) {
                val now = ring.ion(ion, ms, -154f, -180f, lands)
                assertNear(ring.radius(ms), hypot(now.x, now.y), 0.01f, "off the ring at $ms")
                before?.let {
                    val step = kotlin.math.atan2(it.x * now.y - it.y * now.x, it.x * now.x + it.y * now.y) * 180.0 / kotlin.math.PI
                    assertTrue(step >= -0.01, "goes back at $ms")
                    way += step
                }
                before = now
                ms += 2f
            }
            assertTrue(way in 175.0..540.0, "ion $ion goes $way degrees")
        }
    }

    @Test
    fun theComputersIonWaitsInTheGapAndTheOthersComeAtGo() {
        val waiting = ring(null)
        assertEquals(0f, waiting.ionScale(0, 40f, null))
        assertEquals(1f, waiting.ionScale(0, 180f, null))
        assertEquals(0f, waiting.ionScale(1, 700f, null))
        val start = waiting.waitingIon(0f)
        // The middle of the gap: 52.5 degrees above three o'clock.
        assertNear(24.6f * 0.60876f, start.x, 0.01f)
        assertNear(-24.6f * 0.79335f, start.y, 0.01f)

        val going = ring(500f)
        val still = waiting.waitingIon(500f)
        val leaving = going.ion(0, 500f, -60f, -340f, going.landsAt(-60f, -340f))
        assertNear(still.x, leaving.x, 0.01f)
        assertNear(still.y, leaving.y, 0.01f)
        assertEquals(0f, going.ionScale(2, 500f, 900f))
        assertEquals(1f, going.ionScale(2, 610f, 900f))
        val places = (0..3).map { going.ion(it, 500f, 0f, -300f, 900f) }
        for (a in places.indices) for (b in 0 until a) {
            assertTrue(hypot(places[a].x - places[b].x, places[a].y - places[b].y) > 8f, "ions $a and $b touch")
        }
    }

    @Test
    fun aMarkIsHiddenUntilItsIonIsThere() {
        for (kind in LaunchMarkKind.entries) {
            assertEquals(0f, LaunchPlan.markScale(kind, -1f))
            assertNear(1f, LaunchPlan.markScale(kind, 1_000f), 0.005f)
        }
        assertNear(1f, LaunchPlan.markScale(LaunchMarkKind.DOT, 0f), 0.001f)
        assertNear(1.5f, LaunchPlan.markScale(LaunchMarkKind.DOT, 130f), 0.001f)
        assertNear(1f, LaunchPlan.markScale(LaunchMarkKind.DOT, 260f), 0.001f)
        assertNear(0.35f, LaunchPlan.markScale(LaunchMarkKind.ICON, 0f), 0.001f)
    }

    // ------------------------------------------------------------ Home and the launch picture

    @Test
    fun homeGrowsAndTheLaunchPictureLeaves() {
        assertEquals(0.9f, LaunchPlan.homeScale(100f))
        assertNear(1f, LaunchPlan.homeScale(1_000f), 0.0002f)
        assertEquals(-360f, LaunchPlan.badgeTurn(100f))
        assertEquals(0f, LaunchPlan.badgeTurn(900f))
        assertEquals(1f, LaunchPlan.colour(160f))
        assertEquals(0f, LaunchPlan.colour(320f))
        assertEquals(0f, LaunchPlan.words(140f))
        assertEquals(0f, LaunchPlan.prompt(120f))
        assertEquals(0f, LaunchPlan.disc(170f))
        assertNear(0.9f, LaunchPlan.promptScale(300f, 300f), 0.001f)
        assertNear(0.4f, LaunchPlan.promptScale(420f, 300f), 0.001f)
        assertNear(0.55f, LaunchPlan.discScale(470f, 300f), 0.001f)
        assertEquals(1f, LaunchPlan.fade(0f))
        assertEquals(0f, LaunchPlan.fade(200f))
        assertEquals(0.84f, LaunchPlan.holeClear(sameAppearance = true))
        assertEquals(0.975f, LaunchPlan.holeClear(sameAppearance = false))
    }

    /** The same numbers are in `LaunchPlanTests.swift`: a screen of 390 x 844, a mark 154 left of the middle and 180 above it. */
    @Test
    fun theNumbersOfBothPlatforms() {
        val ring = ring(300f)
        // ms, radius, line, turn, Home, ring of the badge
        val shown = listOf(
            listOf(320f, 23.253f, 5.769f, 373.625f, 0.9f, -360f),
            listOf(400f, 32.044f, 4.803f, 450.483f, 0.9f, -360f),
            listOf(500f, 72.598f, 3.217f, 507.914f, 0.931f, -198.319f),
            listOf(700f, 318.805f, 2.026f, 548.397f, 0.992f, -47.768f),
        )
        for ((ms, radius, line, turn, home, badge) in shown.map { Numbers(it) }) {
            assertNear(radius, ring.radius(ms), 0.02f, "radius at $ms")
            assertNear(line, ring.line(ms), 0.002f, "line at $ms")
            assertNear(turn, LaunchPlan.turn(ms, 300f), 0.02f, "turn at $ms")
            assertNear(home, LaunchPlan.homeScale(ms - 300f), 0.001f, "Home at $ms")
            assertNear(badge, LaunchPlan.badgeTurn(ms - 300f), 0.02f, "badge at $ms")
        }

        val lands = ring.landsAt(-154f, -180f)
        assertNear(633.17f, lands, 0.1f)
        assertNear(721.36f, ring.landsAt(-60f, -340f), 0.1f)
        val places = listOf(25.35f to 7.80f, -24.52f to -10.12f, 12.95f to 23.15f, -10.75f to -24.25f)
        places.forEachIndexed { ion, (x, y) ->
            val at = ring.ion(ion, 360f, -154f, -180f, lands)
            assertNear(x, at.x, 0.05f, "ion $ion, x")
            assertNear(y, at.y, 0.05f, "ion $ion, y")
        }

        assertNear(490.20f, LaunchPlan.turn(650f, null), 0.05f)
        assertNear(547.46f, LaunchPlan.turn(700f, 650f), 0.05f)
        assertNear(702.20f, LaunchPlan.turn(1_350f, 650f), 0.05f)
        assertNear(4.72f, ring(null).waitingIon(650f).x, 0.03f)
        assertNear(21.63f, ring(null).waitingIon(650f).y, 0.03f)
        for ((ms, scale) in listOf(100f to 0.809f, 200f to 1.0788f, 400f to 0.9915f)) {
            assertNear(scale, LaunchPlan.markScale(LaunchMarkKind.ICON, ms), 0.001f, "icon after $ms")
        }
    }

    private data class Numbers(val ms: Float, val radius: Float, val line: Float, val turn: Float, val home: Float, val badge: Float) {
        constructor(all: List<Float>) : this(all[0], all[1], all[2], all[3], all[4], all[5])
    }
}
