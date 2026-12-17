package dev.antigravity.shared.protocol

import kotlinx.serialization.json.Json
import kotlin.test.*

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
}
