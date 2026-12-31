package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CloudBatchUnreadReconciliationTest {
    private val nowMs: Long = 1_780_000_000_000L

    private fun pbVarint(field: Int, value: Long): ByteArray =
        ProtobufStepCodec.encodeVarint(((field shl 3) or 0).toULong()) +
            ProtobufStepCodec.encodeVarint(value.toULong())

    private fun pbLen(field: Int, payload: ByteArray): ByteArray =
        ProtobufStepCodec.encodeVarint(((field shl 3) or 2).toULong()) +
            ProtobufStepCodec.encodeVarint(payload.size.toULong()) + payload

    private fun pbStr(field: Int, text: String): ByteArray =
        pbLen(field, text.encodeToByteArray())

    private fun buildCloudEntry(
        id: String,
        title: String,
        updatedEpochSec: Long,
        updatedNanos: Long = 0L,
        lastUserViewSec: Long? = null,
        lastUserViewNanos: Long = 0L,
        markedAsUnread: Boolean = false,
        runStatus: Long = 1L,
        notFullyIdle: Boolean = false,
        archived: Boolean = false,
        stepCount: Long = 6L,
    ): ByteArray {
        var modTs = pbVarint(1, updatedEpochSec)
        if (updatedNanos > 0L) modTs += pbVarint(2, updatedNanos)
        var conv = pbStr(1, title) +
            pbVarint(2, stepCount) +
            pbLen(3, modTs) +
            pbStr(4, id) +
            pbVarint(5, runStatus)
        if (lastUserViewSec != null || archived || markedAsUnread) {
            var annot = ByteArray(0)
            if (archived) annot += pbVarint(4, 1L)
            if (lastUserViewSec != null) {
                var viewTs = pbVarint(1, lastUserViewSec)
                if (lastUserViewNanos > 0L) viewTs += pbVarint(2, lastUserViewNanos)
                annot += pbLen(7, viewTs)
            }
            if (markedAsUnread) annot += pbVarint(8, 1L)
            conv += pbLen(15, annot)
        }
        if (notFullyIdle) {
            conv += pbVarint(21, 1L)
        }
        return conv
    }

    @Test
    fun directCloudNeverViewedRecentConversationBecomesUnreadWhenSiblingTracksViewTime() {
        val nowSec = nowMs / 1000L
        val viewedEntry = buildCloudEntry(
            id = "v1/default/jetski_remote_agents_3p/cloud-viewed",
            title = "Previously Viewed Cloud Task",
            updatedEpochSec = nowSec - 600L,
            lastUserViewSec = nowSec - 300L,
        )
        val neverViewedFreshEntry = buildCloudEntry(
            id = "v1/default/jetski_remote_agents_3p/cloud-fresh",
            title = "Brand New Completed Cloud Task",
            updatedEpochSec = nowSec - 15L,
            lastUserViewSec = null,
        )
        val stillRunningEntry = buildCloudEntry(
            id = "v1/default/jetski_remote_agents_3p/cloud-running",
            title = "Active Cloud Task",
            updatedEpochSec = nowSec - 10L,
            lastUserViewSec = null,
            runStatus = 2L,
        )
        val backgroundWorkingEntry = buildCloudEntry(
            id = "v1/default/jetski_remote_agents_3p/cloud-bg",
            title = "Background Worker Cloud Task",
            updatedEpochSec = nowSec - 20L,
            lastUserViewSec = null,
            runStatus = 1L,
            notFullyIdle = true,
        )
        val archivedEntry = buildCloudEntry(
            id = "v1/default/jetski_remote_agents_3p/cloud-archived",
            title = "Archived Cloud Task",
            updatedEpochSec = nowSec - 30L,
            lastUserViewSec = null,
            archived = true,
        )
        val staleOlderThanWeekEntry = buildCloudEntry(
            id = "v1/default/jetski_remote_agents_3p/cloud-old",
            title = "Old Unopened Cloud Task",
            updatedEpochSec = nowSec - (8L * 86_400L),
            lastUserViewSec = null,
        )

        val listResp = pbLen(1, viewedEntry) +
            pbLen(1, neverViewedFreshEntry) +
            pbLen(1, stillRunningEntry) +
            pbLen(1, backgroundWorkingEntry) +
            pbLen(1, archivedEntry) +
            pbLen(1, staleOlderThanWeekEntry)

        val page = DirectOnePlatformCodec.decodeListConversationsResponse(listResp)
        val byId = page.summaries.associateBy { it.cascadeId }.toMutableMap()

        // Matches live boq-jetski _.rBc directly during decode: any idle, non-archived Cloud
        // conversation without lastUserViewTime has lastModifiedTime.seconds > 0 -> unread.
        assertFalse(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-viewed").isUnread)
        assertTrue(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-fresh").isUnread)
        assertTrue(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-old").isUnread)
        assertFalse(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-running").isUnread)
        assertFalse(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-bg").isUnread)
        assertFalse(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-archived").isUnread)

        val trackedBuckets = AntigravityKmpRpcClient.reconcileBatchUnreadStates(byId, nowMs = nowMs)

        assertTrue("__cloud__" in trackedBuckets)
        assertFalse(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-viewed").isUnread)
        assertTrue(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-fresh").isUnread)
        assertTrue(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-old").isUnread)
        assertFalse(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-running").isUnread)
        assertFalse(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-bg").isUnread)
        assertFalse(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-archived").isUnread)
    }

    @Test
    fun knownTrackedCloudBucketPersistsAcrossSubsequentPagesWithoutViewedSiblings() {
        val page2Unviewed = CascadeSummary(
            cascadeId = "v1/default/jetski_remote_agents_3p/cloud-page2",
            title = "Cloud Page 2 Task",
            projectSlug = "sample-repo",
            workspaceUri = "cloud://owner/sample-repo",
            status = CortexStepStatus.DONE,
            stepCount = 5,
            updatedAtEpochMs = nowMs - 120_000L,
            isUnread = false,
            isCloud = true,
            lastUserViewTimeEpochMs = null,
            hasAuthoritativeAnnotations = true,
        )
        val unknownTime = page2Unviewed.copy(
            cascadeId = "v1/default/jetski_remote_agents_3p/cloud-no-time",
            updatedAtEpochMs = 0L,
        )
        val cancelled = page2Unviewed.copy(
            cascadeId = "v1/default/jetski_remote_agents_3p/cloud-cancelled",
            status = CortexStepStatus.CANCELLED,
        )
        val map = linkedMapOf(
            page2Unviewed.cascadeId to page2Unviewed,
            unknownTime.cascadeId to unknownTime,
            cancelled.cascadeId to cancelled,
        )

        val tracked = AntigravityKmpRpcClient.reconcileBatchUnreadStates(
            map = map,
            nowMs = nowMs,
            knownTrackedBuckets = setOf("__cloud__"),
        )

        assertEquals(setOf("__cloud__"), tracked)
        assertTrue(map.getValue(page2Unviewed.cascadeId).isUnread)
        assertFalse(map.getValue(unknownTime.cascadeId).isUnread)
        assertFalse(map.getValue(cancelled.cascadeId).isUnread)
    }

    private fun extractTopLevelMessage(bytes: ByteArray, targetField: Int): ByteArray? {
        val offset = intArrayOf(0)
        while (offset[0] < bytes.size) {
            val tag = ProtobufStepCodec.readVarint(bytes, offset) ?: break
            val field = (tag shr 3).toInt()
            val wire = (tag and 0x07UL).toInt()
            when (wire) {
                0 -> ProtobufStepCodec.readVarint(bytes, offset)
                2 -> {
                    val len = ProtobufStepCodec.readVarint(bytes, offset)?.toInt() ?: break
                    val slice = bytes.copyOfRange(offset[0], offset[0] + len)
                    offset[0] += len
                    if (field == targetField) return slice
                }
                else -> break
            }
        }
        return null
    }

    private fun extractMaskPaths(reqBytes: ByteArray): List<String> {
        val maskBytes = extractTopLevelMessage(reqBytes, targetField = 2) ?: return emptyList()
        val paths = mutableListOf<String>()
        val offset = intArrayOf(0)
        while (offset[0] < maskBytes.size) {
            val tag = ProtobufStepCodec.readVarint(maskBytes, offset) ?: break
            val field = (tag shr 3).toInt()
            val wire = (tag and 0x07UL).toInt()
            if (field == 1 && wire == 2) {
                val len = ProtobufStepCodec.readVarint(maskBytes, offset)?.toInt() ?: break
                paths.add(maskBytes.copyOfRange(offset[0], offset[0] + len).decodeToString())
                offset[0] += len
            } else {
                break
            }
        }
        return paths
    }

    private fun extractConfigFields(reqBytes: ByteArray): Map<Int, Any> {
        val cfgBytes = extractTopLevelMessage(reqBytes, targetField = 1) ?: return emptyMap()
        val fields = linkedMapOf<Int, Any>()
        val offset = intArrayOf(0)
        while (offset[0] < cfgBytes.size) {
            val tag = ProtobufStepCodec.readVarint(cfgBytes, offset) ?: break
            val field = (tag shr 3).toInt()
            val wire = (tag and 0x07UL).toInt()
            when (wire) {
                0 -> fields[field] = ProtobufStepCodec.readVarint(cfgBytes, offset)?.toLong() ?: 0L
                2 -> {
                    val len = ProtobufStepCodec.readVarint(cfgBytes, offset)?.toInt() ?: break
                    fields[field] = cfgBytes.copyOfRange(offset[0], offset[0] + len).decodeToString()
                    offset[0] += len
                }
                else -> break
            }
        }
        return fields
    }

    @Test
    fun upsertConversationConfigEncodesMarkedAsUnreadAndServerStampedViewTime() {
        val markReadReq = DirectOnePlatformCodec.encodeUpsertConversationConfigRequest(
            interactionId = "v1/default/jetski_remote_agents_3p/cid-1",
            markedAsUnread = false,
            updateLastUserViewTime = true,
        )
        assertEquals(listOf("marked_as_unread", "last_user_view_time"), extractMaskPaths(markReadReq))
        val readCfg = extractConfigFields(markReadReq)
        assertEquals("v1/default/jetski_remote_agents_3p/cid-1", readCfg[1])
        assertFalse(readCfg.containsKey(6), "Server stamps last_user_view_time from update_mask without client field 6")

        val markUnreadReq = DirectOnePlatformCodec.encodeUpsertConversationConfigRequest(
            interactionId = "v1/default/jetski_remote_agents_3p/cid-1",
            markedAsUnread = true,
            updateLastUserViewTime = false,
        )
        assertEquals(listOf("marked_as_unread"), extractMaskPaths(markUnreadReq))
        val unreadCfg = extractConfigFields(markUnreadReq)
        assertEquals(1L, unreadCfg[5])
        assertFalse("last_user_view_time" in extractMaskPaths(markUnreadReq))
    }

    @Test
    fun jsonDecoderDoesNotShortCircuitOnMarkedAsUnreadFalseAndExcludesOfflineCache() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val newerReplyAfterRead = json.parseToJsonElement(
            """
            {
              "summary": "Previously Read Chat With New Reply",
              "stepCount": 5,
              "status": "CASCADE_RUN_STATUS_IDLE",
              "lastModifiedTime": "2026-12-31T06:10:00Z",
              "annotations": {
                "markedAsUnread": false,
                "lastUserViewTime": "2026-12-31T06:00:00Z"
              }
            }
            """.trimIndent(),
        ) as kotlinx.serialization.json.JsonObject
        val decodedNewer = JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry("cid-newer", newerReplyAfterRead)
        assertTrue(
            decodedNewer?.isUnread == true,
            "markedAsUnread=false must fall through to lastModifiedTime > lastUserViewTime",
        )

        val offlineCache = json.parseToJsonElement(
            """
            {
              "summary": "Offline Cached Chat",
              "stepCount": 4,
              "status": "CASCADE_RUN_STATUS_IDLE",
              "lastModifiedTime": "2026-12-31T06:10:00Z",
              "offlineRemoteControlCache": true,
              "annotations": {
                "markedAsUnread": true
              }
            }
            """.trimIndent(),
        ) as kotlinx.serialization.json.JsonObject
        val decodedOffline = JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry("cid-offline", offlineCache)
        assertFalse(
            decodedOffline?.isUnread == true,
            "offlineRemoteControlCache=true must never decode as unread",
        )

        val proactiveChat = json.parseToJsonElement(
            """
            {
              "summary": "Proactive Chat",
              "stepCount": 3,
              "status": "CASCADE_RUN_STATUS_IDLE",
              "lastModifiedTime": "2026-12-31T06:10:00Z",
              "annotations": {
                "tags": ["proactive_chat"],
                "markedAsUnread": true
              }
            }
            """.trimIndent(),
        ) as kotlinx.serialization.json.JsonObject
        val decodedProactive = JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry("cid-proactive", proactiveChat)
        assertFalse(
            decodedProactive?.isUnread == true,
            "proactive_chat tag must never decode as unread",
        )

        // Direct OnePlatform Cloud proto field 33 (offline_remote_control_cache) & annotations.tags (field 3)
        val offlineProto = buildCloudEntry(
            id = "v1/default/jetski_remote_agents_3p/cloud-offline-cache",
            title = "Offline Cached Cloud",
            updatedEpochSec = (nowMs / 1000L) - 10L,
            lastUserViewSec = (nowMs / 1000L) - 300L,
        ) + pbVarint(33, 1L)
        val proactiveProto = pbStr(1, "Proactive Cloud") +
            pbVarint(2, 4L) +
            pbLen(3, pbVarint(1, (nowMs / 1000L) - 10L)) +
            pbStr(4, "v1/default/jetski_remote_agents_3p/cloud-proactive") +
            pbVarint(5, 1L) +
            pbLen(15, pbStr(3, "proactive") + pbVarint(8, 1L))
        val page = DirectOnePlatformCodec.decodeListConversationsResponse(
            pbLen(1, offlineProto) + pbLen(1, proactiveProto),
        )
        val byId = page.summaries.associateBy { it.cascadeId }
        assertFalse(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-offline-cache").isUnread)
        assertFalse(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-proactive").isUnread)
    }

    @Test
    fun directCloudWholeSecondBoundaryAndMarkedAsUnreadMatchBoqJetski() {
        val baseSec = nowMs / 1000L
        // Same second: lastModified = T.800s, lastUserView = T.100s -> floor(T.800) = T > T.100 is false (read)
        val sameSecondRead = buildCloudEntry(
            id = "v1/default/jetski_remote_agents_3p/same-sec",
            title = "Same Second Viewed",
            updatedEpochSec = baseSec,
            updatedNanos = 800_000_000L,
            lastUserViewSec = baseSec,
            lastUserViewNanos = 100_000_000L,
        )
        // Next second: lastModified = (T+1).000s, lastUserView = T.800s -> (T+1) > T.800 is true (unread)
        val nextSecondUnread = buildCloudEntry(
            id = "v1/default/jetski_remote_agents_3p/next-sec",
            title = "Next Second Reply",
            updatedEpochSec = baseSec + 1L,
            updatedNanos = 0L,
            lastUserViewSec = baseSec,
            lastUserViewNanos = 800_000_000L,
        )
        // Explicit markedAsUnread=true overrides newer lastUserViewTime
        val explicitUnread = buildCloudEntry(
            id = "v1/default/jetski_remote_agents_3p/marked-unread",
            title = "Explicitly Marked Unread",
            updatedEpochSec = baseSec - 600L,
            lastUserViewSec = baseSec - 10L,
            markedAsUnread = true,
        )
        // Archived overrides explicit markedAsUnread=true
        val archivedMarkedUnread = buildCloudEntry(
            id = "v1/default/jetski_remote_agents_3p/archived-marked-unread",
            title = "Archived Marked Unread",
            updatedEpochSec = baseSec - 600L,
            markedAsUnread = true,
            archived = true,
        )

        val page = DirectOnePlatformCodec.decodeListConversationsResponse(
            pbLen(1, sameSecondRead) +
                pbLen(1, nextSecondUnread) +
                pbLen(1, explicitUnread) +
                pbLen(1, archivedMarkedUnread),
        )
        val byId = page.summaries.associateBy { it.cascadeId }
        assertFalse(byId.getValue("v1/default/jetski_remote_agents_3p/same-sec").isUnread)
        assertTrue(byId.getValue("v1/default/jetski_remote_agents_3p/next-sec").isUnread)
        assertTrue(byId.getValue("v1/default/jetski_remote_agents_3p/marked-unread").isUnread)
        assertFalse(byId.getValue("v1/default/jetski_remote_agents_3p/archived-marked-unread").isUnread)
    }

    @Test
    fun decodeUpsertConversationConfigResponseExtractsServerStampedViewTime() {
        val sec = 1_780_000_123L
        val nanos = 250_000_000L
        val cfg = pbStr(1, "v1/default/jetski_remote_agents_3p/cid-1") +
            pbVarint(5, 0L) +
            pbLen(6, pbVarint(1, sec) + pbVarint(2, nanos))
        val resp = pbLen(1, cfg)

        assertEquals(sec * 1000L + 250L, DirectOnePlatformCodec.decodeUpsertConversationConfigResponse(resp))

        val noTimeResp = pbLen(1, pbStr(1, "v1/default/jetski_remote_agents_3p/cid-1") + pbVarint(5, 1L))
        assertEquals(null, DirectOnePlatformCodec.decodeUpsertConversationConfigResponse(noTimeResp))
    }

    @Test
    fun jsonDecoderExcludesArchivedFromUnreadAndAppliesCloudWholeSecondComparison() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val archivedObj = json.parseToJsonElement(
            """
            {
              "summary": "Archived Cloud Chat",
              "stepCount": 4,
              "status": "CASCADE_RUN_STATUS_IDLE",
              "lastModifiedTime": "2026-12-31T06:10:00Z",
              "annotations": {
                "archived": true,
                "markedAsUnread": true
              }
            }
            """.trimIndent(),
        ) as kotlinx.serialization.json.JsonObject
        val decodedArchived = JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
            "v1/default/jetski_remote_agents_3p/archived-json",
            archivedObj,
        )
        assertFalse(decodedArchived?.isUnread == true, "Archived JSON summary must never decode as unread")

        val sameSecondCloud = json.parseToJsonElement(
            """
            {
              "summary": "Same Second Cloud JSON",
              "stepCount": 4,
              "status": "CASCADE_RUN_STATUS_IDLE",
              "lastModifiedTime": "2026-12-31T06:10:00.800Z",
              "annotations": {
                "lastUserViewTime": "2026-12-31T06:10:00.200Z"
              }
            }
            """.trimIndent(),
        ) as kotlinx.serialization.json.JsonObject
        val decodedSameSecond = JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
            "v1/default/jetski_remote_agents_3p/same-sec-json",
            sameSecondCloud,
        )
        assertFalse(decodedSameSecond?.isUnread == true, "Cloud whole-second comparison must match _.rBc")
    }

    @Test
    fun mergeSummaryIntoPreservesAuthoritativeCloudUnreadAndNullViewTime() {
        val client = AntigravityKmpRpcClient(
            host = dev.antigravity.shared.model.RemoteHostInstance(
                instanceId = "test-host",
                hostname = "Test Host",
                endpointUrl = "https://localhost:42100",
            ),
            csrfToken = "test-csrf",
            tlsConfig = TlsEngineConfig(),
        )
        val cid = "v1/default/jetski_remote_agents_3p/cloud-merge"
        val existing = CascadeSummary(
            cascadeId = cid,
            title = "Cloud Merge",
            projectSlug = "sample-repo",
            workspaceUri = "cloud://owner/sample-repo",
            status = CortexStepStatus.DONE,
            stepCount = 6,
            updatedAtEpochMs = nowMs - 60_000L,
            isUnread = false,
            isCloud = true,
            lastUserViewTimeEpochMs = nowMs + 10_000L,
            hasAuthoritativeAnnotations = true,
        )
        val authoritativeUnread = existing.copy(
            isUnread = true,
            lastUserViewTimeEpochMs = null,
            hasAuthoritativeAnnotations = true,
        )
        val map = linkedMapOf(cid to existing)
        client.mergeSummaryInto(incoming = authoritativeUnread, map = map)
        val merged = map.getValue(cid)
        assertTrue(merged.isUnread, "Authoritative server unread must survive mergeSummaryInto")
        assertEquals(null, merged.lastUserViewTimeEpochMs, "Authoritative null server view time must replace stale local timestamp")
    }
}

