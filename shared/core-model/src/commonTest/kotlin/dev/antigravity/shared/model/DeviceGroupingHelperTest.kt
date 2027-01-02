package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class DeviceGroupingHelperTest {

    @Test
    fun computerCollapseIdIsStablePerComputerAndCloud() {
        assertEquals("computer:cloud", DeviceGroupingHelper.computerCollapseId(isCloud = true, hostKey = "cloud"))
        assertEquals("computer:macbook-pro", DeviceGroupingHelper.computerCollapseId(isCloud = false, hostKey = "MacBook Pro"))
    }

    @Test
    fun computerAndProjectVoiceLabelsKeepStateSeparateAndStatusLast() {
        val counts = SidebarTaskStatusCounts(waitingCount = 0, runningCount = 1, unreadDoneCount = 2, failedCount = 0)
        assertEquals(
            "MacBook Pro, 2 projects",
            DeviceGroupingHelper.computerRowVoice(
                title = "MacBook Pro",
                projectCount = 2,
                isCollapsed = false,
                statusCounts = counts,
                hostStatusWord = null,
                language = AppLanguage.ENGLISH,
            ),
        )
        assertEquals(
            "Mac mini, 1 project, 1 running, 2 unread, Offline",
            DeviceGroupingHelper.computerRowVoice(
                title = "Mac mini",
                projectCount = 1,
                isCollapsed = true,
                statusCounts = counts,
                hostStatusWord = "Offline",
                language = AppLanguage.ENGLISH,
            ),
        )
        val foldedProject = DeviceGroupingHelper.projectRowVoice(
            title = "mobile-app",
            conversationCount = 6,
            isCollapsed = true,
            statusCounts = SidebarTaskStatusCounts(runningCount = 1),
            isCloudInline = false,
            language = AppLanguage.ENGLISH,
        )
        assertEquals("mobile-app, 6 conversations, 1 running", foldedProject)
        assertFalse(foldedProject.contains("collapsed"))
        assertFalse(foldedProject.contains("expanded"))
        assertEquals(
            "docs-site, Cloud, 3 conversations",
            DeviceGroupingHelper.projectRowVoice(
                title = "docs-site",
                conversationCount = 3,
                isCollapsed = false,
                statusCounts = SidebarTaskStatusCounts.EMPTY,
                isCloudInline = true,
                language = AppLanguage.ENGLISH,
            ),
        )
    }
}
