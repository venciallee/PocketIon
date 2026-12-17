package dev.antigravity.shared.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

class ChatOpenTimelineTest {
    @Test
    fun selectionMeasuresPreloadAndFirstVisibleRowOnlyOnce() {
        val clock = TestTimeSource()
        val timeline = ChatOpenTimeline(clock)
        timeline.mark("private-chat", "select")
        timeline.mark("private-chat", "preloadWait")
        clock += 20804.milliseconds
        timeline.mark("private-chat", "preloadEmpty")
        timeline.mark("private-chat", "sync")
        timeline.mark("other", "visible")
        timeline.mark("private-chat", "secret")
        clock += 9549.milliseconds
        timeline.mark("private-chat", "visible")
        clock += 6447.milliseconds
        timeline.mark("private-chat", "visible")
        val line = timeline.report()
        assertTrue(line.endsWith("preloadWait@0 preloadEmpty@20804 sync@20804 visible@30353"), line)
        assertFalse(line.contains("private-chat") || line.contains("secret"))
        repeat(6) { timeline.mark("demo-$it", "select") }
        assertEquals(4, timeline.report().lines().size)
    }
}
