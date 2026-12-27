package dev.antigravity.android.ui.chat

import dev.antigravity.shared.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RevertPreviewProblemTest {
    private fun problem(note: String?, language: AppLanguage = AppLanguage.ENGLISH) =
        revertPreviewProblem(note, computer = "MacBook Pro", language = language, isCloudRelay = false)

    @Test
    fun `files that are known have no problem`() {
        assertNull(problem(null))
        assertNull(problem(" "))
    }

    @Test
    fun `a failure without a reason is never taken for no changes`() {
        assertEquals("Couldn’t check the files", problem("Unknown error"))
        assertEquals("无法检查文件", problem("Preview unavailable: Unknown Error.", AppLanguage.ZH_HANS))
    }

    @Test
    fun `a refusal names the computer and no code`() {
        assertEquals("Couldn’t check the files · MacBook Pro refused access", problem("HTTP 403: Forbidden"))
    }
}
