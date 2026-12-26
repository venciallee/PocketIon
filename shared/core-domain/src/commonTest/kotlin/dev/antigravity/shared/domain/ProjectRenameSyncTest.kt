package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.WorkspaceInfo
import dev.antigravity.shared.protocol.BackendHandshakeResult
import dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProjectRenameSyncTest {

    private val testHost = RemoteHostInstance(
        instanceId = "mac-rename-01",
        hostname = "MacBook-Dev",
        channel = RemoteConnectionChannel.DIRECT_HOST,
        endpointUrl = "https://mac-dev.local:42100",
    )

    @Test
    fun reconcileProjectsMergesHistoricalLocalSummariesWithOldUriByLocalProjectId() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = ConversationSyncStore(scope = backgroundScope, projectionStorage = storage)
        val stableProjectId = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee"

        // 1. Prior state before rename (OldApp workspace + historical conversation)
        store.applyHandshake(
            host = testHost,
            handshake = BackendHandshakeResult(
                latencyMs = 12,
                workspaces = listOf(
                    WorkspaceInfo(
                        workspaceUri = "file:///Users/dev/workspace/OldApp",
                        displayName = "OldApp",
                        activeBranch = "main",
                        isCloud = false,
                        localProjectId = stableProjectId,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                    ),
                ),
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-old-1",
                        title = "Historical conversation",
                        projectSlug = "OldApp",
                        workspaceUri = "file:///Users/dev/workspace/OldApp",
                        branchName = "main",
                        status = CortexStepStatus.DONE,
                        stepCount = 10,
                        updatedAtEpochMs = 1_740_000_100_000L,
                        isCloud = false,
                        localProjectId = stableProjectId,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                        hasResolvedTitle = true,
                    ),
                ),
                succeededInstanceUuids = listOf(testHost.instanceId),
                authoritativeSummaryInstanceUuids = listOf(testHost.instanceId),
            ),
        )
        assertEquals(listOf("OldApp"), store.state.value.projects.map { it.name })

        // 2. Project is renamed to NewApp; historical summary still carries the pre-rename workspaceUri
        store.applyHandshake(
            host = testHost,
            handshake = BackendHandshakeResult(
                latencyMs = 15,
                workspaces = listOf(
                    WorkspaceInfo(
                        workspaceUri = "file:///Users/dev/workspace/NewApp",
                        displayName = "NewApp",
                        activeBranch = "main",
                        isCloud = false,
                        localProjectId = stableProjectId,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                    ),
                ),
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-new-1",
                        title = "New conversation",
                        projectSlug = "NewApp",
                        workspaceUri = "file:///Users/dev/workspace/NewApp",
                        branchName = "main",
                        status = CortexStepStatus.DONE,
                        stepCount = 3,
                        updatedAtEpochMs = 1_740_000_200_000L,
                        isCloud = false,
                        localProjectId = stableProjectId,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                        hasResolvedTitle = true,
                    ),
                    CascadeSummary(
                        cascadeId = "cas-old-1",
                        title = "Historical conversation",
                        projectSlug = "OldApp",
                        workspaceUri = "file:///Users/dev/workspace/OldApp",
                        branchName = "main",
                        status = CortexStepStatus.DONE,
                        stepCount = 10,
                        updatedAtEpochMs = 1_740_000_100_000L,
                        isCloud = false,
                        localProjectId = stableProjectId,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                        hasResolvedTitle = true,
                    ),
                ),
                succeededInstanceUuids = listOf(testHost.instanceId),
                authoritativeSummaryInstanceUuids = listOf(testHost.instanceId),
            ),
        )

        val stateAfterRename = store.state.value
        assertEquals(
            listOf("NewApp"),
            stateAfterRename.projects.filterNot { it.isNoProject }.map { it.name },
            "Renamed project must not leave behind a duplicate OldApp group",
        )
        assertEquals(2, stateAfterRename.summaries.size)
        assertTrue(stateAfterRename.summaries.all { it.projectSlug == "NewApp" })
        assertTrue(stateAfterRename.summaries.all { it.workspaceUri == "file:///Users/dev/workspace/NewApp" })

        // 3. Incremental Jetbox stream update carrying stale OldApp URI must NOT revert projectSlug
        store.applyStreamEvent(
            JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-old-1",
                        title = "Historical conversation",
                        projectSlug = "OldApp",
                        workspaceUri = "file:///Users/dev/workspace/OldApp",
                        branchName = "main",
                        status = CortexStepStatus.IN_PROGRESS,
                        stepCount = 11,
                        updatedAtEpochMs = 1_740_000_300_000L,
                        isCloud = false,
                        localProjectId = stableProjectId,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                        hasResolvedTitle = true,
                    ),
                ),
            ),
        )

        val updatedOld = store.state.value.summaries.first { it.cascadeId == "cas-old-1" }
        assertEquals("NewApp", updatedOld.projectSlug)
        assertEquals("file:///Users/dev/workspace/NewApp", updatedOld.workspaceUri)
        assertEquals(CortexStepStatus.IN_PROGRESS, updatedOld.status)
    }

    @Test
    fun nonAuthoritativeWorkspaceHandshakePreservesCachedLocalProjects() = runTest {
        val relayHost = RemoteHostInstance(
            instanceId = "mac-relay-ws-01",
            hostname = "MacBook-Dev",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/mac-relay-ws-01",
        )
        val store = ConversationSyncStore(
            projectionStorage = InMemoryProjectionStorage(),
            scope = backgroundScope,
        )

        // 1. Seed two local projects (including a 0-conversation workspace) and a pinned conversation
        store.applyHandshake(
            host = relayHost,
            handshake = BackendHandshakeResult(
                latencyMs = 20,
                workspaces = listOf(
                    WorkspaceInfo(
                        workspaceUri = "file:///Users/dev/workspace/AlphaApp",
                        displayName = "AlphaApp",
                        activeBranch = "main",
                        isCloud = false,
                        originInstanceUuid = relayHost.instanceId,
                        originHostName = relayHost.hostname,
                    ),
                    WorkspaceInfo(
                        workspaceUri = "file:///Users/dev/workspace/ZeroConvRepo",
                        displayName = "ZeroConvRepo",
                        activeBranch = "main",
                        isCloud = false,
                        originInstanceUuid = relayHost.instanceId,
                        originHostName = relayHost.hostname,
                    ),
                ),
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-pinned-1",
                        title = "Pinned chat",
                        projectSlug = "AlphaApp",
                        workspaceUri = "file:///Users/dev/workspace/AlphaApp",
                        branchName = "main",
                        status = CortexStepStatus.DONE,
                        stepCount = 5,
                        updatedAtEpochMs = 1_740_000_100_000L,
                        isPinned = true,
                        isCloud = false,
                        originInstanceUuid = relayHost.instanceId,
                        originHostName = relayHost.hostname,
                        hasResolvedTitle = true,
                        hasAuthoritativeAnnotations = true,
                    ),
                ),
                succeededInstanceUuids = listOf(relayHost.instanceId),
                authoritativeSummaryInstanceUuids = listOf(relayHost.instanceId),
                authoritativeWorkspaceInstanceUuids = listOf(relayHost.instanceId),
            ),
        )
        assertEquals(
            setOf("AlphaApp", "ZeroConvRepo"),
            store.state.value.projects.filterNot { it.isNoProject }.map { it.name }.toSet(),
        )

        // 2. Subsequent partial sync where GetWorkspaceInfos failed (`authoritativeWorkspaceInstanceUuids = emptyList()`)
        //    and GetAllCascadeTrajectories failed (`authoritativeSummaryInstanceUuids = emptyList()`),
        //    while Jetbox snapshot delivered 1 active conversation.
        store.applyHandshake(
            host = relayHost,
            handshake = BackendHandshakeResult(
                latencyMs = 25,
                workspaces = emptyList(),
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-live-2",
                        title = "Live active chat",
                        projectSlug = "AlphaApp",
                        workspaceUri = "file:///Users/dev/workspace/AlphaApp",
                        branchName = "main",
                        status = CortexStepStatus.IN_PROGRESS,
                        stepCount = 2,
                        updatedAtEpochMs = 1_740_000_200_000L,
                        isCloud = false,
                        originInstanceUuid = relayHost.instanceId,
                        originHostName = relayHost.hostname,
                        hasResolvedTitle = true,
                    ),
                ),
                succeededInstanceUuids = listOf(relayHost.instanceId),
                authoritativeSummaryInstanceUuids = emptyList(),
                authoritativeWorkspaceInstanceUuids = emptyList(),
            ),
        )

        val stateAfterPartial = store.state.value
        assertEquals(
            setOf("AlphaApp", "ZeroConvRepo"),
            stateAfterPartial.projects.filterNot { it.isNoProject }.map { it.name }.toSet(),
            "Cached 0-conversation projects must survive when GetWorkspaceInfos is not authoritative",
        )
        assertEquals(
            setOf("cas-pinned-1", "cas-live-2"),
            stateAfterPartial.summaries.map { it.cascadeId }.toSet(),
            "Cached pinned summaries must survive when GetAllCascadeTrajectories is not authoritative",
        )
        assertTrue(stateAfterPartial.summaries.first { it.cascadeId == "cas-pinned-1" }.isPinned)
    }

    @Test
    fun renameTriggeredStreamDeltaWithStalePreRenameUriPreservesCurrentProject() = runTest {
        val stableProjectId = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff"
        val store = ConversationSyncStore(
            projectionStorage = InMemoryProjectionStorage(),
            scope = backgroundScope,
        )

        // 1. Authoritative sync establishes renamed project `NewApp` with stable `localProjectId`.
        store.applyHandshake(
            host = testHost,
            handshake = BackendHandshakeResult(
                latencyMs = 10,
                workspaces = listOf(
                    WorkspaceInfo(
                        workspaceUri = "file:///Users/dev/workspace/NewApp",
                        displayName = "NewApp",
                        activeBranch = "main",
                        isCloud = false,
                        localProjectId = stableProjectId,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                    ),
                ),
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-rename-1",
                        title = "Original Title",
                        projectSlug = "NewApp",
                        workspaceUri = "file:///Users/dev/workspace/NewApp",
                        branchName = "main",
                        status = CortexStepStatus.IN_PROGRESS,
                        stepCount = 4,
                        updatedAtEpochMs = 1_740_000_100_000L,
                        isCloud = false,
                        localProjectId = stableProjectId,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                        hasResolvedTitle = true,
                    ),
                ),
                succeededInstanceUuids = listOf(testHost.instanceId),
                authoritativeSummaryInstanceUuids = listOf(testHost.instanceId),
                authoritativeWorkspaceInstanceUuids = listOf(testHost.instanceId),
            ),
        )

        // 2. Partial handshake without authoritative workspaces must preserve `localProjectId` on `NewApp`.
        store.applyHandshake(
            host = testHost,
            handshake = BackendHandshakeResult(
                latencyMs = 12,
                workspaces = emptyList(),
                summaries = emptyList(),
                succeededInstanceUuids = listOf(testHost.instanceId),
                authoritativeSummaryInstanceUuids = emptyList(),
                authoritativeWorkspaceInstanceUuids = emptyList(),
            ),
        )
        assertEquals(
            stableProjectId,
            store.state.value.projects.first { it.name == "NewApp" }.localProjectId,
            "Preserved local project must retain localProjectId across partial workspace sync",
        )

        // 3. User renames conversation; Jetbox pushes an incremental delta with new title and stale pre-rename URI.
        store.renameConversation("cas-rename-1", "Renamed Bug Title")
        store.applyStreamEvent(
            JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-rename-1",
                        title = "Renamed Bug Title",
                        projectSlug = "OldApp (2)",
                        workspaceUri = "file:///Users/dev/workspace/OldApp (2)",
                        branchName = "main",
                        status = CortexStepStatus.IN_PROGRESS,
                        stepCount = 5,
                        updatedAtEpochMs = 1_740_000_200_000L,
                        isCloud = false,
                        localProjectId = stableProjectId,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                        hasResolvedTitle = true,
                    ),
                ),
            ),
        )

        val renamed = store.state.value.summaries.first { it.cascadeId == "cas-rename-1" }
        assertEquals("Renamed Bug Title", renamed.title)
        assertEquals("NewApp", renamed.projectSlug, "Conversation rename delta must not move chat to stale project")
        assertEquals("file:///Users/dev/workspace/NewApp", renamed.workspaceUri)
        assertEquals(listOf("NewApp"), store.state.value.projects.filterNot { it.isNoProject }.map { it.name })

        // 4. Even if cached `projects` lack `localProjectId` (cold cache before ReadProject), a same-project
        //    rename delta carrying an unknown pre-rename slug must preserve the existing known project.
        val coldStore = ConversationSyncStore(
            projectionStorage = InMemoryProjectionStorage(),
            scope = backgroundScope,
        )
        coldStore.applyHandshake(
            host = testHost,
            handshake = BackendHandshakeResult(
                latencyMs = 10,
                workspaces = listOf(
                    WorkspaceInfo(
                        workspaceUri = "file:///Users/dev/workspace/NewApp",
                        displayName = "NewApp",
                        activeBranch = "main",
                        isCloud = false,
                        localProjectId = null,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                    ),
                ),
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-cold-1",
                        title = "Before Rename",
                        projectSlug = "NewApp",
                        workspaceUri = "file:///Users/dev/workspace/NewApp",
                        branchName = "main",
                        status = CortexStepStatus.IN_PROGRESS,
                        stepCount = 2,
                        updatedAtEpochMs = 1_740_000_100_000L,
                        isCloud = false,
                        localProjectId = null,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                        hasResolvedTitle = true,
                    ),
                ),
                succeededInstanceUuids = listOf(testHost.instanceId),
                authoritativeSummaryInstanceUuids = listOf(testHost.instanceId),
                authoritativeWorkspaceInstanceUuids = listOf(testHost.instanceId),
            ),
        )
        // Project in cold cache has `localProjectId = null`, while summary learns `stableProjectId`
        assertEquals(null, coldStore.state.value.projects.first { it.name == "NewApp" }.localProjectId)
        coldStore.upsertSummary(
            coldStore.state.value.summaries.first { it.cascadeId == "cas-cold-1" }.copy(
                localProjectId = stableProjectId,
            ),
        )
        coldStore.applyStreamEvent(
            JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-cold-1",
                        title = "After Rename",
                        projectSlug = "OldApp (2)",
                        workspaceUri = "file:///Users/dev/workspace/OldApp (2)",
                        branchName = "main",
                        status = CortexStepStatus.IN_PROGRESS,
                        stepCount = 3,
                        updatedAtEpochMs = 1_740_000_250_000L,
                        isCloud = false,
                        localProjectId = stableProjectId,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                        hasResolvedTitle = true,
                    ),
                ),
            ),
        )
        val coldRenamed = coldStore.state.value.summaries.first { it.cascadeId == "cas-cold-1" }
        assertEquals("After Rename", coldRenamed.title)
        assertEquals("NewApp", coldRenamed.projectSlug)
        assertEquals("file:///Users/dev/workspace/NewApp", coldRenamed.workspaceUri)
    }

    @Test
    fun backgroundEnrichedWorkspacesReconcilesRenamedLocalProjectAndSummariesAndPersistsShard() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = ConversationSyncStore(scope = backgroundScope, projectionStorage = storage)
        val stableProjectId = "cccccccc-dddd-4eee-8fff-111111111111"

        // 1. Initial fast sync (`awaitLocalProjectIndex = false`):
        //    GetWorkspaceInfos returns the renamed NewApp folder without localProjectId,
        //    while historical conversations carry pre-rename OldApp / OldApp (2) URIs with stable localProjectId
        //    and a brand-new conversation under NewApp has not yet been bound to localProjectId.
        store.applyHandshake(
            host = testHost,
            handshake = BackendHandshakeResult(
                latencyMs = 10,
                workspaces = listOf(
                    WorkspaceInfo(
                        workspaceUri = "file:///Users/dev/workspace/NewApp",
                        displayName = "NewApp",
                        activeBranch = "main",
                        isCloud = false,
                        localProjectId = null,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                    ),
                ),
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-new-1",
                        title = "Post-rename chat",
                        projectSlug = "NewApp",
                        workspaceUri = "file:///Users/dev/workspace/NewApp",
                        branchName = "main",
                        status = CortexStepStatus.DONE,
                        stepCount = 2,
                        updatedAtEpochMs = 1_740_000_200_000L,
                        isCloud = false,
                        localProjectId = null,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                        hasResolvedTitle = true,
                    ),
                    CascadeSummary(
                        cascadeId = "cas-old-1",
                        title = "Pre-rename chat 1",
                        projectSlug = "OldApp",
                        workspaceUri = "file:///Users/dev/workspace/OldApp",
                        branchName = "main",
                        status = CortexStepStatus.DONE,
                        stepCount = 12,
                        updatedAtEpochMs = 1_740_000_100_000L,
                        isCloud = false,
                        localProjectId = stableProjectId,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                        hasResolvedTitle = true,
                    ),
                    CascadeSummary(
                        cascadeId = "cas-old-2",
                        title = "Pre-rename chat 2",
                        projectSlug = "OldApp (2)",
                        workspaceUri = "file:///Users/dev/workspace/OldApp (2)",
                        branchName = "main",
                        status = CortexStepStatus.DONE,
                        stepCount = 8,
                        updatedAtEpochMs = 1_740_000_050_000L,
                        isCloud = false,
                        localProjectId = stableProjectId,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                        hasResolvedTitle = true,
                    ),
                ),
                succeededInstanceUuids = listOf(testHost.instanceId),
                authoritativeSummaryInstanceUuids = listOf(testHost.instanceId),
                authoritativeWorkspaceInstanceUuids = listOf(testHost.instanceId),
            ),
        )
        // Before background ListProjects/ReadProject completes, OldApp is split from NewApp
        // because NewApp workspace does not yet carry stableProjectId.
        assertEquals(
            setOf("NewApp", "OldApp"),
            store.state.value.projects.filterNot { it.isNoProject }.map { it.name }.toSet(),
        )

        // 2. Background ReadProject hydration completes and supplies authoritative localProjectId + NewApp metadata.
        val enrichedWorkspaces = listOf(
            WorkspaceInfo(
                workspaceUri = "file:///Users/dev/workspace/NewApp",
                displayName = "NewApp",
                activeBranch = "main",
                isCloud = false,
                localProjectId = stableProjectId,
                originInstanceUuid = testHost.instanceId,
                originHostName = testHost.hostname,
            ),
        )
        val enrichedSummaries = store.state.value.summaries.map {
            it.copy(
                projectSlug = "NewApp",
                workspaceUri = "file:///Users/dev/workspace/NewApp",
            )
        }
        store.applyBackgroundEnrichedWorkspaces(
            hostKey = "host:${testHost.instanceId}",
            host = testHost,
            enrichedWorkspaces = enrichedWorkspaces,
            enrichedSummaries = enrichedSummaries,
        )

        val stateAfterBg = store.state.value
        assertEquals(
            listOf("NewApp"),
            stateAfterBg.projects.filterNot { it.isNoProject }.map { it.name },
            "Background enrichment must merge duplicate pre-rename groups into NewApp",
        )
        assertEquals(stableProjectId, stateAfterBg.projects.single { !it.isNoProject }.localProjectId)
        assertEquals(3, stateAfterBg.summaries.size)
        assertTrue(stateAfterBg.summaries.all { it.projectSlug == "NewApp" })
        assertTrue(stateAfterBg.summaries.all { it.workspaceUri == "file:///Users/dev/workspace/NewApp" })

        // Verify async shard persistence also stores the reconciled renamed project.
        testScheduler.runCurrent()
        testScheduler.advanceUntilIdle()
        val persistedShard = storage.loadAllHostShards().first { it.hostKey == "host:${testHost.instanceId}" }
        assertEquals(listOf("NewApp"), persistedShard.projects.filterNot { it.isNoProject }.map { it.name })
        assertTrue(persistedShard.summaries.all { it.projectSlug == "NewApp" })
    }
}
