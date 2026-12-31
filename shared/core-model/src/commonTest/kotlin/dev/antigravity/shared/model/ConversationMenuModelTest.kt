package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConversationMenuModelTest {

    private fun sampleSummary(
        id: String = "cascade-001",
        status: CortexStepStatus = CortexStepStatus.DONE,
        isPinned: Boolean = false,
        isUnread: Boolean = false,
        isArchived: Boolean = false,
        totalAdditions: Int = 0,
        totalDeletions: Int = 0,
    ): CascadeSummary = CascadeSummary(
        cascadeId = id,
        title = "Refactor menu model",
        projectSlug = "pocketion",
        workspaceUri = "file:///Users/dev/pocketion",
        status = status,
        stepCount = 4,
        isPinned = isPinned,
        isArchived = isArchived,
        isUnread = isUnread,
        totalAdditions = totalAdditions,
        totalDeletions = totalDeletions,
    )

    @Test
    fun chatSurfaceGroupOrderAndItemsWithForkAndDiff() {
        val groups = ConversationMenuModel.build(
            surface = ConversationMenuSurface.CHAT,
            conversation = sampleSummary(totalAdditions = 128, totalDeletions = 14),
            hasForkableStep = true,
        )

        assertEquals(
            listOf(
                ConversationMenuGroupId.LOOK,
                ConversationMenuGroupId.CHANGE,
                ConversationMenuGroupId.PUT_AWAY,
            ),
            groups.map { it.id },
        )

        assertEquals(
            listOf(
                ConversationMenuItemId.OVERVIEW,
                ConversationMenuItemId.BACKGROUND_TASKS,
                ConversationMenuItemId.SYNC_TO_NOTEBOOK_LM,
            ),
            groups[0].items.map { it.id },
        )
        val artifacts = groups[0].items[0]
        assertEquals("Artifacts", artifacts.labelEn)
        assertEquals("产物", artifacts.labelZh)
        assertEquals("+128 \u221214", artifacts.subtitle)
        assertEquals("Background tasks", groups[0].items[1].labelEn)
        assertEquals("后台任务", groups[0].items[1].labelZh)
        assertEquals("Sync to NotebookLM", groups[0].items[2].labelEn)
        assertEquals("同步到 NotebookLM", groups[0].items[2].labelZh)
        assertNull(groups[0].items[2].subtitle)

        val syncingGroups = ConversationMenuModel.build(
            surface = ConversationMenuSurface.CHAT,
            conversation = sampleSummary(),
            notebookSyncSubtitle = UeWords.sourceWriting(AppLanguage.ENGLISH),
        )
        assertEquals(
            "Your agent is writing",
            syncingGroups.first { it.id == ConversationMenuGroupId.LOOK }
                .items.first { it.id == ConversationMenuItemId.SYNC_TO_NOTEBOOK_LM }
                .subtitle,
        )

        assertEquals(
            listOf(
                ConversationMenuItemId.PIN_TOGGLE,
                ConversationMenuItemId.RENAME,
                ConversationMenuItemId.FORK,
                ConversationMenuItemId.COPY_ID,
            ),
            groups[1].items.map { it.id },
        )
        assertEquals("Pin", groups[1].items.first().labelEn)
        assertEquals("置顶", groups[1].items.first().labelZh)
        val fork = groups[1].items[2]
        assertEquals(listOf("Current folder", "New Git worktree"), fork.submenu.map { it.labelEn })
        assertEquals(
            listOf(ForkConversationTarget.CURRENT_WORKSPACE, ForkConversationTarget.NEW_WORKTREE),
            fork.submenu.map { it.forkTarget },
        )

        assertEquals(
            listOf(ConversationMenuItemId.ARCHIVE_TOGGLE, ConversationMenuItemId.DELETE),
            groups[2].items.map { it.id },
        )
        assertFalse(groups[2].items[0].isDestructive)
        assertTrue(groups[2].items[1].isDestructive)
        assertTrue(groups[2].items[1].needsConfirm)
    }

    @Test
    fun chatSurfaceOmitsForkWithoutForkableStepAndOmitsStopEvenWhenRunning() {
        val groups = ConversationMenuModel.build(
            surface = ConversationMenuSurface.CHAT,
            conversation = sampleSummary(status = CortexStepStatus.IN_PROGRESS),
            hasForkableStep = false,
        )

        assertFalse(groups.any { it.id == ConversationMenuGroupId.NOW })
        val allIds = groups.flatMap { it.items }.map { it.id }
        assertFalse(ConversationMenuItemId.STOP in allIds)
        assertFalse(ConversationMenuItemId.FORK in allIds)
        assertFalse(ConversationMenuItemId.UNREAD_TOGGLE in allIds)
        assertNull(groups.first { it.id == ConversationMenuGroupId.LOOK }.items.first().subtitle)
    }

    @Test
    fun listSurfaceShowsStopOnlyWhenRunningAndIncludesUnreadToggle() {
        val runningGroups = ConversationMenuModel.build(
            surface = ConversationMenuSurface.LIST,
            conversation = sampleSummary(
                status = CortexStepStatus.IN_PROGRESS,
                isPinned = true,
                isUnread = true,
                isArchived = true,
            ),
            hasForkableStep = true,
        )

        assertEquals(
            listOf(
                ConversationMenuGroupId.NOW,
                ConversationMenuGroupId.CHANGE,
                ConversationMenuGroupId.PUT_AWAY,
            ),
            runningGroups.map { it.id },
        )

        assertEquals(listOf(ConversationMenuItemId.STOP), runningGroups[0].items.map { it.id })
        assertEquals("Unpin", runningGroups[1].items[0].labelEn)
        assertEquals("取消置顶", runningGroups[1].items[0].labelZh)
        assertEquals("Mark as read", runningGroups[1].items[1].labelEn)
        assertEquals("标为已读", runningGroups[1].items[1].labelZh)
        assertEquals(
            listOf(
                ConversationMenuItemId.PIN_TOGGLE,
                ConversationMenuItemId.UNREAD_TOGGLE,
                ConversationMenuItemId.RENAME,
                ConversationMenuItemId.COPY_ID,
            ),
            runningGroups[1].items.map { it.id },
        )
        assertEquals("Unarchive", runningGroups[2].items[0].labelEn)
        assertEquals("取消归档", runningGroups[2].items[0].labelZh)

        val idleGroups = ConversationMenuModel.build(
            surface = ConversationMenuSurface.LIST,
            conversation = sampleSummary(status = CortexStepStatus.DONE),
        )
        assertEquals(
            listOf(
                ConversationMenuGroupId.CHANGE,
                ConversationMenuGroupId.PUT_AWAY,
            ),
            idleGroups.map { it.id },
        )
        assertEquals("Mark as unread", idleGroups[0].items[1].labelEn)
        assertEquals("标为未读", idleGroups[0].items[1].labelZh)
    }

    @Test
    fun emptyGroupsArePrunedForUnpersistedDraft() {
        val groups = ConversationMenuModel.build(
            surface = ConversationMenuSurface.CHAT,
            conversation = null,
            showOverview = false,
        )
        assertEquals(listOf(ConversationMenuGroupId.LOOK), groups.map { it.id })
        assertEquals(listOf(ConversationMenuItemId.BACKGROUND_TASKS), groups.single().items.map { it.id })
        assertTrue(groups.all { it.items.isNotEmpty() })
    }

    @Test
    fun actionFeedbackBuildersMatchExactCopyAndDurations() {
        val pinned = ActionFeedback.confirmedPin("1", isPinned = true)
        assertEquals("Pinned to the top", pinned.textEn)
        assertEquals("已置顶", pinned.textZh)
        assertEquals("Undo", pinned.action?.labelEn)
        assertEquals("撤销", pinned.action?.labelZh)
        assertEquals(3000L, pinned.autoDismissMs)
        assertNull(ActionFeedback.confirmedPin("1b", isPinned = false).action)

        val read = ActionFeedback.markedRead("1c")
        assertEquals("Marked as read" to "已标为已读", read.textEn to read.textZh)
        assertEquals("Undo", read.action?.labelEn)

        val archived = ActionFeedback.confirmedArchive("2", isArchived = true)
        assertEquals("Archived", archived.textEn)
        assertEquals("已归档", archived.textZh)
        assertNotNull(archived.action)
        assertEquals("Undo", archived.action?.labelEn)
        assertEquals("撤销", archived.action?.labelZh)
        assertEquals(3000L, archived.autoDismissMs)

        val unarchived = ActionFeedback.confirmedArchive("3", isArchived = false)
        assertEquals("Moved back to the list", unarchived.textEn)
        assertEquals("已移回列表", unarchived.textZh)
        assertNull(unarchived.action)
        assertEquals(2000L, unarchived.autoDismissMs)

        val offlineReason = ActionFeedback.resolveFailureReason(
            hostName = "MacBook",
            isHostOffline = true,
            isMethodUnimplemented = false,
        )
        assertEquals("MacBook is offline", offlineReason.first)
        val failed = ActionFeedback.failedPin("4", isPinning = true, reasonEn = offlineReason.first, reasonZh = offlineReason.second)
        assertEquals("Couldn’t pin \u00B7 MacBook is offline", failed.textEn)
        assertEquals("Retry", failed.action?.labelEn)
        assertEquals(3000L, failed.autoDismissMs)

        val unimplementedReason = ActionFeedback.resolveFailureReason(
            hostName = "MacBook",
            isHostOffline = false,
            isMethodUnimplemented = true,
        )
        assertEquals("Needs a newer Antigravity", unimplementedReason.first)

        val notReverted = ActionFeedback.failedRevertFile("6", "internal/limits/limiter.go", reasonEn = "MacBook is offline", reasonZh = "MacBook 已离线")
        assertEquals("Couldn’t revert limiter.go \u00B7 MacBook is offline", notReverted.textEn)
        assertEquals("无法还原 limiter.go \u00B7 MacBook 已离线", notReverted.textZh)
        assertEquals("Retry", notReverted.action?.labelEn)

        val pinning = ActionFeedback.pendingPin("5", isPinning = true)
        assertNull(pinning.autoDismissMs)
        assertEquals("Pinning\u2026", pinning.textEn)
    }
}
