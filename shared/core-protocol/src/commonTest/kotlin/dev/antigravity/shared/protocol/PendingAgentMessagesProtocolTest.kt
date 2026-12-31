package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PendingAgentMessagesProtocolTest {

    private fun encodeVarint(value: Long): ByteArray {
        val out = ArrayList<Byte>(10)
        var v = value.toULong()
        while (true) {
            val b = (v and 0x7FUL).toInt()
            v = v shr 7
            if (v == 0UL) {
                out.add(b.toByte())
                break
            } else {
                out.add((b or 0x80).toByte())
            }
        }
        return out.toByteArray()
    }

    private fun protoVarintField(fieldNumber: Int, value: Long): ByteArray =
        encodeVarint(((fieldNumber shl 3) or 0).toLong()) + encodeVarint(value)

    private fun protoBytesField(fieldNumber: Int, payload: ByteArray): ByteArray =
        encodeVarint(((fieldNumber shl 3) or 2).toLong()) + encodeVarint(payload.size.toLong()) + payload

    private fun protoStringField(fieldNumber: Int, value: String): ByteArray =
        protoBytesField(fieldNumber, value.encodeToByteArray())

    private fun buildUserInputStepProto(text: String, clientMessageId: String? = null): ByteArray {
        val textItem = protoStringField(1, text)
        var userInput = protoStringField(2, text) + protoBytesField(3, textItem)
        if (!clientMessageId.isNullOrEmpty()) {
            userInput += protoStringField(19, clientMessageId)
        }
        // gemini_coder.Step: 1=type(CORTEX_STEP_TYPE_USER_INPUT=14), 4=status(DONE=3), 19=user_input
        return protoVarintField(1, 14) + protoVarintField(4, 3) + protoBytesField(19, userInput)
    }

    private fun buildAgentMessageProto(
        id: String,
        recipient: String,
        text: String,
        deliveryStrategy: Int,
        clientMessageId: String? = null,
        hideFromUser: Boolean = false,
        timestampSeconds: Long = 1_750_000_000L,
    ): ByteArray {
        val stepBytes = buildUserInputStepProto(text = text, clientMessageId = clientMessageId)
        val tsBytes = protoVarintField(1, timestampSeconds)
        var msg = protoStringField(1, id) +
            protoStringField(2, recipient) +
            protoBytesField(6, tsBytes) +
            protoBytesField(9, stepBytes) +
            protoVarintField(13, deliveryStrategy.toLong())
        if (hideFromUser) {
            msg += protoVarintField(11, 1)
        }
        return msg
    }

    @Test
    fun decodeAgentStateUpdateParsesField20PendingSteerAndQueuedMessages() {
        val cid = "conv-sync-1"
        val steerMsg = buildAgentMessageProto(
            id = "srv-steer-1",
            recipient = cid,
            text = "Switch to table-driven tests",
            deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION.protoInt,
            clientMessageId = "cli-steer-1",
        )
        val queuedMsg = buildAgentMessageProto(
            id = "srv-queue-1",
            recipient = cid,
            text = "Then summarize git diff",
            deliveryStrategy = MessageDeliveryStrategy.WHEN_IDLE.protoInt,
            clientMessageId = "cli-queue-1",
        )
        val hiddenMsg = buildAgentMessageProto(
            id = "srv-hidden-1",
            recipient = cid,
            text = "Internal subagent ping",
            deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION.protoInt,
            hideFromUser = true,
        )
        val pendingUpdate = protoVarintField(1, 0) +
            protoVarintField(1, 1) +
            protoVarintField(1, 2) +
            protoBytesField(2, steerMsg) +
            protoBytesField(2, queuedMsg) +
            protoBytesField(2, hiddenMsg) +
            protoVarintField(3, 3)

        val agentStateUpdate = protoStringField(1, cid) +
            protoVarintField(3, 2) + // RUNNING
            protoBytesField(20, pendingUpdate)

        val decoded = ProtobufStepCodec.decodeAgentStateUpdate(agentStateUpdate, cid)
        assertTrue(decoded.hasPendingAgentMessagesUpdate)
        assertEquals(3, decoded.pendingAgentMessagesTotalLength)
        assertEquals(2, decoded.pendingAgentMessages.size)
        assertEquals(listOf(0, 1), decoded.pendingAgentMessagesIndices)

        val first = decoded.pendingAgentMessages[0]
        assertEquals("srv-steer-1", first.id)
        assertEquals("Switch to table-driven tests", first.text)
        assertEquals(MessageDeliveryStrategy.NEXT_INVOCATION, first.deliveryStrategy)
        assertEquals("cli-steer-1", first.clientMessageId)
        assertTrue(first.isSteerNextInvocation)
        assertEquals(CortexStepType.USER_INPUT, first.step?.type)

        val second = decoded.pendingAgentMessages[1]
        assertEquals("srv-queue-1", second.id)
        assertEquals("Then summarize git diff", second.text)
        assertEquals(MessageDeliveryStrategy.WHEN_IDLE, second.deliveryStrategy)
        assertEquals("cli-queue-1", second.clientMessageId)
        assertTrue(second.isQueuedWhenIdle)
    }

    @OptIn(ExperimentalEncodingApi::class)
    @Test
    fun jsonDecoderParsesBase64StepPayloadAndInlineJsonPendingAgentMessages() {
        val cid = "conv-json-1"
        val b64Step = Base64.encode(buildUserInputStepProto("Queued from desktop", "cli-desktop-q1"))
        val frameJson = Json.parseToJsonElement(
            """
            {
              "update": {
                "conversationId": "$cid",
                "status": "CASCADE_RUN_STATUS_RUNNING",
                "pendingAgentMessagesUpdate": {
                  "indices": [0, 1, 2],
                  "totalLength": 3,
                  "pendingAgentMessages": [
                    {
                      "id": "msg-q1",
                      "recipient": "$cid",
                      "deliveryStrategy": "MESSAGE_DELIVERY_STRATEGY_WHEN_IDLE",
                      "stepPayload": "$b64Step"
                    },
                    {
                      "id": "msg-s1",
                      "recipient": "$cid",
                      "deliveryStrategy": "MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION",
                      "content": "Steer from browser"
                    },
                    {
                      "id": "msg-hidden",
                      "recipient": "$cid",
                      "hideFromUser": true,
                      "content": "Hidden system prompt"
                    }
                  ]
                }
              }
            }
            """.trimIndent(),
        ).jsonObject

        val decoded = JsonStepAndSummaryDecoder.decodeAgentStateStepsUpdate(frameJson, cid)
        assertTrue(decoded.hasPendingAgentMessagesUpdate)
        assertEquals(3, decoded.pendingAgentMessagesTotalLength)
        assertEquals(2, decoded.pendingAgentMessages.size)
        assertEquals(listOf(0, 1), decoded.pendingAgentMessagesIndices)

        val q = decoded.pendingAgentMessages[0]
        assertEquals("msg-q1", q.id)
        assertEquals("Queued from desktop", q.text)
        assertEquals("cli-desktop-q1", q.clientMessageId)
        assertTrue(q.isQueuedWhenIdle)

        val s = decoded.pendingAgentMessages[1]
        assertEquals("msg-s1", s.id)
        assertEquals("Steer from browser", s.text)
        assertTrue(s.isSteerNextInvocation)
    }

    @Test
    fun cloudDeleteAgentMessageEncodesConversationIdField1AndMessageIdField2() {
        val encoded = DirectOnePlatformCodec.encodeDeleteAgentMessageRequest(
            conversationId = "projects/demo/conversations/conv-42",
            messageId = "msg-99",
        )
        val expected = protoStringField(1, "projects/demo/conversations/conv-42") +
            protoStringField(2, "msg-99")
        assertTrue(encoded.contentEquals(expected))
    }

    @Test
    fun desktopDeleteAgentMessageSendsMessageIdAndRecipientJson() = runTest {
        var capturedPath: String? = null
        var capturedBody: String? = null
        val engine = MockEngine { req ->
            capturedPath = req.url.encodedPath
            capturedBody = req.body.toByteArray().decodeToString()
            respond(
                content = "{}",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }
        val host = RemoteHostInstance(
            instanceId = "lan-host",
            hostname = "Workstation",
            endpointUrl = "http://127.0.0.1:42100",
            channel = RemoteConnectionChannel.DIRECT_HOST,
        )
        val client = AntigravityKmpRpcClient(
            host = host,
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )
        client.deleteAgentMessage(cascadeId = "cas-desktop-1", messageId = "srv-msg-77")

        assertNotNull(capturedPath)
        assertTrue(capturedPath!!.endsWith("/exa.language_server_pb.LanguageServerService/DeleteAgentMessage"))
        val json = Json.parseToJsonElement(assertNotNull(capturedBody)).jsonObject
        assertEquals("srv-msg-77", json["messageId"]?.jsonPrimitive?.content)
        assertEquals("cas-desktop-1", json["recipient"]?.jsonPrimitive?.content)
    }

    @Test
    fun whenIdleSendNeverStripsDeliveryStrategyOnUnknownFieldOrInvalidEnum() = runTest {
        val capturedBodies = mutableListOf<String>()
        val engine = MockEngine { req ->
            capturedBodies.add(req.body.toByteArray().decodeToString())
            respond(
                content = """{"code":"invalid_argument","message":"proto: unknown field \"deliveryStrategy\""}""",
                status = HttpStatusCode.BadRequest,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }
        val host = RemoteHostInstance(
            instanceId = "lan-legacy-host",
            hostname = "LegacyWorkstation",
            endpointUrl = "http://127.0.0.1:42102",
            channel = RemoteConnectionChannel.DIRECT_HOST,
        )
        val client = AntigravityKmpRpcClient(
            host = host,
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )

        val firstAttempt = runCatching {
            client.sendUserCascadeMessage(
                cascadeId = "cas-legacy-1",
                message = "Queue me safely",
                deliveryStrategy = MessageDeliveryStrategy.WHEN_IDLE,
                clientMessageId = "msg-queued-legacy-1",
            )
        }
        assertTrue(firstAttempt.isFailure, "WHEN_IDLE send must fail instead of retrying without deliveryStrategy")
        assertEquals(1, capturedBodies.size, "Must NOT retry SendUserCascadeMessage with stripped deliveryStrategy")
        assertTrue(capturedBodies[0].contains("MESSAGE_DELIVERY_STRATEGY_WHEN_IDLE"))

        // Subsequent WHEN_IDLE call must fast-fail from capability profile without hitting the wire.
        val secondAttempt = runCatching {
            client.sendUserCascadeMessage(
                cascadeId = "cas-legacy-1",
                message = "Queue me safely again",
                deliveryStrategy = MessageDeliveryStrategy.WHEN_IDLE,
                clientMessageId = "msg-queued-legacy-2",
            )
        }
        assertTrue(secondAttempt.isFailure)
        assertEquals(1, capturedBodies.size, "Subsequent WHEN_IDLE must fast-fail once deliveryStrategy is known unsupported")
    }
}
