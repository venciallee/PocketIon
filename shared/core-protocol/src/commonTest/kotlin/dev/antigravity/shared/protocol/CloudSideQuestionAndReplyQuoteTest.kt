package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CloudSideQuestionAndReplyQuoteTest {

    private fun encodeStringField1(value: String): ByteArray {
        val utf8 = value.encodeToByteArray()
        val out = mutableListOf<Byte>()
        out.add(0x0A.toByte()) // field 1, wire type 2
        var n = utf8.size
        while (n >= 0x80) {
            out.add(((n and 0x7F) or 0x80).toByte())
            n = n ushr 7
        }
        out.add(n.toByte())
        for (b in utf8) out.add(b)
        return out.toByteArray()
    }

    @Test
    fun askSideQuestionCodecEncodesFieldsAndDecodesAnswer() {
        val req = DirectOnePlatformCodec.encodeAskSideQuestionRequest(
            conversationId = "v1/default/conv-123",
            question = "Why a token bucket?",
            modelEnumNumber = 1026,
        )
        val decodedText = req.decodeToString()
        assertTrue(decodedText.contains("v1/default/conv-123"))
        assertTrue(decodedText.contains("Why a token bucket?"))

        val answerBytes = encodeStringField1("It smooths bursts while bounding steady-state rate.")
        assertEquals(
            "It smooths bursts while bounding steady-state rate.",
            DirectOnePlatformCodec.decodeAskSideQuestionResponse(answerBytes),
        )
        assertEquals("", DirectOnePlatformCodec.decodeAskSideQuestionResponse(ByteArray(0)))
    }

    @Test
    fun hostCapabilityKeepsDesktopSideQuestionRegistration() {
        assertEquals(HostCapability.SIDE_QUESTION, HostCapability.capabilityForMethod("SendSideQuestion"))
        assertNull(HostCapability.capabilityForMethod("AskSideQuestion"))
    }

    @Test
    fun cloudSendSideQuestionDispatchesDirectOnePlatformAskSideQuestion() = runTest {
        withContext(Dispatchers.Default) {
            val requestedPaths = mutableListOf<String>()
            val engine = MockEngine { request ->
                requestedPaths.add("${request.url.host}${request.url.encodedPath}")
                if (
                    request.url.host == "aicode.clients6.google.com" &&
                    request.url.encodedPath.endsWith("/google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/AskSideQuestion")
                ) {
                    respond(
                        content = encodeStringField1("Each tenant holds an isolated mutex."),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                } else {
                    respond("", HttpStatusCode.NotFound)
                }
            }
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "cloud-btw-01",
                    hostname = "Cloud",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/cloud-btw-01",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.directCloudRetryBaseDelayMs = 0L

            val answer = client.sendSideQuestion(
                cascadeId = "cas-cloud-1",
                question = "Does sync.Mutex block across tenants?",
                isCloud = true,
            )
            assertEquals("Each tenant holds an isolated mutex.", answer)
            assertTrue(
                requestedPaths.any {
                    it.endsWith("/google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/AskSideQuestion")
                },
                "Expected Cloud /btw to dispatch Direct OnePlatform AskSideQuestion, got: $requestedPaths",
            )
        }
    }

    @Test
    fun cloudSendSideQuestionNeverSwallows401AuthErrors() = runTest {
        withContext(Dispatchers.Default) {
            val engine = MockEngine {
                respond(
                    content = "Unauthorized".encodeToByteArray(),
                    status = HttpStatusCode.Unauthorized,
                    headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                )
            }
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "cloud-btw-401",
                    hostname = "Cloud",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/cloud-btw-401",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.directCloudRetryBaseDelayMs = 0L

            val err = assertFailsWith<AntigravityRpcError> {
                client.sendSideQuestion(
                    cascadeId = "cas-cloud-401",
                    question = "Check auth",
                    isCloud = true,
                )
            }
            assertTrue(
                err is AntigravityRpcError.Unauthorized ||
                    (err is AntigravityRpcError.HttpError && err.statusCode == 401),
                "Expected 401 auth error to surface transparently, got: $err",
            )
        }
    }

    @Test
    fun replyQuoteChipFormatsBlockquoteAndEncodesAsTextItemNeverMedia() {
        val passage = "First line\r\n\r\nSecond line"
        val quoteChip = ComposerAttachmentChip.replyQuote(id = "q-1", text = passage)
        val pictureChip = ComposerAttachmentChip(
            id = "img-1",
            kind = ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
            label = "shot.png",
            mimeType = "image/png",
            inlinePayload = "iVBORw0KGgo=",
        )

        assertTrue(quoteChip.isReplyQuote)
        assertTrue(quoteChip.isInlineTextCard)
        assertTrue(quoteChip.isAboveTextAttachment)
        assertFalse(quoteChip.isPastedText)
        assertEquals("First line\r\n\r\nSecond line", quoteChip.decodedReplyQuote())
        assertEquals("> First line\n>\n> Second line", quoteChip.formattedReplyQuoteBlock())
        assertEquals("> First line\n>\n> Second line", quoteChip.decodedPromptTextItem())
        assertNull(pictureChip.decodedPromptTextItem())

        // JSON Desktop encoder emits leading blockquote text item and never binary media for the quote
        val jsonPayload = AntigravityKmpRpcClient.encodeUserCascadeMessagePayloadItems(
            message = "Can we simplify this?",
            attachments = listOf(quoteChip, pictureChip),
        )
        assertEquals(2, jsonPayload.items.size)
        assertEquals(
            "> First line\n>\n> Second line\n\n",
            jsonPayload.items[0].jsonObject["text"]?.jsonPrimitive?.content,
        )
        assertEquals(
            "Can we simplify this?",
            jsonPayload.items[1].jsonObject["text"]?.jsonPrimitive?.content,
        )
        assertEquals(1, jsonPayload.mediaEntries.size)
        assertEquals("image/png", jsonPayload.mediaEntries[0]["mimeType"]?.jsonPrimitive?.content)

        // Direct Cloud OnePlatform encoder embeds blockquote text and omits quote from binary media
        val cloudBytes = DirectOnePlatformCodec.encodeSendUserCascadeMessageRequest(
            cascadeId = "cas-cloud-1",
            messageText = "Can we simplify this?",
            attachments = listOf(quoteChip),
        )
        val cloudText = cloudBytes.decodeToString()
        assertTrue(cloudText.contains("> First line\n>\n> Second line"))
        assertTrue(cloudText.contains("Can we simplify this?"))
        assertFalse(cloudText.contains("text/plain"))
    }
}
