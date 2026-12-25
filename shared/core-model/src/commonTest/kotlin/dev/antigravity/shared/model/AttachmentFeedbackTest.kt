package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals

/** The same words as `ActionFeedback.failedAttachments` on iPhone (SharedFilesTests.swift). */
class AttachmentFeedbackTest {
    @Test
    fun oneFileIsNamedAndSeveralAreCounted() {
        val one = ActionFeedback.failedAttachments(id = "1", names = listOf("scan.pdf"))
        assertEquals(
            "Couldn't add scan.pdf \u00B7 Unreadable or too large (pictures 24 MB, files 8 MB)",
            one.textEn,
        )
        assertEquals("无法添加 scan.pdf \u00B7 打不开或太大（图片上限 24 MB，其他文件 8 MB）", one.textZh)
        assertEquals(ActionFeedbackTone.ERROR, one.tone)

        val two = ActionFeedback.failedAttachments(id = "2", names = listOf("a.png", "b.png"))
        assertEquals("Couldn't add 2 files", two.textEn.substringBefore(" \u00B7"))
        assertEquals("无法添加 2 个文件", two.textZh.substringBefore(" \u00B7"))
    }

    @Test
    fun filesWithoutANameCountToo() {
        val refused = ActionFeedback.failedAttachments(id = "1", names = emptyList(), count = 1)
        assertEquals("Couldn't add 1 file", refused.textEn.substringBefore(" \u00B7"))
        val mixed = ActionFeedback.failedAttachments(id = "2", names = listOf("a.png"), count = 3)
        assertEquals("无法添加 3 个文件", mixed.textZh.substringBefore(" \u00B7"))
    }
}
