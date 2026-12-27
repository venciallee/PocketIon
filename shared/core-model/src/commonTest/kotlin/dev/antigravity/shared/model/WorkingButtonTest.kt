package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkingButtonTest {
    @Test
    fun theRingWaitsUntilTheWorkIsNotQuick() {
        assertEquals(UeSpec.Wait.SHOW, WorkingButton.changeAfter(isWorking = true, showsRing = false))
        assertNull(WorkingButton.changeAfter(isWorking = true, showsRing = true))
    }

    @Test
    fun workThatEndsBeforeTheRingShowsNothing() {
        assertNull(WorkingButton.changeAfter(isWorking = false, showsRing = false))
    }

    @Test
    fun aRingThatShowsStaysLongEnoughToBeSeen() {
        assertEquals(UeSpec.Wait.HOLD, WorkingButton.changeAfter(isWorking = false, showsRing = true, ringShownFor = 0))
        assertEquals(UeSpec.Wait.HOLD - 120, WorkingButton.changeAfter(isWorking = false, showsRing = true, ringShownFor = 120))
        assertEquals(0, WorkingButton.changeAfter(isWorking = false, showsRing = true, ringShownFor = UeSpec.Wait.HOLD))
        assertEquals(0, WorkingButton.changeAfter(isWorking = false, showsRing = true, ringShownFor = 60_000))
    }

    @Test
    fun aClockThatWasSetBackNeverHoldsTheRingLonger() {
        assertEquals(UeSpec.Wait.HOLD, WorkingButton.changeAfter(isWorking = false, showsRing = true, ringShownFor = -5_000))
    }

    @Test
    fun itTakesOneTapAndKeepsItsColours() {
        assertTrue(WorkingButton.takesTaps(isEnabled = true, isWorking = false))
        assertFalse(WorkingButton.takesTaps(isEnabled = true, isWorking = true))
        assertFalse(WorkingButton.takesTaps(isEnabled = false, isWorking = false))
        assertTrue(WorkingButton.looksDisabled(isEnabled = false, isWorking = false))
        assertFalse(WorkingButton.looksDisabled(isEnabled = false, isWorking = true))
        assertFalse(WorkingButton.looksDisabled(isEnabled = true, isWorking = true))
    }

    @Test
    fun itsStateIsReadAloudAndItsNameStays() {
        assertNull(WorkingButton.spokenState(isWorking = false, language = AppLanguage.ENGLISH, saying = "Posting"))
        assertEquals("Working", WorkingButton.spokenState(isWorking = true, language = AppLanguage.ENGLISH))
        assertEquals("正在处理", WorkingButton.spokenState(isWorking = true, language = AppLanguage.ZH_HANS))
        assertEquals("Posting", WorkingButton.spokenState(isWorking = true, language = AppLanguage.ENGLISH, saying = "Posting"))
    }
}
