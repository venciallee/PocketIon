package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import kotlin.test.Test
import kotlin.test.assertEquals

class NoProdMockLeakDomainTest {

    @Test
    fun freshWorkspaceStoreDoesNotDefaultToFixtureProjectSlug() {
        val store = WorkspaceAndAutomationStore()
        assertEquals("", store.state.value.selectedProjectId)
        assertEquals("", WorkspaceAndAutomationState().selectedProjectId)
    }

    @Test
    fun cascadeSummaryDefaultProjectSlugIsEmpty() {
        val summary = CascadeSummary(
            cascadeId = "cid-live-1",
            title = "Live session",
            workspaceUri = "file:///tmp/work",
            status = CortexStepStatus.IN_PROGRESS,
            stepCount = 1,
        )
        assertEquals("", summary.projectSlug)
    }
}
