package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.CortexStepStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SwarmBoardProtocolTest {

    @Test
    fun parseMembersJsonAndBoardJsonlAssemblesLiveSwarmBoard() {
        val membersJson = """
            {
              "title": "Sample Swarm Audit",
              "members": {
                "coordinator": {
                  "conversation_id": "conv-root-001",
                  "model": "MODEL_GEMINI_4_NEON",
                  "role": "Coordinator",
                  "wake_mode": "working",
                  "killed": false
                },
                "worker-alpha": {
                  "conversation_id": "conv-worker-002",
                  "model": "MODEL_CLAUDE_SONNET_4",
                  "role": "Backend Specialist",
                  "wake_mode": "mentions",
                  "wait_since": "2026-12-17T08:00:00Z",
                  "killed": false
                },
                "worker-retired": {
                  "conversation_id": "conv-worker-003",
                  "model": "MODEL_GEMINI_4_FLASH",
                  "role": "Old Verifier",
                  "killed": true
                }
              }
            }
        """.trimIndent()

        val boardJsonl = """
            {"seq":1,"agent":"coordinator","text":"@worker-alpha Audit cache TTL handling","time":"2026-12-17T07:55:00Z","kind":"brief"}
            {"seq":2,"agent":"worker-alpha","text":"@coordinator Cache TTL audit complete; all monotonic checks pass.","time":"2026-12-17T07:59:00Z","channel":"backend"}
            {"seq":3,"agent":"corrupt-partial-line
        """.trimIndent()

        val roster = SwarmBoardFileCodec.parseMembersJson(membersJson, isConversationRunning = true)
        assertNotNull(roster)
        assertEquals("Sample Swarm Audit", roster.title)
        assertEquals(3, roster.members.size)
        assertEquals("coordinator", roster.members[0].name)
        assertEquals(CortexStepStatus.IN_PROGRESS, roster.members[0].status)
        assertEquals("Gemini 4 Neon", roster.members[0].modelLabel)

        val alpha = roster.members.first { it.name == "worker-alpha" }
        assertEquals("conv-worker-002", alpha.conversationId)
        assertEquals(CortexStepStatus.WAITING, alpha.status)
        assertEquals("mentions", alpha.wakeMode)

        val retired = roster.members.first { it.name == "worker-retired" }
        assertEquals(CortexStepStatus.CANCELLED, retired.status)

        val posts = SwarmBoardFileCodec.parseBoardJsonl(boardJsonl)
        assertEquals(2, posts.size)
        assertEquals(240_000L, posts[1].createdAtEpochMs - posts[0].createdAtEpochMs)
        assertEquals("", posts[0].timestampLabel)
        assertEquals(listOf("worker-alpha"), posts[0].mentions)
        assertEquals("brief", posts[0].kind)
        assertEquals("backend", posts[1].channel)
        assertEquals(listOf("coordinator"), posts[1].mentions)

        val board = SwarmBoardFileCodec.assembleBoard(
            swarmId = "conv-root-001",
            roster = roster,
            posts = posts,
            isConversationRunning = true,
        )
        assertNotNull(board)
        assertEquals("Sample Swarm Audit", board.title)
        assertEquals(2L, board.headSeq)
        assertEquals(listOf("general", "backend"), board.channels)
        val enrichedAlpha = board.members.first { it.name == "worker-alpha" }
        assertTrue(enrichedAlpha.currentTask?.contains("Cache TTL audit complete") == true)
    }

    @Test
    fun aBoardPostWithoutAReadableTimeSaysOnlyWhatTheComputerSent() {
        val posts = SwarmBoardFileCodec.parseBoardJsonl(
            """
            {"seq":1,"agent":"coordinator","text":"No time"}
            {"seq":2,"agent":"coordinator","text":"A short one","time":"08:00 UTC"}
            {"seq":3,"agent":"coordinator","text":"A long one","time":"some time in the morning"}
            """.trimIndent(),
        )
        assertEquals(listOf(0L, 0L, 0L), posts.map { it.createdAtEpochMs })
        assertEquals(listOf("", "08:00 UTC", ""), posts.map { it.timestampLabel })
    }

    @Test
    fun candidateSwarmDirectoryUrisDeriveFromBrainAndWorkspaceHints() {
        val uris = SwarmBoardFileCodec.candidateSwarmDirectoryUris(
            cascadeId = "cas-demo-123",
            brainPathHints = listOf("file:///Users/dev/.gemini/antigravity/brain/cas-other/plan.md"),
            workspaceUri = "file:///Users/dev/workspace/sample-app",
            standaloneDir = "/Users/dev/.gemini/antigravity/scratch",
        )
        assertEquals(
            listOf("file:///Users/dev/.gemini/antigravity/brain/cas-demo-123/.system_generated/swarm"),
            uris,
        )

        val linuxUris = SwarmBoardFileCodec.candidateSwarmDirectoryUris(
            cascadeId = "cas-linux-456",
            workspaceUri = "file:///home/dev/repos/demo",
        )
        assertEquals(
            listOf("file:///home/dev/.gemini/antigravity/brain/cas-linux-456/.system_generated/swarm"),
            linuxUris,
        )
    }

    @Test
    fun parseRemoteAnchorJsonExtractsSwarmId() {
        val anchor = SwarmBoardFileCodec.parseRemoteAnchorJson(
            """{"backend":"cloud","swarm_id":"swarm-cloud-999"}""",
        )
        assertNotNull(anchor)
        assertEquals("swarm-cloud-999", anchor.swarmId)
        assertEquals("cloud", anchor.backend)
        assertNull(SwarmBoardFileCodec.parseRemoteAnchorJson("{}"))
    }

    @Test
    fun directOnePlatformSwarmCodecsEncodeAndDecodeVerifiedFields() {
        val overviewReq = DirectOnePlatformCodec.encodeGetSwarmOverviewRequest(
            swarmId = "swarm-001",
            podPageSize = 10,
            includeVms = false,
        )
        assertTrue(overviewReq.isNotEmpty())

        val overviewRespBytes = DirectOnePlatformCodec.ProtoWriter().apply {
            writeStringField(1, "swarm-001")
            writeStringField(4, "Cloud Swarm Overview")
            writeInt32Field(5, 1) // SWARM_STATE_ACTIVE
            writeInt64Field(7, 42L)
            writeStringField(8, "conv-coord-001")
            writeMessageField(
                14,
                DirectOnePlatformCodec.ProtoWriter().apply {
                    writeStringField(1, "general")
                }.toByteArray(),
            )
            writeInt64Field(22, 2L)
            writeInt64Field(23, 1L)
        }.toByteArray()

        val decodedOverview = DirectOnePlatformCodec.decodeGetSwarmOverviewResponse(overviewRespBytes)
        assertNotNull(decodedOverview)
        assertEquals("swarm-001", decodedOverview.swarmId)
        assertEquals("Cloud Swarm Overview", decodedOverview.title)
        assertTrue(decodedOverview.isActive)
        assertEquals(42L, decodedOverview.headSeq)
        assertEquals("conv-coord-001", decodedOverview.coordinatorConversationId)
        assertEquals(listOf("general"), decodedOverview.channels)

        val membersRespBytes = DirectOnePlatformCodec.ProtoWriter().apply {
            writeMessageField(
                1,
                DirectOnePlatformCodec.ProtoWriter().apply {
                    writeStringField(1, "ios-worker")
                    writeInt32Field(2, 2) // WORKER
                    writeStringField(3, "MODEL_GEMINI_4_NEON")
                    writeStringField(4, "conv-ios-worker")
                    writeInt32Field(5, 2) // RUNNING
                    writeInt32Field(8, 2) // MENTIONS
                }.toByteArray(),
            )
            writeStringField(2, "next-tok")
        }.toByteArray()

        val membersPage = DirectOnePlatformCodec.decodeListSwarmMembersResponse(membersRespBytes)
        assertEquals(1, membersPage.members.size)
        assertEquals("ios-worker", membersPage.members[0].name)
        assertEquals("conv-ios-worker", membersPage.members[0].conversationId)
        assertEquals(CortexStepStatus.WAITING, membersPage.members[0].status)
        assertEquals("next-tok", membersPage.nextPageToken)

        val messagesRespBytes = DirectOnePlatformCodec.ProtoWriter().apply {
            writeMessageField(
                1,
                DirectOnePlatformCodec.ProtoWriter().apply {
                    writeInt64Field(1, 7L)
                    writeStringField(2, "ios-worker")
                    writeStringField(3, "mobile")
                    writeStringField(5, "@coordinator Fixed navigation sheet")
                    writeInt32Field(7, 1) // POST
                    writeStringField(8, "coordinator")
                }.toByteArray(),
            )
            writeInt64Field(3, 7L)
        }.toByteArray()

        val messagesPage = DirectOnePlatformCodec.decodeListSwarmMessagesResponse(messagesRespBytes)
        assertEquals(1, messagesPage.posts.size)
        assertEquals(7L, messagesPage.headSeq)
        assertEquals("ios-worker", messagesPage.posts[0].author)
        assertEquals("mobile", messagesPage.posts[0].channel)
        assertEquals(listOf("coordinator"), messagesPage.posts[0].mentions)

        // Verify ReadRequestPolicy whitelists Swarm read RPCs & TTL policy assigns non-zero TTLs
        assertTrue(ReadRequestPolicy.isWhitelistedReadOnlyMethod("GetSwarmOverview"))
        assertTrue(ReadRequestPolicy.isWhitelistedReadOnlyMethod("ListSwarmMembers"))
        assertTrue(ReadRequestPolicy.isWhitelistedReadOnlyMethod("ListSwarmMessages"))
        assertTrue(ReadRequestPolicy.isWhitelistedReadOnlyMethod("GetStandaloneDir"))
        assertFalse(ReadRequestPolicy.isMutatingWriteMethod("GetSwarmOverview"))
        assertEquals(
            ReadTtlPolicy.SWARM_ACTIVE_MS,
            ReadTtlPolicy.defaultTtlMsForMethod("GetSwarmOverview", isRunningConversation = true),
        )
        assertEquals(
            ReadTtlPolicy.SWARM_SETTLED_MS,
            ReadTtlPolicy.defaultTtlMsForMethod("ListSwarmMessages", isRunningConversation = false),
        )
    }
}
