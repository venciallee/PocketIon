package dev.antigravity.shared.protocol

import kotlinx.serialization.json.Json
import kotlin.test.*
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeTimelineRow
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.stepSentence

class StepErrorPresentationTest {
    @Test
    fun commandExitAndStepFailureAreIndependent() {
        fun step(status: Int, error: String) = assertNotNull(JsonStepAndSummaryDecoder.decodeJsonStep(
            Json.parseToJsonElement("""{"type":21,"status":$status,"runCommand":{"commandLine":"grep demo","exitCode":1},"error":$error}"""),
            "demo", 1,
        ))
        val done = step(3, "{}")
        assertEquals(1, done.runCommand?.exitCode)
        assertFalse(done.showsStepError)
        assertTrue(step(4, "{}").showsStepError)
        assertTrue(step(4, """{"isBenign":false}""").showsStepError)
        assertFalse(step(4, """{"isBenign":true}""").showsStepError)
        assertFalse(step(4, """{"is_benign":true}""").showsStepError)
        val binary = byteArrayOf(10, 9, 8, 21, 32, 4, -6, 1, 2, 32, 1)
        val parsed = ProtobufStepCodec.decodeStepsResponse(binary, "demo").single()
        assertTrue(parsed.errorIsBenign)
        assertFalse(parsed.showsStepError)
    }

    @Test
    fun mixedExecutionSurvivesSparseUpdates() {
        // Same synthetic wire as Swift. Background at +17s, completed at +100s.
        val bytes = byteArrayOf(10, 77, 8, 21, 32, 3, -30, 1, 12, 10, 10, 103, 104, 32, 112, 114, 32, 118, 105, 101, 119, 42, 56, 10, 6, 8, -128, -30, -49, -86, 6, 66, 6, 8, -118, -30, -49, -86, 6, 98, 5, 114, 117, 110, 45, 97, -14, 1, 12, 99, 104, 101, 99, 107, 32, 115, 116, 97, 116, 117, 115, -6, 1, 15, 67, 104, 101, 99, 107, 105, 110, 103, 32, 115, 116, 97, 116, 117, 115, 10, 92, 8, -124, 1, 32, 3, -30, 8, 27, 18, 25, 26, 23, 10, 21, 75, 105, 108, 108, 101, 100, 32, 116, 97, 115, 107, 32, 49, 48, 109, 32, 116, 105, 109, 101, 114, -94, 9, 8, 66, 6, 8, -111, -30, -49, -86, 6, 42, 44, 10, 6, 8, -118, -30, -49, -86, 6, 66, 6, 8, -28, -30, -49, -86, 6, 98, 5, 114, 117, 110, 45, 97, -14, 1, 0, -6, 1, 15, 67, 104, 101, 99, 107, 105, 110, 103, 32, 115, 116, 97, 116, 117, 115)
        val steps = ProtobufStepCodec.decodeStepsResponse(bytes, "demo")
        assertEquals(2, steps.size)
        val first = steps.first()
        val json = assertNotNull(JsonStepAndSummaryDecoder.decodeJsonStep(Json.parseToJsonElement("""{"type":21,"status":3,"runCommand":{"commandLine":"gh pr view"},"metadata":{"executionId":"run-a","toolSummary":"check status","toolAction":"Checking status","createdAt":{"seconds":1700000000},"completedAt":{"seconds":1700000010}}}"""), "demo", 0))
        assertEquals("run-a", json.executionId)
        assertEquals(json.completedAtEpochMs, first.completedAtEpochMs)
        assertEquals("Checking status", first.toolAction)
        assertEquals("Ran check status", first.stepSentence().text)
        assertEquals(json.stepSentence().text, first.stepSentence().text)
        assertEquals("Killed task 10m timer", steps.last().stepSentence().text)
        val sparse = first.copy(toolSummary = null, executionId = null)
        assertEquals("check status", CascadeStep.selectRicherStep(first, sparse, true).toolSummary)
        val items = CascadeDisplayItem.buildDisplayItems(steps)
        val group = assertIs<CascadeDisplayItem.EvidenceGroup>(items.single())
        assertEquals(17, group.cachedWorkedDurationSeconds)
        val later = first.copy(stepIndex = 2, executionId = "run-b",
            createdAtEpochMs = first.createdAtEpochMs + 600_000, completedAtEpochMs = first.createdAtEpochMs + 602_000)
        val combined = CascadeDisplayItem.buildDisplayItems(steps + later)
        assertEquals(19, assertIs<CascadeDisplayItem.EvidenceGroup>(combined.single()).cachedWorkedDurationSeconds)
        assertEquals("Checking status", first.copy(status = dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS).stepSentence().text)
        val rows = CascadeTimelineRow.flatten(items, setOf(group.id))
        assertEquals(2, rows.size)
        val mixed = assertIs<CascadeTimelineRow.ToolGroup>(rows.last())
        assertEquals(1, mixed.commands)
        assertTrue(mixed.other)
        assertFalse(mixed.expanded)
        assertEquals(4, CascadeTimelineRow.flatten(items, setOf(group.id, mixed.id)).size)
    }
}
