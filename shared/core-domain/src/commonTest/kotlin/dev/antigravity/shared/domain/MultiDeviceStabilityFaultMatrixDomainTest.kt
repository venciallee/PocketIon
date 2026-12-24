package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandInteractionSpec
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.DeviceHealthState
import dev.antigravity.shared.protocol.HostBusinessSyncState
import dev.antigravity.shared.protocol.HostSyncHealth
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.RelayInstanceStatus
import dev.antigravity.shared.protocol.SmartHeartbeatCoordinator
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Domain-level multi-device fault-matrix regression suite (P0-1, P0-2, P0-3, P0-5, P1).
 * Reproduces cross-device contamination, coalesced failure overcounting, selected-vs-active
 * diagnostics mismatch, outbox cross-host leakage, and unvalidated stale approvals.
 */
class MultiDeviceStabilityFaultMatrixDomainTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun buildCoordinatorWithEngine(
        engine: MockEngine,
    ): AntigravityCoreCoordinator = AntigravityCoreCoordinator(
        autoPreloadConversations = false,
        enableForegroundHeartbeatLoop = false,
        enablePostConnectHydration = false,
        clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
            AntigravityKmpRpcClient(
                host = host,
                csrfToken = csrf,
                sessionCookie = cookie,
                authUser = authUser,
                resolvedInstanceUuid = resolvedUuid,
                relayApiKey = relayApiKey,
                tlsConfig = tlsConfig,
                httpClientOverride = HttpClient(engine),
            )
        },
    )

    @Test
    fun displayStatusUsesSelectedHostAndWaitsForBusinessEvidence() {
        val a = RemoteHostInstance(instanceId = "a", hostname = "Desktop", channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://example.invalid/r/a", isOnline = true)
        val b = a.copy(instanceId = "b")
        val scope = AgentsHostFilterScope.LocalHost("b", "Desktop")
        val state = ConnectionState(hasPairedBackend = true, activeHost = a, isConnected = true,
            knownHosts = listOf(a, b), selectedHostScope = scope, isCloudOnline = true)
        val data = mapOf("a" to HostSyncHealth("a", syncState = HostBusinessSyncState.FRESH))
        assertEquals(HostBusinessSyncState.SYNCING, state.displaySyncState(scope, data))
        for (value in listOf(HostBusinessSyncState.FRESH, HostBusinessSyncState.STALE, HostBusinessSyncState.UNAVAILABLE)) {
            val health = data + ("b" to HostSyncHealth("b", syncState = value, lastFailureReason = "test"))
            assertEquals(value, state.displaySyncState(scope, health))
            assertEquals(HostBusinessSyncState.FRESH, state.displaySyncState(AgentsHostFilterScope.LocalHost("a", "Desktop"), health))
            assertEquals(HostBusinessSyncState.UNAVAILABLE, state.copy(isDeviceNetworkReachable = false).displaySyncState(scope, health))
        }
    }

    @Test
    fun droppedTunnelShowsReconnectingEvenWhenTheHostListAlreadySaysOffline() {
        val a = RemoteHostInstance(instanceId = "a", hostname = "Desktop A", channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://example.invalid/r/a", isOnline = true)
        val scope = AgentsHostFilterScope.LocalHost("a", "Desktop A")
        val online = ConnectionState(hasPairedBackend = true, activeHost = a, isConnected = true, knownHosts = listOf(a),
            selectedHostScope = scope, isCloudOnline = true,
            availableRelayInstances = listOf(RelayInstanceInfo(uuid = "a", name = "Desktop A", status = RelayInstanceStatus.CONNECTED)))
        val listedOffline = online.copy(isConnected = false, activeHost = a.copy(isOnline = false), knownHosts = listOf(a.copy(isOnline = false)),
            availableRelayInstances = online.availableRelayInstances.map { it.copy(status = RelayInstanceStatus.DISCONNECTED) })
        val lost = HostSyncHealth("a", syncState = HostBusinessSyncState.UNAVAILABLE, lastFailureReason = "tunnel-unavailable", reconnecting = true)

        for (state in listOf(online, listedOffline)) {
            for (shown in listOf(scope, AgentsHostFilterScope.AllHosts)) {
                assertEquals(HostBusinessSyncState.RECONNECTING, state.displaySyncState(shown, mapOf("a" to lost)))
            }
            val offline = mapOf("a" to lost.copy(reconnecting = false))
            assertEquals(HostBusinessSyncState.UNAVAILABLE, state.displaySyncState(scope, offline))
            // Without a network or a sign-in there is nothing to reconnect to.
            assertEquals(HostBusinessSyncState.UNAVAILABLE, state.copy(isDeviceNetworkReachable = false).displaySyncState(scope, mapOf("a" to lost)))
            assertEquals(HostBusinessSyncState.UNAVAILABLE, state.copy(requiresCloudSignIn = true).displaySyncState(scope, mapOf("a" to lost)))
        }
    }

    @Test
    fun p0_1_selectedHostAFailureNeverMarksHealthyActiveHostBOfflineAndReportsSelectedTargetFirst() = runTest {
        withContext(Dispatchers.Default) {
            val hostAUuid = "host-a-uuid"
            val hostBUuid = "host-b-uuid"
            var hostAOnline = true

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> {
                        val statusA = if (hostAOnline) 1 else 2
                        respond(
                            content = """[[["$hostBUuid",["Mac-B","2.35.0",true],1,[1740000000,0]],["$hostAUuid",["Mac-A","2.35.0",true],$statusA,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val target = (arr[0] as JsonPrimitive).content
                        if (target == hostAUuid && !hostAOnline) {
                            respond(
                                content = """{"error":{"code":503,"message":"INSTANCE_NOT_REGISTERED: tunnel unavailable"}}""",
                                status = HttpStatusCode.ServiceUnavailable,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        } else {
                            val b64 = """{"workspaceInfos":[],"trajectorySummaries":{}}""".encodeToByteArray().toByteString().base64()
                            respond(
                                content = """["$b64",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = buildCoordinatorWithEngine(engine)
            try {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$hostBUuid",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                    strictTargetMatch = false,
                )
                coordinator.connectionStore.heartbeatArbiter.recordTargetBusinessEvidence(hostId = hostBUuid)
                coordinator.connectionStore.heartbeatArbiter.recordTargetBusinessEvidence(hostId = hostAUuid)

                // User selects Host A while underlying activeHost is Host B, then Host A's tunnel drops.
                coordinator.connectionStore.selectHostScope(AgentsHostFilterScope.LocalHost(hostAUuid, "Mac-A"))
                hostAOnline = false

                runCatching {
                    coordinator.probeHostReachability(
                        allowCrossHostFallback = false,
                        verifyEndToEnd = true,
                        deferOfflineTransition = false,
                    )
                }

                val connAfter = coordinator.connectionStore.state.value
                val hostBAfter = connAfter.knownHosts.firstOrNull { it.instanceId == hostBUuid }
                val hostAAfter = connAfter.knownHosts.firstOrNull { it.instanceId == hostAUuid }

                assertEquals(true, hostBAfter?.isOnline, "Healthy Host B must remain online when selected Host A fails")
                assertEquals(false, hostAAfter?.isOnline, "Selected Host A must be marked offline")

                val report = coordinator.connectionDiagnosticsReport()
                val selectedTag = SmartHeartbeatCoordinator.anonymizeHostTag(hostAUuid)
                val activeTag = SmartHeartbeatCoordinator.anonymizeHostTag(hostBUuid)
                assertTrue(
                    report.contains("selected=$selectedTag"),
                    "Diagnostics must explicitly report selected target ID ($selectedTag):\n$report",
                )
                assertTrue(
                    report.contains("active=$activeTag"),
                    "Diagnostics must explicitly report active host ID ($activeTag):\n$report",
                )
                val idxSelected = report.indexOf("host=$selectedTag")
                val idxActive = report.indexOf("host=$activeTag")
                assertTrue(
                    idxSelected in 0 until idxActive,
                    "Diagnostics must list selected target ($selectedTag) BEFORE other devices ($activeTag):\n$report",
                )

                // A background all-host refresh must not persist the healthy sibling as the user's local choice.
                coordinator.connectionStore.selectHostScope(AgentsHostFilterScope.LocalHost(hostBUuid, "Mac-B"))
                coordinator.connectionStore.syncRelayInstances(
                    instances = listOf(
                        RelayInstanceInfo(hostBUuid, "Mac-B", status = RelayInstanceStatus.DISCONNECTED),
                        RelayInstanceInfo(hostAUuid, "Mac-A", status = RelayInstanceStatus.CONNECTED),
                    ),
                    succeededInstanceUuids = listOf(hostAUuid),
                    allowCrossHostPromotion = true,
                )
                val pinned = coordinator.connectionState.value
                assertEquals(AgentsHostFilterScope.LocalHost(hostBUuid, "Mac-B"), pinned.selectedHostScope)
                assertEquals(hostBUuid, pinned.activeHost?.instanceId)
                assertFalse(pinned.isHostScopeOnline())
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun p0_1_listFailureDoesNotVoteAgainstDesktopAcrossConcurrentWaiters() = runTest {
        withContext(Dispatchers.Default) {
            val hostAUuid = "host-coalesce-a"
            val hostBUuid = "host-coalesce-b"
            var failList = false
            var failCalls = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") && failList -> {
                        failCalls += 1
                        delay(80L)
                        respond(
                            content = """{"error":{"code":504,"message":"Gateway Timeout"}}""",
                            status = HttpStatusCode.GatewayTimeout,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostBUuid",["Mac-B","2.35.0",true],1,[1740000000,0]],["$hostAUuid",["Mac-A","2.35.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val b64 = """{"workspaceInfos":[],"trajectorySummaries":{}}""".encodeToByteArray().toByteString().base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val coordinator = buildCoordinatorWithEngine(engine)
            try {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$hostAUuid",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                    strictTargetMatch = false,
                )
                coordinator.connectionStore.selectHostScope(AgentsHostFilterScope.LocalHost(hostAUuid, "Mac-A"))
                coordinator.connectionStore.heartbeatArbiter.recordTargetBusinessEvidence(hostId = hostAUuid)
                failList = true

                // 3 concurrent callers probe Host A simultaneously and receive the same 504 failure.
                coroutineScope {
                    listOf(1, 2, 3).map {
                        async {
                            runCatching {
                                coordinator.probeHostReachability(
                                    allowCrossHostFallback = false,
                                    verifyEndToEnd = true,
                                    deferOfflineTransition = true,
                                )
                            }
                        }
                    }.awaitAll()
                }

                val snapA = coordinator.connectionStore.heartbeatArbiter.hostSnapshot(hostAUuid)
                assertEquals(1, failCalls, "3 concurrent compatible probes must coalesce to 1 underlying call")
                assertEquals(0, snapA.consecutiveTransientE2eFailures, "A failed device list did not contact Desktop")
                assertEquals(DeviceHealthState.ONLINE, snapA.healthState)
                assertEquals("discovery-backoff", coordinator.evaluateSmartHeartbeatDecision().triggerReason)
                repeat(2) {
                    val outcome = runCatching {
                        coordinator.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = true)
                    }
                    assertTrue(outcome.isFailure, "Do not hide an unsuccessful discovery as a healthy probe")
                }
                val after = coordinator.connectionStore.heartbeatArbiter.hostSnapshot(hostAUuid)
                assertEquals(0, after.consecutiveIndependentE2eFailures)
                assertEquals(DeviceHealthState.ONLINE, after.healthState)
                failList = false
                assertTrue(coordinator.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = true).isSelectedHostOnline)
                assertFalse(coordinator.evaluateSmartHeartbeatDecision().triggerReason == "discovery-backoff")
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun p0_5_outboxMessageQueuedForOfflineHostANeverReplaysOntoOnlineHostB() = runTest {
        withContext(Dispatchers.Default) {
            val hostAUuid = "host-outbox-a"
            val hostBUuid = "host-outbox-b"
            val sendTargets = mutableListOf<String>()
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostBUuid",["Mac-B","2.35.0",true],1,[1740000000,0]],["$hostAUuid",["Mac-A","2.35.0",true],2,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val target = (arr[0] as JsonPrimitive).content
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        if (method == "SendUserCascadeMessage") {
                            sendTargets.add(target)
                        }
                        if (target == hostAUuid) {
                            respond(
                                content = """{"error":{"code":503,"message":"INSTANCE_NOT_REGISTERED"}}""",
                                status = HttpStatusCode.ServiceUnavailable,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        } else {
                            val b64 = """{"workspaceInfos":[],"trajectorySummaries":{}}""".encodeToByteArray().toByteString().base64()
                            respond(
                                content = """["$b64",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = buildCoordinatorWithEngine(engine)
            try {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$hostBUuid",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                    strictTargetMatch = false,
                )
                val cidOnA = "cas-on-host-a"
                coordinator.conversationSyncStore.upsertSummary(
                    CascadeSummary(
                        cascadeId = cidOnA,
                        title = "Host A Task",
                        status = CortexStepStatus.DONE,
                        workspaceUri = "file:///Users/dev/demo-a",
                        stepCount = 2,
                        originInstanceUuid = hostAUuid,
                        originHostName = "Mac-A",
                    ),
                )
                coordinator.chatStore.setActiveCascade(cidOnA)

                // Caller omits instanceUuidOverride (real UI call relying on summary origin).
                runCatching {
                    coordinator.sendMessage(
                        cascadeId = cidOnA,
                        message = "Run tests on Mac-A",
                        instanceUuidOverride = null,
                    )
                }

                // Trigger outbox replay while Host B is online and Host A is offline.
                coordinator.replayPendingOutboxNow()

                assertFalse(
                    hostBUuid in sendTargets,
                    "Host A's queued message MUST NEVER be sent or replayed onto online Host B! sendTargets=$sendTargets",
                )
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun p0_5_singleChatApprovalRevalidatesStaleWaitingStepBeforeDispatchingInteraction() = runTest {
        withContext(Dispatchers.Default) {
            val hostAUuid = "host-approval-a"
            var interactionDispatchCount = 0
            val cid = "cas-stale-approval"
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostAUuid",["Mac-A","2.35.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        when (method) {
                            "HandleCascadeUserInteraction" -> {
                                interactionDispatchCount += 1
                                val b64 = """{}""".encodeToByteArray().toByteString().base64()
                                respond(
                                    content = """["$b64",[["content-type","application/json"]]]""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            "GetCascadeTrajectorySteps" -> {
                                // Remote Desktop ALREADY resolved step 0 -> status DONE, no longer WAITING!
                                val b64 = """{"steps":[{"type":"CORTEX_STEP_TYPE_RUN_COMMAND","status":"CORTEX_STEP_STATUS_DONE","runCommand":{"commandLine":"rm -rf build"}}]}"""
                                    .encodeToByteArray().toByteString().base64()
                                respond(
                                    content = """["$b64",[["content-type","application/json"]]]""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            else -> {
                                val b64 = """{"workspaceInfos":[],"trajectorySummaries":{}}""".encodeToByteArray().toByteString().base64()
                                respond(
                                    content = """["$b64",[["content-type","application/json"]]]""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = buildCoordinatorWithEngine(engine)
            try {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$hostAUuid",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                    strictTargetMatch = false,
                )
                coordinator.conversationSyncStore.upsertSummary(
                    CascadeSummary(
                        cascadeId = cid,
                        title = "Approval Chat",
                        status = CortexStepStatus.WAITING,
                        workspaceUri = "file:///Users/dev/demo-a",
                        stepCount = 1,
                        originInstanceUuid = hostAUuid,
                        originHostName = "Mac-A",
                    ),
                )
                val staleWaitingStep = CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.WAITING,
                    runCommand = RunCommandPayload(commandId = "cmd-0", commandLine = "rm -rf build", cwd = "/Users/dev/demo-a"),
                    requestedInteraction = RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                        runCommand = RunCommandInteractionSpec(proposedCommandLine = "rm -rf build", cwd = "/Users/dev/demo-a"),
                    ),
                )
                coordinator.chatStore.setActiveCascade(cid)
                coordinator.chatStore.applyLiveSteps(cid, listOf(staleWaitingStep))

                runCatching {
                    coordinator.resolveWaitingInteraction(
                        cascadeId = cid,
                        stepIndex = 0,
                        decision = InteractionDecision.AllowOnce,
                        stepOverride = staleWaitingStep,
                        instanceUuidOverride = hostAUuid,
                    )
                }

                assertEquals(
                    0,
                    interactionDispatchCount,
                    "Stale cached approval already resolved on Desktop MUST NOT dispatch HandleCascadeUserInteraction!",
                )
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun p0_2_hostAOutageAndAutoRecoveryDeliversNewMessageAndUpdatedApprovalWhileHostBStaysHealthy() = runTest {
        withContext(Dispatchers.Default) {
            val hostAUuid = "host-recover-a"
            val hostBUuid = "host-recover-b"
            val cidA = "cas-recover-a"
            val uniqueMarker = "MARKER-RECOVERED-A-99"
            var hostAOnline = true
            var hostAProducedNewReply = false

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> {
                        val statusA = if (hostAOnline) 1 else 2
                        respond(
                            content = """[[["$hostBUuid",["Mac-B","2.35.0",true],1,[1740000000,0]],["$hostAUuid",["Mac-A","2.35.0",true],$statusA,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val target = (arr[0] as JsonPrimitive).content
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        if (target == hostAUuid && !hostAOnline) {
                            respond(
                                content = """{"error":{"code":503,"message":"INSTANCE_NOT_REGISTERED"}}""",
                                status = HttpStatusCode.ServiceUnavailable,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        } else if (target == hostAUuid && method == "GetCascadeTrajectorySteps") {
                            val stepsJson = if (hostAProducedNewReply) {
                                """{"steps":[{"type":"CORTEX_STEP_TYPE_RUN_COMMAND","status":"CORTEX_STEP_STATUS_DONE","runCommand":{"commandLine":"echo ok"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"$uniqueMarker"}}]}"""
                            } else {
                                """{"steps":[{"type":"CORTEX_STEP_TYPE_RUN_COMMAND","status":"CORTEX_STEP_STATUS_WAITING","runCommand":{"commandLine":"echo ok"}}]}"""
                            }
                            val b64 = stepsJson.encodeToByteArray().toByteString().base64()
                            respond(
                                content = """["$b64",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            val b64 = """{"workspaceInfos":[],"trajectorySummaries":{}}""".encodeToByteArray().toByteString().base64()
                            respond(
                                content = """["$b64",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = buildCoordinatorWithEngine(engine)
            try {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$hostBUuid",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                    strictTargetMatch = false,
                )
                coordinator.connectionStore.selectHostScope(AgentsHostFilterScope.LocalHost(hostAUuid, "Mac-A"))
                coordinator.conversationSyncStore.upsertSummary(
                    CascadeSummary(
                        cascadeId = cidA,
                        title = "Mac-A Chat",
                        status = CortexStepStatus.WAITING,
                        workspaceUri = "file:///Users/dev/demo-a",
                        stepCount = 1,
                        originInstanceUuid = hostAUuid,
                        originHostName = "Mac-A",
                    ),
                )
                coordinator.chatStore.setActiveCascade(cidA)
                coordinator.chatStore.applyLiveSteps(
                    cidA,
                    listOf(
                        CascadeStep(
                            cascadeId = cidA,
                            stepIndex = 0,
                            type = CortexStepType.RUN_COMMAND,
                            status = CortexStepStatus.WAITING,
                            runCommand = RunCommandPayload(commandId = "cmd-1", commandLine = "echo ok", cwd = "/Users/dev/demo-a"),
                        ),
                    ),
                )

                // 1. Host A goes offline while Host B stays online and healthy.
                hostAOnline = false
                runCatching {
                    coordinator.probeHostReachability(
                        allowCrossHostFallback = false,
                        verifyEndToEnd = true,
                        deferOfflineTransition = false,
                    )
                }
                assertEquals(
                    true,
                    coordinator.connectionStore.state.value.knownHosts.firstOrNull { it.instanceId == hostBUuid }?.isOnline,
                    "Host B must remain online during Host A outage",
                )
                assertEquals(
                    false,
                    coordinator.connectionStore.state.value.knownHosts.firstOrNull { it.instanceId == hostAUuid }?.isOnline,
                    "Host A must show offline during outage",
                )
                // Cached step remains readable during Host A outage.
                assertEquals(1, coordinator.chatStore.state.value.stepsByCascadeId[cidA]?.size)

                // 2. During outage, Host A resolves approval and emits unique reply, then comes back online.
                hostAProducedNewReply = true
                hostAOnline = true
                val recoveredProbe = coordinator.probeHostReachability(
                    allowCrossHostFallback = false,
                    verifyEndToEnd = true,
                    deferOfflineTransition = false,
                )
                assertTrue(recoveredProbe.isSelectedHostOnline, "Host A must recover via E2E probe")

                // Catch up active conversation without switching pages.
                val caughtUp = coordinator.refreshLatestSteps(
                    cascadeId = cidA,
                    knownStepCount = 2,
                    isCloud = false,
                    instanceUuidOverride = hostAUuid,
                )
                assertTrue(
                    caughtUp.any { it.plannerResponse?.response?.contains(uniqueMarker) == true },
                    "Recovered Host A chat must contain the message generated during outage ($uniqueMarker): $caughtUp",
                )
                assertTrue(
                    caughtUp.none { it.isWaitingForUser },
                    "Resolved approval on Host A must no longer remain WAITING after recovery: $caughtUp",
                )
                assertEquals(
                    true,
                    coordinator.connectionStore.state.value.knownHosts.firstOrNull { it.instanceId == hostBUuid }?.isOnline,
                    "Host B must remain healthy throughout Host A outage & recovery",
                )
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun p0_5_unrelatedHigherStepIndexNeverFalselyMarksFailedSendAsResolved() {
        val chatStore = CascadeChatDomainStore(
            projectionStorage = InMemoryProjectionStorage(),
            workDispatcher = Dispatchers.Default,
        )
        val failed = FailedSendRequest(
            cascadeId = "cas-dup-check",
            message = "ok",
            stepIndex = 5,
            clientMessageId = "cid-msg-2",
        )
        // Server emitted an unrelated assistant/tool step at index 6 without committing user message "ok".
        val serverSteps = listOf(
            CascadeStep(
                cascadeId = "cas-dup-check",
                stepIndex = 6,
                type = CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.DONE,
                runCommand = RunCommandPayload(commandId = "cmd-6", commandLine = "ls", cwd = "/Users/dev/demo"),
            ),
        )
        assertFalse(
            chatStore.isFailedSendResolvedByServerSteps(failed, serverSteps),
            "Unrelated higher stepIndex must NEVER falsely mark an unconfirmed user send as resolved",
        )
    }
}
