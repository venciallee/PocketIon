package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.CortexStepType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class UrlArtifactDecodingTest {

    private fun encodeVarint(value: ULong): ByteArray {
        var v = value
        val out = mutableListOf<Byte>()
        while (v >= 0x80UL) {
            out.add(((v and 0x7FUL) or 0x80UL).toByte())
            v = v shr 7
        }
        out.add(v.toByte())
        return out.toByteArray()
    }

    private fun encodeLengthField(fieldNumber: Int, payload: ByteArray): ByteArray {
        val tag = ((fieldNumber.toULong() shl 3) or 2UL)
        return encodeVarint(tag) + encodeVarint(payload.size.toULong()) + payload
    }

    private fun encodeVarintField(fieldNumber: Int, value: ULong): ByteArray {
        val tag = (fieldNumber.toULong() shl 3)
        return encodeVarint(tag) + encodeVarint(value)
    }

    @Test
    fun jsonDecoderExtractsUserFacingFlagAndUrlBookmarkFromWriteToFile() {
        val raw = Json.parseToJsonElement(
            """
            {
              "type": "CORTEX_STEP_TYPE_WRITE_TO_FILE",
              "status": "CORTEX_STEP_STATUS_DONE",
              "writeToFile": {
                "targetFile": "/home/user/.gemini/brain/c1/PR #916.url.json",
                "codeContent": "{\"url\":\"https://github.com/demo/repo/pull/916\",\"title\":\"Fix subtitle jump\",\"description\":\"Ready for review\"}",
                "artifactMetadata": {
                  "userFacing": true,
                  "summary": "PR bookmark"
                }
              }
            }
            """.trimIndent(),
        ) as JsonObject

        val step = assertNotNull(JsonStepAndSummaryDecoder.decodeJsonStep(raw, cascadeId = "c1", fallbackIndex = 4))
        assertEquals(CortexStepType.CODE_ACTION, step.type)
        val ca = assertNotNull(step.codeAction)
        assertTrue(ca.isArtifactFile)
        assertEquals(true, ca.isUserFacingArtifact)
        assertTrue(step.isStandaloneUrlArtifactCard)
        val bookmark = assertNotNull(ca.parsedUrlArtifact)
        assertEquals("https://github.com/demo/repo/pull/916", bookmark.url)
        assertEquals("Fix subtitle jump", bookmark.title)
        assertEquals("Ready for review", bookmark.description)

        val passiveRaw = Json.parseToJsonElement(
            """
            {
              "type": "CORTEX_STEP_TYPE_WRITE_TO_FILE",
              "status": "CORTEX_STEP_STATUS_DONE",
              "writeToFile": {
                "TargetFile": "/home/user/.gemini/brain/c1/Docs.url.json",
                "CodeContent": "{\"url\":\"https://example.com/ref\",\"title\":\"Ref\"}",
                "ArtifactMetadata": {
                  "UserFacing": false
                }
              }
            }
            """.trimIndent(),
        ) as JsonObject
        val passiveStep = assertNotNull(JsonStepAndSummaryDecoder.decodeJsonStep(passiveRaw, cascadeId = "c1", fallbackIndex = 5))
        assertEquals(false, passiveStep.codeAction?.isUserFacingArtifact)
        assertFalse(passiveStep.isStandaloneUrlArtifactCard)
    }

    @Test
    fun protobufDecoderExtractsDeepNestedUrlArtifactJson() {
        val path = "/home/user/.gemini/brain/c1/PR #916.url.json"
        val jsonBody = """{"url":"https://github.com/demo/repo/pull/916","title":"PR #916"}"""
        val createFileMsg = encodeLengthField(1, encodeLengthField(1, path.encodeToByteArray())) +
            encodeLengthField(5, jsonBody.encodeToByteArray())
        val actionSpecMsg = encodeLengthField(4, createFileMsg)
        val codeActionMsg = encodeLengthField(1, actionSpecMsg)
        val stepMsg = encodeVarintField(1, 5UL) + // CODE_ACTION
            encodeVarintField(4, 3UL) + // DONE
            encodeLengthField(23, codeActionMsg)
        val responseMsg = encodeLengthField(1, stepMsg)

        val decoded = ProtobufStepCodec.decodeStepsResponse(responseMsg, cascadeId = "c1", startingIndex = 0)
        assertEquals(1, decoded.size)
        val step = decoded.first()
        assertEquals(CortexStepType.CODE_ACTION, step.type)
        val ca = assertNotNull(step.codeAction)
        assertTrue(ca.isArtifactFile)
        assertTrue(ca.isUrlArtifact)
        assertTrue(step.isStandaloneUrlArtifactCard)
        val bookmark = assertNotNull(ca.parsedUrlArtifact)
        assertEquals("https://github.com/demo/repo/pull/916", bookmark.url)
        assertEquals("PR #916", bookmark.title)
    }
}
