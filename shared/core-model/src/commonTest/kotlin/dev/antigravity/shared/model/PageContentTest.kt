package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals

class PageContentTest {
    @Test
    fun whatIsThereStaysWhateverElseHappens() {
        val all = PageContent.of(
            hasContent = true, answered = false, isSearching = true, refused = true, offline = true, failed = true,
        )
        assertEquals(PageContent.CONTENT, all)
        assertEquals(PageContent.CONTENT, PageContent.of(hasContent = true, answered = true))
    }

    @Test
    fun aSearchWithoutResultsSaysSoAlsoWhenTheComputerIsAway() {
        assertEquals(PageContent.NO_MATCHES, PageContent.of(hasContent = false, answered = true, isSearching = true))
        assertEquals(
            PageContent.NO_MATCHES,
            PageContent.of(hasContent = false, answered = true, isSearching = true, offline = true, failed = true),
        )
    }

    @Test
    fun refusedAccessIsNeverAnEmptyPage() {
        assertEquals(PageContent.REFUSED, PageContent.of(hasContent = false, answered = true, refused = true))
        assertEquals(
            PageContent.REFUSED,
            PageContent.of(hasContent = false, answered = false, refused = true, offline = true, failed = true),
        )
    }

    @Test
    fun offlineIsSaidBeforeFailed() {
        assertEquals(PageContent.OFFLINE, PageContent.of(hasContent = false, answered = false, offline = true, failed = true))
        // One computer answered with nothing, the other can't be asked: nobody knows that there is nothing.
        assertEquals(PageContent.OFFLINE, PageContent.of(hasContent = false, answered = true, offline = true))
    }

    @Test
    fun aFailedTryIsNeverAnEmptyPage() {
        assertEquals(PageContent.FAILED, PageContent.of(hasContent = false, answered = false, failed = true))
        assertEquals(PageContent.FAILED, PageContent.of(hasContent = false, answered = true, failed = true))
    }

    @Test
    fun emptyOnlyOnceEveryComputerHasAnswered() {
        assertEquals(PageContent.BARS, PageContent.of(hasContent = false, answered = false))
        assertEquals(PageContent.EMPTY, PageContent.of(hasContent = false, answered = true))
    }
}
