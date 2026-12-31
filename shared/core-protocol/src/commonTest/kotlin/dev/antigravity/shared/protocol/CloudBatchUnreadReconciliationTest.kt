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
        lastUserViewSec: Long? = null,
        runStatus: Long = 1L,
        notFullyIdle: Boolean = false,
        archived: Boolean = false,
        stepCount: Long = 6L,
    ): ByteArray {
        var conv = pbStr(1, title) +
            pbVarint(2, stepCount) +
            pbLen(3, pbVarint(1, updatedEpochSec)) +
            pbStr(4, id) +
            pbVarint(5, runStatus)
        if (lastUserViewSec != null || archived) {
            var annot = ByteArray(0)
            if (archived) annot += pbVarint(4, 1L)
            if (lastUserViewSec != null) annot += pbLen(7, pbVarint(1, lastUserViewSec))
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

        // Raw decode lacks sibling context so never-viewed entry starts read.
        assertFalse(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-fresh").isUnread)

        val trackedBuckets = AntigravityKmpRpcClient.reconcileBatchUnreadStates(byId, nowMs = nowMs)

        assertTrue("__cloud__" in trackedBuckets)
        assertFalse(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-viewed").isUnread)
        assertTrue(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-fresh").isUnread)
        assertFalse(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-running").isUnread)
        assertFalse(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-bg").isUnread)
        assertFalse(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-archived").isUnread)
        assertFalse(byId.getValue("v1/default/jetski_remote_agents_3p/cloud-old").isUnread)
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
}
