package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutomationListPresentationTest {

    @Test
    fun timeComesFirstThenTheProject() {
        assertEquals(
            "Daily at 02:00 · ledger-svc · Flash",
            AutomationListPresentation.rowSubtitle("ledger-svc · Daily at 02:00 · Flash", projectSlug = "ledger-svc"),
        )
        assertEquals(
            "On PR opened · web-console",
            AutomationListPresentation.rowSubtitle("web-console · On PR opened", projectSlug = "cloud:web-console"),
        )
    }

    @Test
    fun theComputerIsNotNamedInARow() {
        for (label in listOf("This Computer", "Outside of Project", "Recents")) {
            assertEquals(
                "Weekdays at 09:30 · Flash",
                AutomationListPresentation.rowSubtitle("$label · Weekdays at 09:30 · Flash", projectSlug = label),
            )
        }
    }

    @Test
    fun aPlainDescriptionStaysAsItCame() {
        assertEquals("Scheduled", AutomationListPresentation.rowSubtitle(" Scheduled ", projectSlug = "ledger-svc"))
        assertEquals("Daily · Flash", AutomationListPresentation.rowSubtitle("Daily · Flash", projectSlug = "ledger-svc"))
        assertEquals("", AutomationListPresentation.rowSubtitle("", projectSlug = "ledger-svc"))
    }

    @Test
    fun filtersNeedTwoKinds() {
        assertFalse(AutomationListPresentation.showsFilters(scheduledCount = 0, alwaysOnCount = 0, pausedCount = 0))
        assertFalse(AutomationListPresentation.showsFilters(scheduledCount = 2, alwaysOnCount = 0, pausedCount = 0))
        assertTrue(AutomationListPresentation.showsFilters(scheduledCount = 2, alwaysOnCount = 0, pausedCount = 1))
        assertTrue(AutomationListPresentation.showsFilters(scheduledCount = 0, alwaysOnCount = 1, pausedCount = 1))
    }
}
