package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.NetworkReachabilityMonitoring
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import dev.antigravity.shared.platform.PowerStateProviding
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.OperationDeadlineBudget
import dev.antigravity.shared.protocol.OperationDeadlineKind
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okio.ByteString

/**
 * Comprehensive P0-0 / P0-1 / P0-2 / P0-3 / P0-4 / P1 fault-injection, lifecycle,
 * target-isolation, and performance regression tests for PocketIon launch and foreground reconnect.
 */
class LaunchAndForegroundReconnectP0Test {

    private class FakeNetworkMonitor : NetworkReachabilityMonitoring {
        private var listener: ((NetworkReachabilityStatus) -> Unit)? = null
        override fun start(onChange: (NetworkReachabilityStatus) -> Unit) {
            listener = onChange
            onChange(NetworkReachabilityStatus.Satisfied(isExpensive = false, isConstrained = false, interfaceFingerprint = "wifi-1"))
        }
        override fun stop() {
            listener = null
        }
        fun emit(status: NetworkReachabilityStatus) {
            listener?.invoke(status)
        }
    }

    private class FakePowerState(override var isLowPowerModeEnabled: Boolean = false) : PowerStateProviding

    private fun wrapBoqProxyPayload(jsonBody: String): String {
        val b64 = ByteString.of(*jsonBody.encodeToByteArray()).base64()
        return """["$b64",[["content-type","application/json"]]]"""
    }

    private val testKey = "AI" + "zaSyP0LAUNCHRECONNECTTEST00000000000"
    private val testCookie = "SAPISID=test_sap_token_123; SID=test_sid_token_456"

    @Test
    fun p0_0_launchResumeTimelineTracksMonotonicMilestonesRedactsSecretsAndRendersUnknown() {
        val clock = TestTimeSource()
        val timeline = LaunchResumeTimeline(clock = clock)

        val launchId = timeline.beginSession(
            trigger = LaunchResumeTrigger.COLD_LAUNCH,
            connectGeneration = 1L,
            targetHostId = "dev-workstation-secret-host-01",
            cacheState = "hit",
        )
        assertEquals("launch-1", launchId)

        clock += 25.milliseconds
        timeline.markMilestone(LaunchResumeTimeline.STAGE_FIRST_FRAME)
        clock += 15.milliseconds
        timeline.markMilestone(LaunchResumeTimeline.STAGE_FIRST_CONTENT)
        timeline.markMilestone(LaunchResumeTimeline.STAGE_INTERACTIVE)
        clock += 40.milliseconds
        timeline.recordClientReady(origin = "created", connectGeneration = 1L)
        clock += 120.milliseconds
        timeline.recordRelayListed(
            source = "wire",
            registrationStatus = "connected",
            controlRttMs = 120L,
            targetHostId = "dev-workstation-secret-host-01",
            connectGeneration = 1L,
        )
        clock += 180.milliseconds
        timeline.recordTargetVerified(
            source = "target_rpc:GetWorkspaceInfos",
            targetHostId = "dev-workstation-secret-host-01",
            targetRpcLatencyMs = 180L,
            evidenceAgeMs = 0L,
            connectedLatencySource = "target_rpc_rtt",
            connectGeneration = 1L,
        )
        clock += 5.milliseconds
        timeline.recordOnlinePublished(
            connectedLatencySource = "target_rpc_rtt",
            handshakeTrace = "verify:start@0ms->resolve:ok@120ms->Cookie=SAPISID=secret12345; AIzaSySECRETKEY12345678901234567890",
            targetHostId = "dev-workstation-secret-host-01",
            connectGeneration = 1L,
        )
        clock += 10.milliseconds
        timeline.markMilestone(LaunchResumeTimeline.STAGE_ONLINE_VISIBLE, platformRelativeOffsetMs = 395L)
        clock += 50.milliseconds
        timeline.recordHydrationDone("workspaces", succeeded = true)
        timeline.recordHydrationDone("models", succeeded = false, errorTag = "client-timeout")

        val snap = timeline.latestSnapshot()
        assertNotNull(snap)
        assertEquals(LaunchResumeTrigger.COLD_LAUNCH, snap.trigger)
        assertEquals(0L, snap.milestones[LaunchResumeTimeline.STAGE_APP_ENTRY])
        assertEquals(25L, snap.milestones[LaunchResumeTimeline.STAGE_FIRST_FRAME])
        assertEquals(40L, snap.milestones[LaunchResumeTimeline.STAGE_FIRST_CONTENT])
        assertEquals(200L, snap.milestones[LaunchResumeTimeline.STAGE_RELAY_LISTED])
        assertEquals(380L, snap.milestones[LaunchResumeTimeline.STAGE_TARGET_VERIFIED])
        assertEquals(385L, snap.milestones[LaunchResumeTimeline.STAGE_ONLINE_PUBLISHED])
        assertEquals(395L, snap.milestones[LaunchResumeTimeline.STAGE_ONLINE_VISIBLE])
        assertEquals(395L, snap.platformBridgeOffsets[LaunchResumeTimeline.STAGE_ONLINE_VISIBLE])
        assertNull(snap.milestones[LaunchResumeTimeline.STAGE_LATEST_READY], "Unobserved milestones must remain null")

        val report = timeline.formatReportLines().joinToString("\n")
        assertTrue(report.contains("launch-1 [cold_launch]"), report)
        assertTrue(report.contains("connectedSrc=target_rpc_rtt"), report)
        assertTrue(report.contains("ctrlRtt=120ms targetRtt=180ms"), report)
        assertTrue(report.contains("latestReady=unknown"), "Unobserved milestones must render as unknown: $report")
        assertTrue(report.contains("workspaces@445ms:ok"), report)
        assertTrue(report.contains("models@445ms:client-timeout"), report)
        // Strict privacy check: no raw hostnames, cookies, or API keys
        assertFalse(report.contains("dev-workstation-secret-host-01"), "Raw hostname must never leak: $report")
        assertFalse(report.contains("secret12345"), "Cookie secret must be redacted: $report")
        assertFalse(report.contains("AIzaSySECRETKEY"), "API key must be redacted: $report")
    }

    @Test
    fun p0_1_fastWorkspace300msWithStalledTrajectories6000msPublishesOnlineImmediatelyWithoutRttPollution() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "11111111-aaaa-4000-8000-000000000001"
            val counterMutex = Mutex()
            var trajCalls = 0
            var wsCalls = 0
            var listProjectsCalls = 0

            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                val body = runCatching { req.body.toByteArray().decodeToString() }.getOrDefault("")
                when {
                    path.endsWith("/ListInstances") -> {
                        delay(40L)
                        respond(
                            content = """[[["$hostUuid",["sample-mac","2.40.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") && body.contains("GetWorkspaceInfos") -> {
                        counterMutex.withLock { wsCalls += 1 }
                        delay(120L)
                        respond(
                            content = wrapBoqProxyPayload("""{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/sample-svc"}]}"""),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") && body.contains("GetAllCascadeTrajectories") -> {
                        counterMutex.withLock { trajCalls += 1 }
                        // Fault injection: simulate 6011ms slow summary fetch
                        delay(6_000L)
                        respond(
                            content = wrapBoqProxyPayload("""{"trajectorySummaries":{}}"""),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.contains("ListProjects") -> {
                        counterMutex.withLock { listProjectsCalls += 1 }
                        delay(3_013L)
                        respond(content = ByteArray(0), status = HttpStatusCode.OK)
                    }
                    else -> respond(content = "{}", status = HttpStatusCode.OK)
                }
            }

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val store = ConnectionDomainStore(
                secretStore = InMemorySecretStore(),
                networkMonitor = FakeNetworkMonitor(),
                powerStateProvider = FakePowerState(),
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                clientFactory = { h, csrf, cookie, auth, uuid, key, tls ->
                    AntigravityKmpRpcClient(
                        host = h,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = auth,
                        resolvedInstanceUuid = uuid,
                        relayApiKey = key,
                        tlsConfig = tls,
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )
            store.launchResumeTimeline.beginSession(
                trigger = LaunchResumeTrigger.COLD_LAUNCH,
                targetHostId = hostUuid,
                cacheState = "hit",
            )

            val startNs = kotlin.time.TimeSource.Monotonic.markNow()
            val handshake = store.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                sessionCookie = testCookie,
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = testKey,
                hostName = "sample-mac",
                isRestoringSavedSession = true,
                strictTargetMatch = true,
            )
            val wallElapsedMs = startNs.elapsedNow().inWholeMilliseconds

            assertTrue(handshake.targetVerified, "Target must be verified from fast GetWorkspaceInfos")
            assertTrue(handshake.isSelectedHostOnline, "Selected host must be marked online")
            assertEquals("target_rpc:GetWorkspaceInfos", handshake.targetVerificationSource)
            assertFalse(handshake.initialSyncCompleted, "Trajectories stalled; initialSyncCompleted must remain false")
            assertTrue(wallElapsedMs < 1_500L, "Online confirmation must NOT wait 6s for slow trajectories (took ${wallElapsedMs}ms)")
            assertTrue(store.state.value.isConnected, "ConnectionState must publish isConnected=true")
            assertNotNull(handshake.controlPlaneRttMs)
            assertTrue((handshake.controlPlaneRttMs ?: 9999) < 1_000, "Control RTT must reflect ListInstances only")
            val trackedControlRtt = store.activeClient()?.networkQualityTracker?.currentControlEwmaRttMs(hostUuid) ?: 0L
            assertTrue(trackedControlRtt in 1L..1_000L, "Control RTT tracker must never be polluted by 6s sync (got ${trackedControlRtt}ms)")
            val report = store.formatDiagnosticsReport()
            assertTrue(report.contains("targetVerified="), "Diagnostics must include phased timeline: $report")
            assertTrue(report.contains("target_rpc:GetWorkspaceInfos"), report)

            store.activeClient()?.close()
            scope.cancel()
        }
    }

    @Test
    fun p0_1_stalledWorkspace6000msWithFastTrajectories200msPublishesOnlineImmediately() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "11111111-bbbb-4000-8000-000000000002"
            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                val body = runCatching { req.body.toByteArray().decodeToString() }.getOrDefault("")
                when {
                    path.endsWith("/ListInstances") -> {
                        delay(30L)
                        respond(
                            content = """[[["$hostUuid",["sample-mac-2","2.40.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") && body.contains("GetWorkspaceInfos") -> {
                        // Fault injection: simulate 6012ms slow GetWorkspaceInfos
                        delay(6_000L)
                        respond(
                            content = wrapBoqProxyPayload("""{"workspaceInfos":[]}"""),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") && body.contains("GetAllCascadeTrajectories") -> {
                        delay(150L)
                        respond(
                            content = wrapBoqProxyPayload(
                                """{"trajectorySummaries":{"cas-fast":{"summary":"Fast task","status":"CASCADE_RUN_STATUS_IDLE","stepCount":3,"lastModifiedTime":"2026-12-17T07:00:00Z"}}}"""
                            ),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond(content = "{}", status = HttpStatusCode.OK)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostUuid,
                    hostname = "sample-mac-2",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                    isOnline = true,
                ),
                sessionCookie = testCookie,
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = testKey,
                httpClientOverride = HttpClient(engine),
            )
            val startMark = kotlin.time.TimeSource.Monotonic.markNow()
            val handshake = client.verifyConnection(allowCrossHostFallback = false)
            val wallMs = startMark.elapsedNow().inWholeMilliseconds

            assertTrue(handshake.targetVerified, "Fast trajectories response must verify target")
            assertTrue(handshake.isSelectedHostOnline)
            assertEquals("target_rpc:GetAllCascadeTrajectories", handshake.targetVerificationSource)
            assertEquals(1, handshake.summaries.size)
            assertTrue(wallMs < 1_500L, "Must NOT wait 6s for slow GetWorkspaceInfos (took ${wallMs}ms)")
            client.close()
        }
    }

    @Test
    fun p0_1_relayListsConnectedButDesktopUnresponsiveNeverMarksTargetOnlineEvenIfDirectCloudResponds() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "11111111-cccc-4000-8000-000000000003"
            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        delay(50L)
                        respond(
                            content = """[[["$hostUuid",["sample-hung-mac","2.40.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        // Fault injection: Desktop hangs through the tunnel (never responds before budget)
                        delay(5_000L)
                        respond(content = "{}", status = HttpStatusCode.GatewayTimeout)
                    }
                    path.contains("ListProjects") -> {
                        // Direct Cloud succeeds fast, must NEVER masquerade as local Desktop online!
                        delay(50L)
                        respond(
                            content = ByteArray(0),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    else -> respond(content = "{}", status = HttpStatusCode.OK)
                }
            }

            val store = ConnectionDomainStore(
                secretStore = InMemorySecretStore(),
                networkMonitor = FakeNetworkMonitor(),
                powerStateProvider = FakePowerState(),
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                clientFactory = { h, csrf, cookie, auth, uuid, key, tls ->
                    AntigravityKmpRpcClient(
                        host = h,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = auth,
                        resolvedInstanceUuid = uuid,
                        relayApiKey = key,
                        tlsConfig = tls,
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )
            val budget = OperationDeadlineBudget(
                kind = OperationDeadlineKind.FOREGROUND_LIGHTWEIGHT_VERIFY,
                totalBudgetMs = 1_200L,
                singleStageCapMs = 1_000L,
            )
            val handshake = store.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                sessionCookie = testCookie,
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = testKey,
                hostName = "sample-hung-mac",
                isRestoringSavedSession = true,
                strictTargetMatch = true,
                deadlineBudget = budget,
            )

            assertFalse(handshake.targetVerified, "Unresponsive Desktop must NEVER be marked targetVerified")
            assertFalse(handshake.isSelectedHostOnline, "ListInstances CONNECTED + Cloud OK must NEVER fake local Desktop online")
            assertEquals("unverified", handshake.targetVerificationSource)
            assertFalse(store.state.value.isConnected, "Store must NOT publish isConnected=true without target E2E proof")
            assertFalse(store.state.value.statusText.startsWith("Connected"), "Status text must not claim Connected: ${store.state.value.statusText}")
            assertEquals(0, store.activeClient()?.unaryPoolResetCount, "Initial handshake timeout must not reset warm unary pool")
            store.activeClient()?.close()
        }
    }

    @Test
    fun p0_2_concurrentColdRestoreAndForegroundCoalesceIntoSingleHandshakeAndHealthyResumeReusesPool() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "11111111-dddd-4000-8000-000000000004"
            val counterMutex = Mutex()
            var listInstancesCount = 0
            val releaseResolve = CompletableDeferred<Unit>()

            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                val body = runCatching { req.body.toByteArray().decodeToString() }.getOrDefault("")
                when {
                    path.endsWith("/ListInstances") -> {
                        val n = counterMutex.withLock {
                            listInstancesCount += 1
                            listInstancesCount
                        }
                        if (n == 1) {
                            releaseResolve.await()
                        }
                        respond(
                            content = """[[["$hostUuid",["sample-coalesce","2.40.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") && body.contains("GetWorkspaceInfos") -> {
                        respond(
                            content = wrapBoqProxyPayload("""{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/demo"}]}"""),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") && body.contains("GetAllCascadeTrajectories") -> {
                        respond(
                            content = wrapBoqProxyPayload("""{"trajectorySummaries":{}}"""),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond(content = "{}", status = HttpStatusCode.OK)
                }
            }

            val secretStore = InMemorySecretStore()
            secretStore.saveCredentials(
                SavedBackendCredentials(
                    endpointUrlString = "https://antigravity.google.com/r/$hostUuid",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    hostname = "sample-coalesce",
                    sessionCookie = testCookie,
                    authUser = "0",
                    resolvedInstanceUuid = hostUuid,
                    relayApiKey = testKey,
                ),
            )
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val coordinator = AntigravityCoreCoordinator(
                secretStore = secretStore,
                networkMonitor = FakeNetworkMonitor(),
                powerStateProvider = FakePowerState(),
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                scope = scope,
                enableForegroundHeartbeatLoop = true,
                enablePostConnectHydration = false,
                clientFactory = { h, csrf, cookie, auth, uuid, key, tls ->
                    AntigravityKmpRpcClient(
                        host = h,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = auth,
                        resolvedInstanceUuid = uuid,
                        relayApiKey = key,
                        tlsConfig = tls,
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )

            // Simulate Android AppGraph.prewarmAsync() + MainActivity.onStart() racing concurrently
            val restoreJob = async { coordinator.restoreSavedSession(startSummaryStream = false) }
            delay(50L)
            val fgJob = async { coordinator.onForeground() }
            delay(50L)
            releaseResolve.complete(Unit)
            restoreJob.await()
            fgJob.await()

            val afterColdCount = counterMutex.withLock { listInstancesCount }
            assertEquals(1, afterColdCount, "Concurrent cold restore + onForeground must coalesce into 1 handshake")
            assertTrue(coordinator.connectionState.value.isConnected)

            // Now simulate background suspension -> foreground resume with healthy client:
            // Must NOT unconditionally flush unary/streaming connection pool!
            coordinator.onBackground()
            coordinator.onForeground()

            val client = coordinator.connectionStore.activeClient()
            assertNotNull(client)
            assertEquals(
                0,
                client.unaryPoolResetCount,
                "Healthy client returning from suspension must verify before resetting pool (0 unconditional resets)",
            )
            assertEquals(0, client.streamingPoolResetCount)

            coordinator.disconnectAndClearCredentials()
            scope.cancel()
        }
    }

    @Test
    fun p0_3_and_p0_4_hostIsolationSlowPeerDoesNotBlockTargetAndActiveChatCatchesUpNewMessageOnResume() = runTest {
        withContext(Dispatchers.Default) {
            val hostAUuid = "11111111-eeee-4000-8000-00000000000a"
            val hostBUuid = "11111111-ffff-4000-8000-00000000000b"
            val cascadeId = "cas-catchup-01"
            val stepCounterMutex = Mutex()
            var returnedAfterResume = false

            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                val body = runCatching { req.body.toByteArray().decodeToString() }.getOrDefault("")
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$hostAUuid",["host-alpha","2.40.0",true],1,[1740000000,0]],["$hostBUuid",["host-beta","2.40.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") && body.contains(hostBUuid) -> {
                        // Fault injection: Peer Host B is slow (5s) — must NEVER block Host A!
                        delay(5_000L)
                        respond(content = "{}", status = HttpStatusCode.GatewayTimeout)
                    }
                    path.endsWith("/ProxyCommand") && body.contains("GetWorkspaceInfos") -> {
                        delay(40L)
                        respond(
                            content = wrapBoqProxyPayload("""{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/alpha-repo"}]}"""),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") && body.contains("GetAllCascadeTrajectories") -> {
                        val stepCount = if (stepCounterMutex.withLock { returnedAfterResume }) 3 else 1
                        respond(
                            content = wrapBoqProxyPayload(
                                """{"trajectorySummaries":{"$cascadeId":{"summary":"Catch-up session","status":"CASCADE_RUN_STATUS_IDLE","stepCount":$stepCount,"lastModifiedTime":"2026-12-17T08:00:00Z"}}}"""
                            ),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") && body.contains("GetCascadeTrajectorySteps") -> {
                        val isAfter = stepCounterMutex.withLock { returnedAfterResume }
                        val stepsJson = if (isAfter) {
                            """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"userResponse":"hello"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"BACKGROUND_DELTA_MARKER_991"}},{"type":"CORTEX_STEP_TYPE_RUN_COMMAND","status":"CORTEX_STEP_STATUS_DONE","runCommand":{"commandLine":"echo ok","exitCode":0}}]}"""
                        } else {
                            """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"userResponse":"hello"}}]}"""
                        }
                        respond(
                            content = wrapBoqProxyPayload(stepsJson),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond(content = "{}", status = HttpStatusCode.OK)
                }
            }

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val coordinator = AntigravityCoreCoordinator(
                secretStore = InMemorySecretStore(),
                networkMonitor = FakeNetworkMonitor(),
                powerStateProvider = FakePowerState(),
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                scope = scope,
                enableForegroundHeartbeatLoop = true,
                enablePostConnectHydration = false,
                clientFactory = { h, csrf, cookie, auth, uuid, key, tls ->
                    AntigravityKmpRpcClient(
                        host = h,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = auth,
                        resolvedInstanceUuid = uuid,
                        relayApiKey = key,
                        tlsConfig = tls,
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )

            // Connect strictly to Host A (with slow Host B as peer)
            coordinator.selectHostScope(AgentsHostFilterScope.LocalHost(id = hostAUuid, name = "host-alpha"))
            val handshake = coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostAUuid",
                sessionCookie = testCookie,
                authUser = "0",
                resolvedInstanceUuid = hostAUuid,
                relayApiKey = testKey,
                hostName = "host-alpha",
                strictTargetMatch = true,
                startSummaryStream = false,
            )
            assertTrue(handshake.isSelectedHostOnline)
            assertTrue(handshake.targetVerified)

            // Open chat on Host A and type an unsent draft
            coordinator.chatStore.setActiveCascade(cascadeId)
            coordinator.chatStore.setDraftInputText("unsent user draft text")
            coordinator.refreshLatestSteps(cascadeId, knownStepCount = 1, isCloud = false, instanceUuidOverride = hostAUuid)
            assertEquals(1, coordinator.chatState.value.stepsByCascadeId[cascadeId]?.size)

            // Background, add new test message + resolved approval on Host A, then return to foreground!
            coordinator.onBackground()
            stepCounterMutex.withLock { returnedAfterResume = true }
            val resumeMark = kotlin.time.TimeSource.Monotonic.markNow()
            coordinator.onForeground()
            val resumeMs = resumeMark.elapsedNow().inWholeMilliseconds

            // Slow Host B (5s) must NEVER block Host A's foreground verification & chat catch-up!
            assertTrue(resumeMs < 2_500L, "Slow peer Host B must NOT block Host A foreground recovery (took ${resumeMs}ms)")

            // Active chat automatically caught up the new test message without leaving the page!
            val updatedSteps = coordinator.chatState.value.stepsByCascadeId[cascadeId].orEmpty()
            assertTrue(
                updatedSteps.any { (it.plannerResponse?.response ?: "").contains("BACKGROUND_DELTA_MARKER_991") },
                "Active chat must automatically display new message added while backgrounded, got: ${updatedSteps.map { it.plannerResponse?.response }}",
            )
            // Draft preserved!
            assertEquals("unsent user draft text", coordinator.chatState.value.draftInputText)

            // Diagnostics contain launch/resume timeline with latestReady milestone on the active resume session
            val latestSnap = coordinator.launchResumeTimelineSnapshot()
            assertNotNull(latestSnap)
            assertNotNull(
                latestSnap.milestones[LaunchResumeTimeline.STAGE_LATEST_READY],
                "latestReady milestone must be populated on foreground resume session: $latestSnap",
            )
            val diag = coordinator.connectionDiagnosticsReport()
            assertTrue(diag.contains("latestReady="), "Diagnostics must record latestReady milestone: $diag")

            coordinator.disconnectAndClearCredentials()
            scope.cancel()
        }
    }
}
