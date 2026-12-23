package dev.antigravity.shared

import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.protocol.AntigravityRpcError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AntigravitySharedFacadeTest {
    @Test
    fun testUmbrellaFacadeExportsAllCoreModulesAndCoordinator() = runTest {
        assertEquals("2.33.0-kmp-phase2", AntigravitySharedFacade.CORE_VERSION)
        assertEquals("binary-first-adaptive-json", AntigravitySharedFacade.TRAJECTORY_SYNC_STRATEGY)
        assertTrue(AntigravitySharedFacade.parseMarkdown("# Hello KMP Phase 2").isNotEmpty())
        assertEquals(5 + 2, AntigravitySharedFacade.encodeConnectFrame("{}".encodeToByteArray()).size)
        assertNotNull(
            AntigravitySharedFacade.computeSapisidAuthHeader(
                cookieHeader = "SAPISID=test123",
                timestampSeconds = 1_700_000_000L,
            )
        )

        val coordinator = AntigravitySharedFacade.createCoordinator()
        assertFalse(coordinator.connectionState.value.isConnected)
        assertTrue(coordinator.parseMarkdown("Use `Ktor` + **SKIE**").isNotEmpty())
        coordinator.close()
    }

    @Test
    fun testKmpBridgeHelpersErrorDetailMessageReturnsRawHttpBodyWithoutPrefix() {
        val rawBody = """[5,"not_found: trajectory not found (error ID: 721ffeb9b0bb4fb6b2a971dfa56087e2)"]"""
        val err = AntigravityRpcError.HttpError(404, rawBody)
        assertEquals("http:404", KmpBridgeHelpers.errorKindTag(err))
        assertEquals(rawBody, KmpBridgeHelpers.errorDetailMessage(err))
        assertFalse(KmpBridgeHelpers.errorDetailMessage(err).startsWith("HTTP 404:"))
        assertEquals("cancelled", KmpBridgeHelpers.errorKindTag(CancellationException("task cancelled")))
    }

    /** The core compares the step the iOS app hands over with the one the host reads out. */
    @Test
    fun testKmpBridgeHelpersKeepWhatAnMcpCallAndAPlainRequestAreFor() {
        val mcp = interactionStep(kind = "mcp", mcpArgumentsPreview = """{"table":"orders"}""")
        assertEquals("""{"table":"orders"}""", mcp.mcpToolCall?.argumentsPreview)
        assertEquals("drop_table", mcp.mcpToolCall?.toolName)
        assertEquals("invoke_tool", mcp.requestedInteraction?.mcpToolName)

        val input = interactionStep(kind = "sendCommandInput", interactionRawSummary = "Type yes to continue")
        assertEquals("Type yes to continue", input.requestedInteraction?.rawSummary)
        assertNull(input.mcpToolCall)
    }

    private fun interactionStep(
        kind: String,
        mcpArgumentsPreview: String? = null,
        interactionRawSummary: String? = null,
    ) = KmpBridgeHelpers.makeCascadeStepForInteraction(
        cascadeId = "cascade-demo",
        stepIndex = 3,
        stepTypeRaw = 0,
        stepStatusRaw = 0,
        runCommandId = null,
        runCommandLine = null,
        runCommandProposed = null,
        runCommandCwd = null,
        interactionKindWireKey = kind,
        interactionRawMemberKey = kind,
        permAction = null,
        permTarget = null,
        permSuggestedPattern = null,
        permPersistTypeRaw = 1,
        permReason = null,
        permPluginName = null,
        filePermUri = null,
        filePermIsDirectory = false,
        filePermBlockReason = null,
        askQuestionText = null,
        askQuestionOptions = emptyList(),
        askQuestionMultiSelect = false,
        executeUrl = null,
        executeUrlDomain = null,
        executeUrlIsRedirect = false,
        downloadUrl = null,
        downloadOrigin = null,
        downloadFileName = null,
        downloadMimeType = null,
        downloadDestFolder = null,
        browserUploadOrigin = null,
        browserUploadFiles = emptyList(),
        workflowTitle = null,
        workflowScript = null,
        workflowPhases = emptyList(),
        mcpServerName = "mcp-server".takeIf { kind == "mcp" },
        mcpToolName = "invoke_tool".takeIf { kind == "mcp" },
        mcpCallServerName = "demo-db".takeIf { kind == "mcp" },
        mcpCallToolName = "drop_table".takeIf { kind == "mcp" },
        mcpArgumentsPreview = mcpArgumentsPreview,
        interactionRawSummary = interactionRawSummary,
    )

    @Test
    fun testSyncSecretStoreAdapterOffloadsKeychainCallsToIoDispatcher() = runTest {
        var dispatchCount = 0
        val recordingDispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                dispatchCount += 1
                Dispatchers.Default.dispatch(context, block)
            }
        }
        val secrets = linkedMapOf<String, String>()
        var savedCreds: SavedBackendCredentials? = null
        val syncStore = object : SyncSecretStore {
            override fun storeSecretSync(value: String, key: String) {
                secrets[key] = value
            }
            override fun readSecretSync(key: String): String? = secrets[key]
            override fun removeSecretSync(key: String) {
                secrets.remove(key)
            }
            override fun saveCredentialsSync(credentials: SavedBackendCredentials) {
                savedCreds = credentials
            }
            override fun loadCredentialsSync(): SavedBackendCredentials? = savedCreds
            override fun clearCredentialsSync() {
                savedCreds = null
            }
        }
        val adapter = SyncSecretStoreAdapter(
            delegate = syncStore,
            ioDispatcher = recordingDispatcher,
        )
        adapter.storeSecret("tok-1", "k1")
        assertEquals("tok-1", adapter.readSecret("k1"))
        adapter.removeSecret("k1")
        assertEquals(null, adapter.readSecret("k1"))
        assertTrue(dispatchCount >= 4, "All SyncSecretStoreAdapter calls must dispatch onto ioDispatcher")
    }

    @Test
    fun testKmpBridgeHelpersExportsUnifiedHistoryPaginationTopStateFactories() {
        assertEquals(150L, KmpBridgeHelpers.localExpandLoadingDelayMs())
        val phase = KmpBridgeHelpers.historyPaginationPhaseFromName("LOADING_LOCAL_DELAYED")
        assertEquals("LOADING_LOCAL_DELAYED", KmpBridgeHelpers.historyPaginationPhaseName(phase))

        val unknownMetrics = KmpBridgeHelpers.makeStepWindowMetricsWithConfirmation(
            oldestLoadedStepIndex = 0,
            oldestContiguousCachedStepIndex = 0,
            knownTotalStepCount = 0,
            hasUnloadedServerHistoryPrefix = false,
            hasConfirmedBeginningOfHistory = false,
            missingGaps = emptyList(),
            loadedStepsNotEmpty = false,
        )
        val noLocal = KmpBridgeHelpers.makeLocalDisplayWindowMetrics(0, 0, 0.0)
        assertFalse(KmpBridgeHelpers.canEmitExhaustedEarliest(unknownMetrics, noLocal, null))

        val confirmedMetrics = KmpBridgeHelpers.makeStepWindowMetricsWithConfirmation(
            oldestLoadedStepIndex = 0,
            oldestContiguousCachedStepIndex = 0,
            knownTotalStepCount = 80,
            hasUnloadedServerHistoryPrefix = false,
            hasConfirmedBeginningOfHistory = true,
            missingGaps = emptyList(),
            loadedStepsNotEmpty = true,
        )
        assertTrue(KmpBridgeHelpers.canEmitExhaustedEarliest(confirmedMetrics, noLocal, null))

        val topState = KmpBridgeHelpers.makeHistoryPaginationTopState(
            phaseName = "LOADING_REMOTE",
            isAtTopBoundary = true,
            isSilentPrefetchInFlight = false,
            isRemoteLoadInFlight = true,
            wasPromotedFromSilentPrefetch = true,
            isLocalExpandPending = false,
            localExpandStartedAtMonotonicMs = null,
            activeRequestRange = KmpBridgeHelpers.makeStepInterval(100, 150),
            failedBeforeStepIndex = null,
            errorMessage = null,
        )
        assertTrue(topState.shouldShowTopLoading)
        assertTrue(topState.wasPromotedFromSilentPrefetch)
    }
}
