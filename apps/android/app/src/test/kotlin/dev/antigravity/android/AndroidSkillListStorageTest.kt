package dev.antigravity.android

import dev.antigravity.android.core.platform.AndroidProjectionStorage
import dev.antigravity.shared.model.SkillSummary
import dev.antigravity.shared.protocol.SkillInventory
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidSkillListStorageTest {
    private val context = RuntimeEnvironment.getApplication()
    private val storage = AndroidProjectionStorage(context)
    private val listFile = "skill_lists.json"
    private val saved = SkillInventory(
        hostKey = "demo-mac",
        workspaceUris = listOf("file:///Users/dev/repo-a"),
        skills = listOf(SkillSummary(name = "demo-skill", description = "Demo", scope = "Global")),
        fetchedAtMs = 5L,
    )

    @Test
    fun `the skill list survives a restart and an empty one leaves no file`() = runTest {
        storage.saveSkillInventories(listOf(saved))
        assertEquals(listOf(saved), AndroidProjectionStorage(context).loadSkillInventories())

        storage.saveSkillInventories(emptyList())
        assertNull(storage.readText(listFile))
    }

    @Test
    fun `a damaged file counts as empty`() = runTest {
        storage.writeText(listFile, "{damaged")

        assertEquals(emptyList<SkillInventory>(), storage.loadSkillInventories())
    }
}
