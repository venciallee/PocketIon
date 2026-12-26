package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AutomationItem
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

/** What an older app wrote still opens, and a text it stored about a time is not shown again. */
class OldCacheTimesTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun aListWithTheOldTimeTextStillOpens() {
        val old = """{"hostKey":"host:demo","hostname":"demo-mac","updatedAtEpochMs":5,"summaries":[
            {"cascadeId":"c1","title":"Add a test","workspaceUri":"file:///demo","status":"DONE","stepCount":3,
             "updatedAtEpochMs":1773100200000,"relativeTimeLabel":"3w"},
            {"cascadeId":"c2","title":"Fix a test","workspaceUri":"file:///demo","status":"DONE","stepCount":3}]}"""
        val shard = json.decodeFromString<HostProjectionShard>(old)
        assertEquals(listOf(1_773_100_200_000L, 0L), shard.summaries.map { it.updatedAtEpochMs })
        assertEquals(shard, json.decodeFromString<HostProjectionShard>(json.encodeToString(HostProjectionShard.serializer(), shard)))
    }

    @Test
    fun anAutomationWithTheOldTimeTextStillOpens() {
        val old = """{"id":"a1","title":"Nightly","projectSlug":"demo","scheduleSummary":"Daily","section":"SCHEDULED",
            "nextRunText":"Tonight","lastRunText":"Active","recentRuns":[
            {"id":"r1","status":"SUCCEEDED","timestampLabel":"Succeeded · 22h ago","summary":"Done"}]}"""
        val item = json.decodeFromString<AutomationItem>(old)
        assertEquals(0L, item.lastRunAtEpochMs)
        assertEquals(listOf(0L), item.recentRuns.map { it.atEpochMs })
    }
}
