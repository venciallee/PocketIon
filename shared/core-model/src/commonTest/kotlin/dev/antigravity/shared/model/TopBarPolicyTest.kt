package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals

/** The page's top bar (`STANDARD.md`, "Top bar"). Mirrors Swift `TopBarPolicyTests` case for case. */
class TopBarPolicyTest {
    @Test
    fun `the title stays in the bar up to 130 percent`() {
        // The steps of Android's font size setting.
        listOf(0.85f, 1f, 1.15f, 1.3f).forEach {
            assertEquals(TopBarPolicy.TitlePlace.IN_BAR, TopBarPolicy.titlePlace(it), "$it")
        }
    }

    @Test
    fun `very large text puts the title under the bar`() {
        listOf(1.5f, 1.8f, 2f).forEach {
            assertEquals(TopBarPolicy.TitlePlace.UNDER_BAR, TopBarPolicy.titlePlace(it), "$it")
        }
    }

    @Test
    fun `the place changes exactly at the number of the standard`() {
        val limit = UeSpec.Bar.TITLE_UNDER / 100f
        assertEquals(TopBarPolicy.TitlePlace.UNDER_BAR, TopBarPolicy.titlePlace(limit))
        assertEquals(TopBarPolicy.TitlePlace.IN_BAR, TopBarPolicy.titlePlace(limit - 0.01f))
    }

    @Test
    fun `a title gets 80 percent small before it is cut`() {
        assertEquals(17.6f, TopBarPolicy.leastTitleSize(22f), 0.001f)
        assertEquals(22.4f, TopBarPolicy.leastTitleSize(28f), 0.001f)
    }

    @Test
    fun `the page starts 16 under the buttons and the bar has 8 of it`() {
        assertEquals(8, TopBarPolicy.contentTop())
        assertEquals(UeSpec.Bar.UNDER, TopBarPolicy.contentTop(underButtons = 0))
        assertEquals(10, TopBarPolicy.contentTop(underButtons = 6))
    }

    @Test
    fun `a bar with more room under its buttons never pulls the page up`() {
        assertEquals(0, TopBarPolicy.contentTop(underButtons = 24))
    }
}
