package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals

class HomeListActionLabelTest {
    private val en = AppLanguage.ENGLISH
    private val zh = AppLanguage.ZH_HANS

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
