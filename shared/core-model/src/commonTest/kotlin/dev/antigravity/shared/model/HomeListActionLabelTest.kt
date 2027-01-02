package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeListActionLabelTest {
    private val en = AppLanguage.ENGLISH
    private val zh = AppLanguage.ZH_HANS

    @Test
    fun approveButtonMatchesAllSevenRowsOfTruthTable() {
        // Row 1: all Now (2 or more), 0 Later, 0 Other -> solid Approve all / 全部批准
        assertEquals(HomeApproveButtonState.Solid("Approve all"), HomeListActionLabel.approveButton(now = 2, later = 0, other = 0, language = en))
        assertEquals(HomeApproveButtonState.Solid("全部批准"), HomeListActionLabel.approveButton(now = 5, later = 0, other = 0, language = zh))

        // Row 2: 1 Now (the only row), 0 Later, 0 Other -> solid Approve / 批准
        assertEquals(HomeApproveButtonState.Solid("Approve"), HomeListActionLabel.approveButton(now = 1, later = 0, other = 0, language = en))
        assertEquals(HomeApproveButtonState.Solid("批准"), HomeListActionLabel.approveButton(now = 1, later = 0, other = 0, language = zh))

        // Row 3: n Now, any Later/Other with more rows than n -> solid Approve n (including Approve 1) / 批准 n 项
        assertEquals(HomeApproveButtonState.Solid("Approve 2"), HomeListActionLabel.approveButton(now = 2, later = 1, other = 1, language = en))
        assertEquals(HomeApproveButtonState.Solid("批准 2 项"), HomeListActionLabel.approveButton(now = 2, later = 1, other = 1, language = zh))
        assertEquals(HomeApproveButtonState.Solid("Approve 1"), HomeListActionLabel.approveButton(now = 1, later = 1, other = 0, language = en))
        assertEquals(HomeApproveButtonState.Solid("批准 1 项"), HomeListActionLabel.approveButton(now = 1, later = 1, other = 0, language = zh))
        assertEquals(HomeApproveButtonState.Solid("Approve 1"), HomeListActionLabel.approveButton(now = 1, later = 0, other = 1, language = en))

        // Row 4: 0 Now, all Later (2 or more), 0 Other -> off Approve all / 全部批准
        assertEquals(HomeApproveButtonState.Off("Approve all"), HomeListActionLabel.approveButton(now = 0, later = 2, other = 0, language = en))
        assertEquals(HomeApproveButtonState.Off("全部批准"), HomeListActionLabel.approveButton(now = 0, later = 3, other = 0, language = zh))

        // Row 5: 0 Now, 1 Later (the only row), 0 Other -> off Approve / 批准
        assertEquals(HomeApproveButtonState.Off("Approve"), HomeListActionLabel.approveButton(now = 0, later = 1, other = 0, language = en))
        assertEquals(HomeApproveButtonState.Off("批准"), HomeListActionLabel.approveButton(now = 0, later = 1, other = 0, language = zh))

        // Row 6: 0 Now, n Later, 1 or more Other -> off Approve n / 批准 n 项
        assertEquals(HomeApproveButtonState.Off("Approve 3"), HomeListActionLabel.approveButton(now = 0, later = 3, other = 1, language = en))
        assertEquals(HomeApproveButtonState.Off("批准 3 项"), HomeListActionLabel.approveButton(now = 0, later = 3, other = 1, language = zh))
        assertEquals(HomeApproveButtonState.Off("Approve 1"), HomeListActionLabel.approveButton(now = 0, later = 1, other = 1, language = en))
        assertEquals(HomeApproveButtonState.Off("批准 1 项"), HomeListActionLabel.approveButton(now = 0, later = 1, other = 1, language = zh))

        // Row 7: 0 Now, 0 Later, any Other -> hidden
        assertEquals(HomeApproveButtonState.Hidden, HomeListActionLabel.approveButton(now = 0, later = 0, other = 0, language = en))
        assertEquals(HomeApproveButtonState.Hidden, HomeListActionLabel.approveButton(now = 0, later = 0, other = 2, language = en))
        assertEquals(HomeApproveButtonState.Hidden, HomeListActionLabel.approveButton(now = 0, later = 0, other = 2, language = zh))
    }

    @Test
    fun offlineReasonPriorityAndCopyMatchStandard() {
        val noNet = HomeListActionLabel.offlineReason(
            isNetworkReachable = false,
            needsSignIn = true,
            offlineComputerNames = listOf("MacBook Pro", "Mac Studio"),
        )
        assertEquals(HomeApproveOfflineReason.NoInternet, noNet)
        assertFalse(noNet.needsSignIn)
        assertEquals("No internet connection. Approve when connected again.", noNet.toastText(en))
        assertEquals("无网络连接，连上后再批准。", noNet.toastText(zh))

        val signIn = HomeListActionLabel.offlineReason(
            isNetworkReachable = true,
            needsSignIn = true,
            offlineComputerNames = listOf("MacBook Pro"),
        )
        assertEquals(HomeApproveOfflineReason.SignInNeeded, signIn)
        assertTrue(signIn.needsSignIn)
        assertEquals("Sign in needed. Approve when connected again.", signIn.toastText(en))
        assertEquals("需要重新登录，连上后再批准。", signIn.toastText(zh))

        val oneComputer = HomeListActionLabel.offlineReason(
            isNetworkReachable = true,
            needsSignIn = false,
            offlineComputerNames = listOf("MacBook Pro"),
        )
        assertEquals(HomeApproveOfflineReason.ComputerOffline("MacBook Pro"), oneComputer)
        assertEquals("MacBook Pro is offline", oneComputer.shortText(en))
        assertEquals("MacBook Pro is offline. Approve when connected again.", oneComputer.toastText(en))
        assertEquals("MacBook Pro 已离线，连上后再批准。", oneComputer.toastText(zh))
        assertEquals("MacBook Pro is offline", oneComputer.sheetNote(laterCount = 3, hasNow = false, language = en))
        assertEquals(
            "MacBook Pro is offline · 1 more when connected again",
            oneComputer.sheetNote(laterCount = 1, hasNow = true, language = en),
        )
        assertEquals(
            "MacBook Pro 已离线 · 连上后还有 1 项",
            oneComputer.sheetNote(laterCount = 1, hasNow = true, language = zh),
        )

        val twoComputers = HomeListActionLabel.offlineReason(
            isNetworkReachable = true,
            needsSignIn = false,
            offlineComputerNames = listOf("MacBook Pro", "Mac Studio"),
        )
        assertEquals(HomeApproveOfflineReason.ComputersOffline(2), twoComputers)
        assertEquals("2 computers are offline. Approve when connected again.", twoComputers.toastText(en))
        assertEquals("2 台电脑已离线，连上后再批准。", twoComputers.toastText(zh))
    }

    @Test
    fun offApproveThrottleRepeatsOnlyAfterHintAgainOrOnReasonChange() {
        val throttle = HomeOffApproveThrottle(cooldownMs = UeSpec.Wait.HINT_AGAIN)
        val macOffline = HomeApproveOfflineReason.ComputerOffline("MacBook Pro")
        val noNet = HomeApproveOfflineReason.NoInternet

        assertTrue(throttle.shouldShowToast(macOffline, nowMs = 1_000L))
        assertFalse(throttle.shouldShowToast(macOffline, nowMs = 15_000L))
        assertFalse(throttle.shouldShowToast(macOffline, nowMs = 30_999L))
        assertTrue(throttle.shouldShowToast(macOffline, nowMs = 31_000L))

        // Different reason shows immediately even inside the 30 s window.
        assertTrue(throttle.shouldShowToast(noNet, nowMs = 35_000L))
        assertFalse(throttle.shouldShowToast(noNet, nowMs = 40_000L))

        throttle.reset()
        assertTrue(throttle.shouldShowToast(noNet, nowMs = 41_000L))
    }

    @Test
    fun waitingOverflowHandlesOnlineMixedAndAllOffline() {
        val onlineOnly = HomeListActionLabel.waitingOverflow(total = 2, offline = 0, language = en)
        assertEquals("2 more waiting", onlineOnly.fullText)
        assertNull(onlineOnly.offlineSuffix)
        assertFalse(onlineOnly.isAllOffline)

        val mixed = HomeListActionLabel.waitingOverflow(total = 3, offline = 2, language = en)
        assertEquals("3 more waiting", mixed.primary)
        assertEquals("2 offline", mixed.offlineSuffix)
        assertEquals("3 more waiting · 2 offline", mixed.fullText)
        assertFalse(mixed.isAllOffline)

        val mixedZh = HomeListActionLabel.waitingOverflow(total = 3, offline = 2, language = zh)
        assertEquals("还有 3 个等待确认 · 2 项离线", mixedZh.fullText)

        val allOffline = HomeListActionLabel.waitingOverflow(total = 3, offline = 3, language = en)
        assertEquals("3 more offline", allOffline.fullText)
        assertNull(allOffline.offlineSuffix)
        assertTrue(allOffline.isAllOffline)

        val allOfflineZh = HomeListActionLabel.waitingOverflow(total = 3, offline = 3, language = zh)
        assertEquals("还有 3 个离线", allOfflineZh.fullText)
        assertTrue(allOfflineZh.isAllOffline)
    }

    @Test
    fun whatOfflineAndPartialBatchAnnouncementFormatCleanly() {
        assertEquals("Mac Studio offline", HomeListActionLabel.whatOffline("Mac Studio", en))
        assertEquals("Mac Studio 离线", HomeListActionLabel.whatOffline("Mac Studio", zh))
        assertEquals("2 approved. 2 still wait.", HomeListActionLabel.batchPartialAnnouncement(2, 2, en))
        assertEquals("已批准 2 项，还有 2 项等待。", HomeListActionLabel.batchPartialAnnouncement(2, 2, zh))
    }

    @Test
    fun orderedWaitingIdsPutsOnlineFirstAndFreezesOrderUnderTouchOrBatch() {
        // Base order puts reachable rows first, then offline rows, preserving relative order in each group.
        val base = HomeListActionLabel.orderedWaitingIds(
            liveIds = listOf("off1", "on1", "off2", "on2"),
            offlineIds = setOf("off1", "off2"),
        )
        assertEquals(listOf("on1", "on2", "off1", "off2"), base)

        // While a finger is down (freezeOrder = true), a row flipping offline stays in place.
        val frozen = HomeListActionLabel.orderedWaitingIds(
            liveIds = listOf("off1", "on1", "off2", "on2"),
            offlineIds = setOf("off1", "off2", "on1"),
            heldOrder = base,
            freezeOrder = true,
        )
        assertEquals(listOf("on1", "on2", "off1", "off2"), frozen)

        // Once the finger lifts, the flipped row moves into the offline group.
        val released = HomeListActionLabel.orderedWaitingIds(
            liveIds = listOf("off1", "on1", "off2", "on2"),
            offlineIds = setOf("off1", "off2", "on1"),
            heldOrder = base,
            freezeOrder = false,
        )
        assertEquals(listOf("on2", "off1", "on1", "off2"), released)
    }

    @Test
    fun saysAllOnlyWhenEveryConversationCanBeApproved() {
        assertEquals("Approve all", HomeListActionLabel.approve(approvable = 5, total = 5, language = en))
        assertEquals("全部批准", HomeListActionLabel.approve(approvable = 5, total = 5, language = zh))
        assertEquals("Approve all", HomeListActionLabel.approve(approvable = 2, total = 2, language = en))
    }

    @Test
    fun saysHowManyWhenOneNeedsAnAnswer() {
        assertEquals("Approve 4", HomeListActionLabel.approve(approvable = 4, total = 5, language = en))
        assertEquals("批准 4 项", HomeListActionLabel.approve(approvable = 4, total = 5, language = zh))
        assertEquals("Approve 1", HomeListActionLabel.approve(approvable = 1, total = 2, language = en))
        assertEquals("批准 1 项", HomeListActionLabel.approve(approvable = 1, total = 2, language = zh))
    }

    @Test
    fun aSingleAskHasNoAll() {
        assertEquals("Approve", HomeListActionLabel.approve(approvable = 1, total = 1, language = en))
        assertEquals("批准", HomeListActionLabel.approve(approvable = 1, total = 1, language = zh))
    }

    @Test
    fun countsTheAnswersWhileTheyGoThrough() {
        assertEquals("1 of 4", HomeListActionLabel.busy(done = 1, of = 4, language = en))
        assertEquals("1 / 4", HomeListActionLabel.busy(done = 1, of = 4, language = zh))
        assertEquals("Approved", HomeListActionLabel.through(en))
        assertEquals("已批准", HomeListActionLabel.through(zh))
    }

    @Test
    fun markAllReadTurnsIntoRead() {
        assertEquals("Mark all read", HomeListActionLabel.markAllRead(en))
        assertEquals("全部标为已读", HomeListActionLabel.markAllRead(zh))
        assertEquals("Read", HomeListActionLabel.read(en))
        assertEquals("已读", HomeListActionLabel.read(zh))
    }
}
