package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DuplicateSendPreventionTest {

    @OptIn(ExperimentalEncodingApi::class)
    private fun extractInnerProxyJson(rawJspbBody: ByteArray): JsonObject {
        val outer = Json.parseToJsonElement(rawJspbBody.decodeToString()) as JsonArray
        val b64Payload = (outer[2] as JsonPrimitive).content
        val decoded = Base64.decode(b64Payload).decodeToString()
        return Json.parseToJsonElement(decoded) as JsonObject
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun okProxyCommandResponse(jsonBody: String = "{}"): String {
        val b64 = Base64.encode(jsonBody.encodeToByteArray())
        return """["$b64",[["content-type","application/json"]]]"""
    }

    @Test
    fun cloudRelaySanitizerPreservesClientMessageIdAndDeliveryStrategyAndEmitsStableId() = runTest {
        withContext(Dispatchers.Default) {
            val capturedPayloads = mutableListOf<JsonObject>()
            val apiKey = "AI" + "zaSyDEDUPEVERIFY000000000000000000000"
            val uuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                val unique = req.url.parameters["\$unique"].orEmpty()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$uuid",["demo-mac-main","2.38.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") && unique == "SendUserCascadeMessage" -> {
                        capturedPayloads.add(extractInnerProxyJson(req.body.toByteArray()))
                        respond(
                            content = okProxyCommandResponse(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> respond(
                        content = okProxyCommandResponse(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val host = RemoteHostInstance(
                instanceId = uuid,
                hostname = "demo-mac-main",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$uuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=demo_sapisid; SID=demo_sid",
                relayApiKey = apiKey,
                httpClientOverride = HttpClient(engine),
            )

            // 1. Mid-turn Steer preserves both deliveryStrategy and clientMessageId over Cloud Relay
            client.sendUserCascadeMessage(
                cascadeId = "demo-cid-1",
                message = "steer follow-up",
                deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION,
                clientMessageId = "msg-idemp-kmp-1",
            )
            // 2. Standard turn (UNSPECIFIED) still emits a non-empty clientMessageId and omits UNSPECIFIED strategy
            client.sendUserCascadeMessage(
                cascadeId = "demo-cid-1",
                message = "regular follow-up",
                deliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
            )

            assertEquals(2, capturedPayloads.size)
            assertEquals("msg-idemp-kmp-1", (capturedPayloads[0]["clientMessageId"] as? JsonPrimitive)?.contentOrNull)
            assertEquals(
                "MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION",
                (capturedPayloads[0]["deliveryStrategy"] as? JsonPrimitive)?.contentOrNull,
            )
            val autoClientMsgId = (capturedPayloads[1]["clientMessageId"] as? JsonPrimitive)?.contentOrNull
            assertNotNull(autoClientMsgId, "Standard SendUserCascadeMessage must always include clientMessageId")
            assertTrue(autoClientMsgId.isNotBlank())
            assertNull(capturedPayloads[1]["deliveryStrategy"])
        }
    }

    @Test
    fun retryLastFailedSendReusesExactOriginalClientMessageIdOverCloudRelay() = runTest {
        withContext(Dispatchers.Default) {
            val apiKey = "AI" + "zaSyDEDUPEVERIFY000000000000000000000"
            val uuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val cid = "demo-cid-retry-id"
            val sentClientIds = mutableListOf<String?>()
            var failFirst = true
            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                val unique = req.url.parameters["\$unique"].orEmpty()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$uuid",["demo-mac-main","2.38.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") && unique == "SendUserCascadeMessage" -> {
                        val inner = extractInnerProxyJson(req.body.toByteArray())
                        sentClientIds.add((inner["clientMessageId"] as? JsonPrimitive)?.contentOrNull)
                        if (failFirst) {
                            failFirst = false
                            respond(
                                content = "Gateway Timeout",
                                status = HttpStatusCode.GatewayTimeout,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        } else {
                            respond(
                                content = okProxyCommandResponse(),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond(
                        content = okProxyCommandResponse(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
            }
            val host = RemoteHostInstance(
                instanceId = uuid,
                hostname = "demo-mac-main",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$uuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=demo_sapisid; SID=demo_sid",
                relayApiKey = apiKey,
                httpClientOverride = HttpClient(engine),
            )
            val storage = InMemoryProjectionStorage()
            val chatStore = CascadeChatDomainStore(storage)
            chatStore.setActiveCascade(cid)

            val firstOutcome = chatStore.sendMessage(
                client = client,
                cascadeId = cid,
                message = "retryable cloud prompt",
                isDeviceNetworkReachable = true,
                clientMessageId = "msg-stable-retry-1",
            )
            assertFalse(firstOutcome.dispatchedLive)
            assertFalse(firstOutcome.queuedInOutbox)
            assertEquals("msg-stable-retry-1", chatStore.state.value.lastFailedSendByCascadeId[cid]?.clientMessageId)

            val retryOutcome = chatStore.retryLastFailedSend(
                client = client,
                cascadeId = cid,
                isDeviceNetworkReachable = true,
            )
            assertNotNull(retryOutcome)
            assertTrue(retryOutcome.dispatchedLive)
            assertEquals(listOf<String?>("msg-stable-retry-1", "msg-stable-retry-1"), sentClientIds)
        }
    }

    @Test
    fun offlineOutboxMarksWasDispatchedOnlineOnRetryFailureAndProbesBeforeSecondRetry() = runTest {
        withContext(Dispatchers.Default) {
            val apiKey = "AI" + "zaSyDEDUPEVERIFY000000000000000000000"
            val uuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val cid = "demo-cid-outbox-retry"
            val sentClientIds = mutableListOf<String?>()
            var serverHasCommittedStep = false
            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                val unique = req.url.parameters["\$unique"].orEmpty()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$uuid",["demo-mac-main","2.38.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") && unique == "SendUserCascadeMessage" -> {
                        val inner = extractInnerProxyJson(req.body.toByteArray())
                        sentClientIds.add((inner["clientMessageId"] as? JsonPrimitive)?.contentOrNull)
                        // Simulate server accepting turn right before transport fails with 503
                        serverHasCommittedStep = true
                        respond(
                            content = "Service Unavailable",
                            status = HttpStatusCode.ServiceUnavailable,
                            headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                        )
                    }
                    path.endsWith("/ProxyCommand") && unique == "GetCascadeTrajectorySteps" -> {
                        val rawWire = req.body.toByteArray().decodeToString()
                        if (rawWire.contains("application/proto")) {
                            // Force JSON fallback to verify non-protobuf hosts are also probed cleanly
                            respond(
                                content = "Unsupported Media Type",
                                status = HttpStatusCode.UnsupportedMediaType,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        } else if (serverHasCommittedStep) {
                            val stepsJson = """{"steps":[{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE"},{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"userResponse":"queued while offline"}}]}"""
                            respond(
                                content = okProxyCommandResponse(stepsJson),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = okProxyCommandResponse("""{"steps":[]}"""),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond(
                        content = okProxyCommandResponse(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
            }
            val host = RemoteHostInstance(
                instanceId = uuid,
                hostname = "demo-mac-main",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$uuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=demo_sapisid; SID=demo_sid",
                relayApiKey = apiKey,
                httpClientOverride = HttpClient(engine),
            )
            val storage = InMemoryProjectionStorage()
            val chatStore = CascadeChatDomainStore(storage)
            chatStore.applyLiveSteps(
                cascadeId = cid,
                steps = listOf(
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 0,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                    )
                ),
            )
            storage.enqueueOutbox(
                DurableOutboxEntry(
                    id = "outbox-offline-1",
                    cascadeId = cid,
                    kind = OutboxPayloadKind.USER_MESSAGE,
                    messageText = "queued while offline",
                    stepIndex = 1,
                    clientMessageId = "msg-offline-stable-1",
                    baselineMaxStepIndex = 0,
                    wasDispatchedOnline = false,
                )
            )

            // Retry #1: dispatches once, server accepts step 1 before 503 -> entry stays queued with wasDispatchedOnline = true
            val firstReplay = chatStore.replayPendingOutbox(client = client)
            assertEquals(0, firstReplay)
            assertEquals(listOf<String?>("msg-offline-stable-1"), sentClientIds)
            val persistedAfterFirst = storage.loadPendingOutbox()
            assertEquals(1, persistedAfterFirst.size)
            assertTrue(persistedAfterFirst[0].wasDispatchedOnline, "Failed replay must mark wasDispatchedOnline=true")
            assertEquals("msg-offline-stable-1", persistedAfterFirst[0].clientMessageId)

            // Retry #2: falls back to JSON server probe, sees step 1 already committed, removes outbox without duplicate send!
            val secondReplay = chatStore.replayPendingOutbox(client = client)
            assertEquals(1, secondReplay)
            assertEquals(listOf<String?>("msg-offline-stable-1"), sentClientIds, "Retry #2 must NOT send a duplicate once server has step 1")
            assertTrue(storage.loadPendingOutbox().isEmpty())
        }
    }

    @Test
    fun ambiguousStartCascadeFailuresPromoteToFailedInsteadOfAutoRetrying() = runTest {
        withContext(Dispatchers.Default) {
            val apiKey = "AI" + "zaSyDEDUPEVERIFY000000000000000000000"
            val uuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            var startCalls = 0
            var failureMode = "502"
            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                val unique = req.url.parameters["\$unique"].orEmpty()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$uuid",["demo-mac-main","2.38.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") && unique == "StartCascade" -> {
                        startCalls += 1
                        when (failureMode) {
                            "502" -> respond(
                                content = "Bad Gateway",
                                status = HttpStatusCode.BadGateway,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                            "504-empty" -> respond(
                                content = "",
                                status = HttpStatusCode.GatewayTimeout,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                            "unregistered" -> respond(
                                content = """{"error":{"code":400,"message":"INSTANCE_NOT_REGISTERED"}}""",
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                            else -> throw RuntimeException("The network connection was lost.")
                        }
                    }
                    else -> respond(
                        content = okProxyCommandResponse(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
            }
            val host = RemoteHostInstance(
                instanceId = uuid,
                hostname = "demo-mac-main",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$uuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=demo_sapisid; SID=demo_sid",
                relayApiKey = apiKey,
                httpClientOverride = HttpClient(engine),
            )
            val storage = InMemoryProjectionStorage()
            val chatStore = CascadeChatDomainStore(storage)

            // 1. Ambiguous 502 on StartCascade must NOT queue for 4x background auto-retry
            failureMode = "502"
            val draft502 = "cas-50200001"
            val outcome502 = chatStore.sendMessage(
                client = client,
                cascadeId = draft502,
                message = "poor network 502 prompt",
                isDeviceNetworkReachable = true,
                isOptimisticDraft = true,
            )
            assertFalse(outcome502.dispatchedLive)
            assertFalse(outcome502.queuedInOutbox, "502 on StartCascade must not auto-retry and spawn Untitled Conversations")
            assertTrue(storage.loadPendingOutbox().isEmpty())
            assertNotNull(chatStore.state.value.lastFailedSendByCascadeId[draft502])
            assertEquals(1, startCalls)

            // 2. Empty-body 504 on StartCascade must NOT auto-retry
            failureMode = "504-empty"
            val draft504 = "cas-50400002"
            val outcome504 = chatStore.sendMessage(
                client = client,
                cascadeId = draft504,
                message = "poor network 504 prompt",
                isDeviceNetworkReachable = true,
                isOptimisticDraft = true,
            )
            assertFalse(outcome504.queuedInOutbox, "504 on StartCascade must not auto-retry")
            assertTrue(storage.loadPendingOutbox().isEmpty())
            assertEquals(2, startCalls)

            // 3. Mid-flight connection drop on StartCascade must NOT auto-retry
            failureMode = "drop"
            val draftDrop = "cas-d0000003"
            val outcomeDrop = chatStore.sendMessage(
                client = client,
                cascadeId = draftDrop,
                message = "poor network connection lost prompt",
                isDeviceNetworkReachable = true,
                isOptimisticDraft = true,
            )
            assertFalse(outcomeDrop.queuedInOutbox, "Connection drop on StartCascade must not auto-retry")
            assertTrue(storage.loadPendingOutbox().isEmpty())
            assertEquals(3, startCalls)

            // 4. Confirmed pre-execution INSTANCE_NOT_REGISTERED rejection STILL safely queues in outbox
            failureMode = "unregistered"
            val draftOffline = "cas-0ff00004"
            val outcomeUnreg = chatStore.sendMessage(
                client = client,
                cascadeId = draftOffline,
                message = "host offline prompt",
                isDeviceNetworkReachable = true,
                isOptimisticDraft = true,
            )
            assertTrue(outcomeUnreg.queuedInOutbox, "INSTANCE_NOT_REGISTERED never reached Desktop and must still queue")
            assertEquals(1, storage.loadPendingOutbox().size)
        }
    }

    @Test
    fun replayPersistsAllocatedCascadeIdBeforeSendFailureAndSerializesConcurrentDraftStarts() = runTest {
        withContext(Dispatchers.Default) {
            val apiKey = "AI" + "zaSyDEDUPEVERIFY000000000000000000000"
            val uuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val recordLock = Mutex()
            var startCalls = 0
            var failFirstSend = true
            val sentToCascadeIds = mutableListOf<String>()
            val startEntered = CompletableDeferred<Unit>()
            val releaseSecondDraftStart = CompletableDeferred<Unit>()
            var gateNextStart = false

            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                val unique = req.url.parameters["\$unique"].orEmpty()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$uuid",["demo-mac-main","2.38.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") && unique == "StartCascade" -> {
                        val callNum = recordLock.withLock {
                            startCalls += 1
                            startCalls
                        }
                        val minted = "srv-minted-$callNum"
                        if (gateNextStart) {
                            startEntered.complete(Unit)
                            releaseSecondDraftStart.await()
                        }
                        respond(
                            content = okProxyCommandResponse("""{"cascadeId":"$minted"}"""),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") && unique == "SendUserCascadeMessage" -> {
                        val inner = extractInnerProxyJson(req.body.toByteArray())
                        val targetCid = (inner["cascadeId"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                        val shouldFail = recordLock.withLock {
                            sentToCascadeIds.add(targetCid)
                            if (failFirstSend) {
                                failFirstSend = false
                                true
                            } else {
                                false
                            }
                        }
                        if (shouldFail) {
                            respond(
                                content = "Service Unavailable",
                                status = HttpStatusCode.ServiceUnavailable,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        } else {
                            respond(
                                content = okProxyCommandResponse(),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond(
                        content = okProxyCommandResponse(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
            }
            val host = RemoteHostInstance(
                instanceId = uuid,
                hostname = "demo-mac-main",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$uuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=demo_sapisid; SID=demo_sid",
                relayApiKey = apiKey,
                httpClientOverride = HttpClient(engine),
            )
            val storage = InMemoryProjectionStorage()
            val chatStore = CascadeChatDomainStore(storage)

            // 1. Offline draft replay allocates srv-minted-1, then SendUserCascadeMessage fails with 503.
            //    Allocated cascadeId must persist immediately so Replay #2 reuses srv-minted-1 without a 2nd StartCascade.
            storage.enqueueOutbox(
                DurableOutboxEntry(
                    id = "outbox-draft-replay-1",
                    cascadeId = "cas-aaaa1111",
                    kind = OutboxPayloadKind.USER_MESSAGE,
                    messageText = "first draft prompt",
                    stepIndex = 0,
                    isOptimisticDraft = true,
                    clientMessageId = "msg-draft-1",
                    wasDispatchedOnline = false,
                )
            )
            val replay1 = chatStore.replayPendingOutbox(client = client)
            assertEquals(0, replay1)
            assertEquals(1, startCalls)
            val pendingAfterReplay1 = storage.loadPendingOutbox()
            assertEquals(1, pendingAfterReplay1.size)
            assertEquals("srv-minted-1", pendingAfterReplay1[0].cascadeId)
            assertFalse(pendingAfterReplay1[0].isOptimisticDraft)

            val replay2 = chatStore.replayPendingOutbox(client = client)
            assertEquals(1, replay2)
            assertEquals(1, startCalls, "Replay #2 must reuse persisted srv-minted-1 without calling StartCascade again")
            assertEquals(listOf("srv-minted-1", "srv-minted-1"), sentToCascadeIds)
            assertTrue(storage.loadPendingOutbox().isEmpty())

            // 2. Two concurrent sends on the same optimistic draft serialize StartCascade into a single call
            sentToCascadeIds.clear()
            gateNextStart = true
            val sharedDraft = "cas-bbbb2222"
            val firstSend = async {
                chatStore.sendMessage(
                    client = client,
                    cascadeId = sharedDraft,
                    message = "concurrent prompt A",
                    isDeviceNetworkReachable = true,
                    isOptimisticDraft = true,
                )
            }
            startEntered.await()
            val secondSend = async {
                chatStore.sendMessage(
                    client = client,
                    cascadeId = sharedDraft,
                    message = "concurrent prompt B",
                    isDeviceNetworkReachable = true,
                    isOptimisticDraft = true,
                )
            }
            releaseSecondDraftStart.complete(Unit)
            val outA = firstSend.await()
            val outB = secondSend.await()
            assertTrue(outA.dispatchedLive)
            assertTrue(outB.dispatchedLive)
            assertEquals("srv-minted-2", outA.resolvedCascadeId)
            assertEquals("srv-minted-2", outB.resolvedCascadeId)
            assertEquals(2, startCalls, "Concurrent sends on the same draft must call StartCascade only once")
            assertEquals(listOf("srv-minted-2", "srv-minted-2"), sentToCascadeIds)
        }
    }

    @Test
    fun slowImageUploadSerializesAheadOfFastTextFollowUpOnSameCascadeIncludingDraftMigration() = runTest {
        withContext(Dispatchers.Default) {
            val apiKey = "AI" + "zaSyDEDUPEVERIFY000000000000000000000"
            val uuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val recordLock = Mutex()
            var startCalls = 0
            val deliveredMessages = mutableListOf<Pair<String, String>>()
            val firstImageUploadEntered = CompletableDeferred<Unit>()
            val releaseFirstImageUpload = CompletableDeferred<Unit>()

            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                val unique = req.url.parameters["\$unique"].orEmpty()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$uuid",["demo-mac-main","2.38.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") && unique == "StartCascade" -> {
                        val minted = recordLock.withLock {
                            startCalls += 1
                            "srv-fifo-$startCalls"
                        }
                        respond(
                            content = okProxyCommandResponse("""{"cascadeId":"$minted"}"""),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") && unique == "SendUserCascadeMessage" -> {
                        val inner = extractInnerProxyJson(req.body.toByteArray())
                        val cid = (inner["cascadeId"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                        val firstItemText = ((inner["items"] as? JsonArray)?.firstOrNull() as? JsonObject)
                            ?.get("text")
                            ?.let { (it as? JsonPrimitive)?.contentOrNull }
                        val text = firstItemText
                            ?: (inner["userResponse"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                        val hasMedia = (inner["media"] as? JsonArray)?.isNotEmpty() == true
                        if (hasMedia) {
                            firstImageUploadEntered.complete(Unit)
                            releaseFirstImageUpload.await()
                        }
                        recordLock.withLock {
                            deliveredMessages.add(cid to text)
                        }
                        respond(
                            content = okProxyCommandResponse(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond(
                        content = okProxyCommandResponse(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
            }

            val host = RemoteHostInstance(
                instanceId = uuid,
                hostname = "demo-mac-main",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$uuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=demo_sapisid; SID=demo_sid",
                relayApiKey = apiKey,
                httpClientOverride = HttpClient(engine),
            )
            val storage = InMemoryProjectionStorage()
            val chatStore = CascadeChatDomainStore(storage)
            val draftCid = "cas-f1f00001"
            val photoChip = ComposerAttachmentChip(
                id = "photo-1",
                kind = ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
                label = "photo-1.jpg",
                targetUri = "attachment://photo/1/photo-1.jpg",
                mimeType = "image/jpeg",
                inlinePayload = "dGVzdA==",
            )

            // 1. Send message 1 WITH image on a brand-new draft: StartCascade completes immediately
            //    (allocating srv-fifo-1), then SendUserCascadeMessage blocks simulating slow image upload.
            val imageSend = async {
                chatStore.sendMessage(
                    client = client,
                    cascadeId = draftCid,
                    message = "first message with image",
                    attachments = listOf(photoChip),
                    isDeviceNetworkReachable = true,
                    isOptimisticDraft = true,
                )
            }
            firstImageUploadEntered.await()
            assertTrue(chatStore.hasInFlightSend(draftCid))
            assertTrue(chatStore.hasInFlightSend("srv-fifo-1"))

            // 2. While message 1 is still uploading images, send message 2 WITHOUT images using
            //    the already-migrated server UUID AND message 3 WITHOUT images using the draft ID.
            val textSendOnMigratedId = async(start = CoroutineStart.UNDISPATCHED) {
                chatStore.sendMessage(
                    client = client,
                    cascadeId = "srv-fifo-1",
                    message = "second text-only message",
                    attachments = emptyList(),
                    isDeviceNetworkReachable = true,
                    isOptimisticDraft = false,
                )
            }
            val textSendOnDraftId = async(start = CoroutineStart.UNDISPATCHED) {
                chatStore.sendMessage(
                    client = client,
                    cascadeId = draftCid,
                    message = "third text-only message",
                    attachments = emptyList(),
                    isDeviceNetworkReachable = true,
                    isOptimisticDraft = true,
                )
            }

            // Neither follow-up may overtake the in-flight image upload before its gate releases.
            assertTrue(recordLock.withLock { deliveredMessages.isEmpty() })

            releaseFirstImageUpload.complete(Unit)
            val out1 = imageSend.await()
            val out2 = textSendOnMigratedId.await()
            val out3 = textSendOnDraftId.await()

            assertTrue(out1.dispatchedLive)
            assertTrue(out2.dispatchedLive)
            assertTrue(out3.dispatchedLive)
            assertEquals("srv-fifo-1", out1.resolvedCascadeId)
            assertEquals("srv-fifo-1", out2.resolvedCascadeId)
            assertEquals("srv-fifo-1", out3.resolvedCascadeId)
            assertEquals(1, startCalls, "Only message 1 should call StartCascade")
            assertEquals(
                listOf(
                    "srv-fifo-1" to "first message with image",
                    "srv-fifo-1" to "second text-only message",
                    "srv-fifo-1" to "third text-only message",
                ),
                recordLock.withLock { deliveredMessages.toList() },
                "Text-only follow-ups must wait strictly behind an earlier in-flight image upload",
            )
            assertFalse(chatStore.hasInFlightSend(draftCid))
            assertFalse(chatStore.hasInFlightSend("srv-fifo-1"))
        }
    }

    @Test
    fun textFollowUpNeverLeapfrogsEarlierOutboxImageMessageAndQueuedFlushWaits() = runTest {
        withContext(Dispatchers.Default) {
            val apiKey = "AI" + "zaSyDEDUPEVERIFY000000000000000000000"
            val uuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val recordLock = Mutex()
            var imageUploadFailuresRemaining = 2
            val deliveredMessages = mutableListOf<String>()

            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                val unique = req.url.parameters["\$unique"].orEmpty()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$uuid",["demo-mac-main","2.38.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") && unique == "SendUserCascadeMessage" -> {
                        val inner = extractInnerProxyJson(req.body.toByteArray())
                        val firstItemText = ((inner["items"] as? JsonArray)?.firstOrNull() as? JsonObject)
                            ?.get("text")
                            ?.let { (it as? JsonPrimitive)?.contentOrNull }
                        val text = firstItemText
                            ?: (inner["userResponse"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                        val hasMedia = (inner["media"] as? JsonArray)?.isNotEmpty() == true
                        val failThis = recordLock.withLock {
                            if (hasMedia && imageUploadFailuresRemaining > 0) {
                                imageUploadFailuresRemaining -= 1
                                true
                            } else {
                                deliveredMessages.add(text)
                                false
                            }
                        }
                        if (failThis) {
                            respond(
                                content = "Service Unavailable",
                                status = HttpStatusCode.ServiceUnavailable,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        } else {
                            respond(
                                content = okProxyCommandResponse(),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond(
                        content = okProxyCommandResponse(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
            }

            val host = RemoteHostInstance(
                instanceId = uuid,
                hostname = "demo-mac-main",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$uuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=demo_sapisid; SID=demo_sid",
                relayApiKey = apiKey,
                httpClientOverride = HttpClient(engine),
            )
            val storage = InMemoryProjectionStorage()
            val chatStore = CascadeChatDomainStore(storage)
            val cid = "srv-outbox-fifo-1"
            val photoChip = ComposerAttachmentChip(
                id = "photo-2",
                kind = ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
                label = "photo-2.jpg",
                targetUri = "attachment://photo/2/photo-2.jpg",
                mimeType = "image/jpeg",
                inlinePayload = "dGVzdA==",
            )

            // 1. Message 1 (with image) fails transiently (503) and queues in Durable Outbox.
            val out1 = chatStore.sendMessage(
                client = client,
                cascadeId = cid,
                message = "first outbox image message",
                attachments = listOf(photoChip),
                isDeviceNetworkReachable = true,
                isOptimisticDraft = false,
            )
            assertFalse(out1.dispatchedLive)
            assertTrue(out1.queuedInOutbox)
            assertEquals(1, storage.loadPendingOutbox().size)

            // 2. Message 2 (text-only) sent on the SAME cascade must queue BEHIND message 1 instead of leapfrogging.
            val out2 = chatStore.sendMessage(
                client = client,
                cascadeId = cid,
                message = "second text message behind outbox",
                attachments = emptyList(),
                isDeviceNetworkReachable = true,
                isOptimisticDraft = false,
            )
            assertFalse(out2.dispatchedLive)
            assertTrue(out2.queuedInOutbox)
            assertEquals(2, storage.loadPendingOutbox().size)
            assertTrue(recordLock.withLock { deliveredMessages.isEmpty() })

            // 3. First replay pass: message 1 fails transiently again (503); replay MUST NOT leapfrog message 2!
            val replay1 = chatStore.replayPendingOutbox(client = client)
            assertEquals(0, replay1)
            assertTrue(
                recordLock.withLock { deliveredMessages.isEmpty() },
                "Outbox replay must not deliver message 2 while earlier message 1 on the same cascade is still retrying",
            )
            assertEquals(2, storage.loadPendingOutbox().size)

            // 4. Second replay pass: message 1 succeeds -> message 2 succeeds right after in strict FIFO order.
            val replay2 = chatStore.replayPendingOutbox(client = client)
            assertEquals(2, replay2)
            assertEquals(
                listOf("first outbox image message", "second text message behind outbox"),
                recordLock.withLock { deliveredMessages.toList() },
            )
            assertTrue(storage.loadPendingOutbox().isEmpty())

            // 5. Coordinator queued follow-up flush must NOT fire while an earlier step is queued in outbox,
            //    and OrchestrationAndSideChannelStore.migrateCascadeId rewrites draft-keyed queued items cleanly.
            val coordinator = AntigravityCoreCoordinator(
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                enablePostConnectHydration = false,
            )
            coordinator.isVerificationMode = false
            try {
                val draftCid = "cascade-new-fifo-1"
                coordinator.orchestrationStore.enqueueFollowUp(
                    text = "queued follow-up after draft",
                    cascadeId = draftCid,
                )
                coordinator.orchestrationStore.migrateCascadeId(draftCid, "srv-migrated-99")
                assertEquals(
                    listOf("queued follow-up after draft"),
                    coordinator.orchestrationStore.queuedMessagesFor("srv-migrated-99").map { it.text },
                )

                val queuedStep = CascadeStep(
                    cascadeId = "srv-migrated-99",
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "earlier image message in outbox",
                    isQueuedInOutbox = true,
                )
                coordinator.conversationSyncStore.seedFixtureData(
                    workspaces = emptyList(),
                    projects = emptyList(),
                    summaries = listOf(
                        CascadeSummary(
                            cascadeId = "srv-migrated-99",
                            title = "Queued Outbox Chat",
                            workspaceUri = "file:///Users/dev/sample-repo",
                            status = CortexStepStatus.PENDING,
                            stepCount = 1,
                        )
                    ),
                )
                coordinator.chatStore.setActiveCascade("srv-migrated-99", markLoadingIfEmpty = false)
                coordinator.chatStore.applyLiveSteps("srv-migrated-99", listOf(queuedStep))

                val flushed = coordinator.flushNextQueuedMessageIfIdle(cascadeId = "srv-migrated-99")
                assertNull(flushed, "Queued follow-up must not flush ahead of an outbox-queued message")
                assertEquals(1, coordinator.orchestrationStore.queuedMessagesFor("srv-migrated-99").size)
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun midFlightTunnelSessionClosedDoesNotAutoQueueAndFailedDedupProbeRefusesDuplicateReplay() = runTest {
        withContext(Dispatchers.Default) {
            val apiKey = "AI" + "zaSyDEDUPEVERIFY000000000000000000000"
            val uuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val cid = "existing-probe-failsafe-1"
            val storage = InMemoryProjectionStorage()
            val chatStore = CascadeChatDomainStore(storage)

            // 1. Mid-flight "tunnel session closed" must NOT silently auto-queue into 4x Outbox,
            //    while pre-execution "tunnel not found" may still queue.
            val tunnelClosedErr = dev.antigravity.shared.protocol.AntigravityRpcError.HttpError(
                400,
                """[,[9,"tunnel session closed",[["type.googleapis.com/google.rpc.ErrorInfo",["TUNNEL_UNAVAILABLE","cloudcode-pa.googleapis.com"]]]]]""",
            )
            val tunnelNotFoundErr = dev.antigravity.shared.protocol.AntigravityRpcError.HttpError(
                400,
                """[,[9,"tunnel not found",[["type.googleapis.com/google.rpc.ErrorInfo",["TUNNEL_UNAVAILABLE","cloudcode-pa.googleapis.com"]]]]]""",
            )
            assertFalse(
                chatStore.shouldQueueSendFailureInOutbox(tunnelClosedErr, isDeviceNetworkReachable = true),
                "Mid-flight tunnel session closed must not silently auto-queue into 4x background replay",
            )
            assertFalse(
                chatStore.shouldQueueOptimisticDraftStartFailureInOutbox(tunnelClosedErr, isDeviceNetworkReachable = true),
            )
            assertTrue(
                chatStore.shouldQueueSendFailureInOutbox(tunnelNotFoundErr, isDeviceNetworkReachable = true),
            )

            // 2. When wasDispatchedOnline == true and GetCascadeTrajectorySteps times out with 504,
            //    replayPendingOutbox MUST refuse to blindly re-send a duplicate, and then retire the
            //    outbox entry with 0 sends once the trajectory probe recovers and sees PC's step.
            var stepsReturn504 = true
            var sendCalls = 0
            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                val unique = req.url.parameters["\$unique"].orEmpty()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$uuid",["demo-mac-main","2.38.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") && unique == "GetCascadeTrajectorySteps" -> {
                        val rawWire = req.body.toByteArray().decodeToString()
                        if (stepsReturn504) {
                            respond("Gateway Timeout", HttpStatusCode.GatewayTimeout)
                        } else if (rawWire.contains("application/proto")) {
                            respond(
                                content = "Unsupported Media Type",
                                status = HttpStatusCode.UnsupportedMediaType,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        } else {
                            respond(
                                content = okProxyCommandResponse(
                                    """{"steps":[{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"earlier"}},{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"userResponse":"already received on desktop"}}]}""",
                                ),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.endsWith("/ProxyCommand") && unique == "SendUserCascadeMessage" -> {
                        sendCalls += 1
                        respond(
                            content = okProxyCommandResponse("{}"),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond(
                        content = okProxyCommandResponse("{}"),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
            }
            val host = RemoteHostInstance(
                instanceId = uuid,
                hostname = "demo-mac-main",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$uuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=demo_sapisid; SID=demo_sid",
                relayApiKey = apiKey,
                httpClientOverride = HttpClient(engine),
            )
            storage.enqueueOutbox(
                DurableOutboxEntry(
                    id = "outbox-failsafe-1",
                    cascadeId = cid,
                    kind = OutboxPayloadKind.USER_MESSAGE,
                    messageText = "already received on desktop",
                    stepIndex = 1,
                    clientMessageId = "msg-failsafe-1",
                    baselineMaxStepIndex = 0,
                    wasDispatchedOnline = true,
                ),
            )

            // Tick 1: probe fails with 504 -> MUST NOT call SendUserCascadeMessage!
            val replay1 = chatStore.replayPendingOutbox(client = client)
            assertEquals(0, replay1)
            assertEquals(0, sendCalls, "Failed dedup probe on wasDispatchedOnline entry must NEVER blindly re-send a duplicate")
            assertEquals(1, storage.loadPendingOutbox().size)

            // Tick 2: probe recovers and finds the turn already on Desktop -> retires outbox with 0 sends!
            stepsReturn504 = false
            val replay2 = chatStore.replayPendingOutbox(client = client)
            assertEquals(1, replay2)
            assertEquals(0, sendCalls, "Recovered probe seeing committed turn must retire outbox without sending duplicate")
            assertTrue(storage.loadPendingOutbox().isEmpty())
            client.close()
        }
    }

    @Test
    fun testStopCancelsStuckInFlightSendClearsSendingRestoresDraftAndSkipsOutboxReplay() = runTest {
        withContext(Dispatchers.Default) {
            val uuid = "11111111-2222-3333-4444-555555555555"
            val apiKey = "AI" + "zaSyDemoStopCancelKey00000000000000000"
            val cid = "srv-stop-cancel-1"
            val sendEntered = CompletableDeferred<Unit>()
            val sendHold = CompletableDeferred<Unit>()
            val mutex = Mutex()
            var whenIdleSendCalls = 0
            var normalSendCalls = 0
            var cancelCalls = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val unique = request.url.parameters["\$unique"].orEmpty()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$uuid",["demo-mac-main","2.38.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") && unique == "SendUserCascadeMessage" -> {
                        val inner = extractInnerProxyJson(request.body.toByteArray())
                        val strategy = (inner["deliveryStrategy"] as? JsonPrimitive)?.contentOrNull
                        if (strategy == "MESSAGE_DELIVERY_STRATEGY_WHEN_IDLE") {
                            mutex.withLock { whenIdleSendCalls += 1 }
                            respond(
                                content = okProxyCommandResponse("{}"),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            val callNum = mutex.withLock {
                                normalSendCalls += 1
                                normalSendCalls
                            }
                            if (callNum == 1) {
                                sendEntered.complete(Unit)
                                sendHold.await()
                            }
                            respond(
                                content = okProxyCommandResponse("{}"),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.endsWith("/ProxyCommand") && unique == "CancelCascadeInvocation" -> {
                        mutex.withLock { cancelCalls += 1 }
                        respond(
                            content = "Service Unavailable",
                            status = HttpStatusCode.ServiceUnavailable,
                            headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                        )
                    }
                    else -> respond(
                        content = okProxyCommandResponse("{}"),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
            }

            val storage = InMemoryProjectionStorage()
            val coordinator = AntigravityCoreCoordinator(
                projectionStorage = storage,
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                enablePostConnectHydration = false,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayKey, tlsConfig ->
                    AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayKey,
                        tlsConfig = tlsConfig,
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$uuid",
                sessionCookie = "SAPISID=demo_sapisid; SID=demo_sid",
                hostName = "demo-mac-main",
                relayApiKey = apiKey,
                resolvedInstanceUuid = uuid,
                startSummaryStream = false,
            )
            coordinator.chatStore.selectCascade(cid)
            val screenshot = ComposerAttachmentChip(
                id = "img-stop-1",
                kind = ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
                label = "photo-1.jpg",
                targetUri = "attachment://photo/1/photo-1.jpg",
                mimeType = "image/jpeg",
                byteSize = 2048,
                inlinePayload = "dGVzdA==",
            )

            val sendJob = launch(Dispatchers.Default) {
                runCatching {
                    coordinator.sendMessage(
                        cascadeId = cid,
                        message = "stuck message with photo",
                        attachments = listOf(screenshot),
                        instanceUuidOverride = uuid,
                    )
                }
            }

            withTimeout(5_000L) { sendEntered.await() }
            assertTrue(coordinator.chatStore.hasInFlightSend(cid))
            assertTrue(cid in coordinator.chatStore.state.value.inFlightSendCascadeIds)

            // Queuing a follow-up while send #1 is still in flight must NOT bypass FIFO with WHEN_IDLE.
            coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "queued follow-up")
            delay(50L)
            assertEquals(0, mutex.withLock { whenIdleSendCalls }, "WHEN_IDLE must not overtake an in-flight send")

            // Tapping Stop while network/cancel RPC fails (503) must STILL cancel the stuck send immediately!
            coordinator.stopConversation(cascadeId = cid, instanceUuidOverride = uuid)
            withTimeout(5_000L) { sendJob.join() }

            assertFalse(coordinator.chatStore.hasInFlightSend(cid), "Stop must immediately clear hasInFlightSend")
            assertFalse(cid in coordinator.chatStore.state.value.inFlightSendCascadeIds)
            assertTrue(mutex.withLock { cancelCalls } >= 1)
            assertNull(coordinator.chatStore.state.value.lastFailedSendByCascadeId[cid])
            assertTrue(storage.loadPendingOutbox().isEmpty(), "Cancelled send must not remain in Durable Outbox")
            assertEquals("stuck message with photo", coordinator.chatStore.draftOf(cid).plainText)
            assertEquals(listOf("photo-1.jpg"), coordinator.workspaceStore.state.value.attachedComposerChips.map { it.label })

            // Subsequent send after Stop succeeds immediately without hanging behind send #1.
            val nextOutcome = withTimeout(5_000L) {
                coordinator.sendMessage(
                    cascadeId = cid,
                    message = "fresh retry message",
                    instanceUuidOverride = uuid,
                )
            }
            assertTrue(nextOutcome.dispatchedLive)
            assertFalse(coordinator.chatStore.hasInFlightSend(cid))
            coordinator.close()
        }
    }

    @Test
    fun testHungUnarySendSettlesImmediatelyWhenServerConfirmsClientMessageId() = runTest {
        withContext(Dispatchers.Default) {
            val uuid = "11111111-2222-3333-4444-555555555555"
            val apiKey = "AI" + "zaSyDemoHungEchoKey0000000000000000000"
            val cid = "srv-hung-echo-1"
            val clientMsgId = "msg-hung-echo-1"
            val sendEntered = CompletableDeferred<Unit>()
            val neverReturns = CompletableDeferred<Unit>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val unique = request.url.parameters["\$unique"].orEmpty()
                when {
                    path.endsWith("/ProxyCommand") && unique == "SendUserCascadeMessage" -> {
                        sendEntered.complete(Unit)
                        neverReturns.await()
                        respond(
                            content = okProxyCommandResponse("{}"),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond(
                        content = okProxyCommandResponse("{}"),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
            }

            val storage = InMemoryProjectionStorage()
            val chatStore = CascadeChatDomainStore(
                projectionStorage = storage,
                workDispatcher = Dispatchers.Default,
            )
            val host = RemoteHostInstance(
                instanceId = uuid,
                hostname = "demo-mac-main",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$uuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=demo_sapisid; SID=demo_sid",
                relayApiKey = apiKey,
                httpClientOverride = HttpClient(engine),
            )

            chatStore.selectCascade(cid)
            val sendDeferred = async(Dispatchers.Default) {
                chatStore.sendMessage(
                    client = client,
                    cascadeId = cid,
                    message = "echo settles hung response",
                    clientMessageId = clientMsgId,
                    instanceUuidOverride = uuid,
                )
            }

            withTimeout(5_000L) { sendEntered.await() }
            assertTrue(chatStore.hasInFlightSend(cid))

            // Server confirms our exact clientMessageId via live stream / reopened-chat fetch while HTTP hangs.
            chatStore.applyLiveSteps(
                cascadeId = cid,
                steps = listOf(
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "echo settles hung response",
                        clientMessageId = clientMsgId,
                    ),
                ),
            )

            val outcome = withTimeout(5_000L) { sendDeferred.await() }
            assertTrue(outcome.dispatchedLive, "Hung unary send must settle as dispatchedLive once server echoes clientMessageId")
            assertFalse(chatStore.hasInFlightSend(cid))
            assertTrue(storage.loadPendingOutbox().isEmpty())
            client.close()
        }
    }
}
