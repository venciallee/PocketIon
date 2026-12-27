package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals

/** Swift twin: `AutomationMentionsTests` in `NamedAutomationsTests.swift`. */
class AutomationMentionsTest {
    private val standup = item("auto-standup", "Daily standup digest")

    @Test
    fun thereIsOneCardForEachAutomationUnderTheFirstReplyThatNamesIt() {
        val steps = listOf(reply("I set up Daily standup digest.", 1), reply("Daily standup digest runs at nine.", 3))
        assertEquals(listOf(listOf("auto-standup"), emptyList()), steps.map { cardsUnder(it, steps) })
    }

    @Test
    fun whatTheUserOrAToolSaidDoesNotTakeTheCardAwayFromTheReply() {
        val asked = CascadeStep(
            cascadeId = "cas",
            stepIndex = 0,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "Make a Daily standup digest",
        )
        val said = reply("Daily standup digest is on.", 1)
        assertEquals(listOf("auto-standup"), cardsUnder(said, listOf(asked, said)))
    }

    @Test
    fun aShortNameIsAWordLikeAnyOther() {
        val short = item("a1", "Log")
        assertEquals(emptyList(), AutomationMentions.named("I wrote a log and called it a1.", listOf(short), "mac-a", "mac-a"))
        assertEquals(listOf(standup), AutomationMentions.named("Its id is AUTO-STANDUP.", listOf(short, standup), "mac-a", "mac-a"))
    }

    @Test
    fun aNameInsideAnotherWordIsNotNamed() {
        val sync = item("auto-1", "Sync")
        mapOf(
            "The files are synchronized." to false,
            "I ran the async job." to false,
            "Resync done, then Sync ran." to true,
            "`Sync` runs at nine." to true,
            "已创建Sync自动化" to true,
        ).forEach { (prose, isNamed) -> assertEquals(isNamed, AutomationMentions.isNamed(sync, prose), prose) }
    }

    @Test
    fun aReplySpeaksOfTheAutomationOnItsOwnComputer() {
        // The config was copied, so id and title are the same. The other computer is first in the list.
        val there = item("auto-new", "Nightly changelog", "mac-b")
        val here = item("auto-new", "Nightly changelog", "mac-a")
        val sameName = item("auto-other", "Nightly changelog", "mac-b")
        val all = listOf(there, sameName, here)
        val prose = "I set up Nightly changelog."

        assertEquals(listOf(here), AutomationMentions.named(prose, all, "mac-a", activeInstanceUuid = "mac-b"))
        assertEquals(listOf(there, sameName), AutomationMentions.named(prose, all, "mac-b", activeInstanceUuid = "mac-a"))
        assertEquals(emptyList(), AutomationMentions.named(prose, listOf(there, sameName), "mac-a", activeInstanceUuid = "mac-b"))

        val step = reply(prose, 1)
        val cards = AutomationMentions.newlyNamed(prose, step.stepIndex, all, "mac-a", activeInstanceUuid = "mac-b") { listOf(step) }
        assertEquals(listOf(here), cards)
    }

    @Test
    fun oneIdOnTwoComputersIsFoundByItsComputer() {
        val far = standup.copy(originInstanceUuid = "mac-b")
        val unnamed = standup.copy(originInstanceUuid = null)
        val all = listOf(far, unnamed)
        assertEquals(far, all.automationOn("mac-b", standup.id, activeInstanceUuid = "mac-a"))
        assertEquals(unnamed, all.automationOn("mac-a", standup.id, activeInstanceUuid = "mac-a"))
        assertEquals(unnamed, all.automationOn("", standup.id, activeInstanceUuid = "mac-a"))
        assertEquals(null, all.automationOn("mac-c", standup.id, activeInstanceUuid = "mac-a"))
        assertEquals(far, all.automationOn(null, standup.id), "nobody said which computer")
    }

    @Test
    fun withoutAComputerItIsTheActiveOne() {
        val unnamed = item("auto-new", "Nightly changelog", null)
        val far = item("auto-new", "Nightly changelog", "mac-b")
        val prose = "Nightly changelog is on."
        assertEquals(listOf(unnamed), AutomationMentions.named(prose, listOf(far, unnamed), "mac-a", activeInstanceUuid = "mac-a"))
        assertEquals(listOf(unnamed), AutomationMentions.named(prose, listOf(far, unnamed), "", activeInstanceUuid = "mac-a"))
        assertEquals(emptyList(), AutomationMentions.named(prose, listOf(unnamed), "mac-b", activeInstanceUuid = "mac-a"))
    }

    @Test
    fun wordsForSomethingThatRunsByItselfInBothLanguages() {
        val said = mapOf(
            "I created an automation for you." to true,
            "It runs every weekday at 9:00." to true,
            "Runs every 30 minutes." to true,
            "已创建自动化，每天 9 点运行。" to true,
            "I fixed every test in the module." to false,
            "The build is green." to false,
            "构建已通过。" to false,
        )
        assertEquals(said, said.mapValues { (prose, _) -> AutomationMentions.speaksOfOne(prose) })
    }

    @Test
    fun theAnswerOfOneComputerLeavesTheOthersAlone() {
        val previous = listOf(
            item("auto-gone", "Gone since", "mac-a"),
            item("auto-unnamed", "From before computers were named", null),
            item("auto-far", "Far away", "mac-b"),
        )
        val answer = AutomationListResult(items = listOf(item("auto-new", "Nightly changelog", "mac-a")))
        assertEquals(listOf("auto-far", "auto-new"), answer.itemsReplacing(setOf("mac-a", ""), previous).map { it.id })
        assertEquals(
            listOf("auto-gone", "auto-unnamed", "auto-new"),
            AutomationListResult(items = listOf(item("auto-new", "Nightly changelog", "mac-b")))
                .itemsReplacing(setOf("mac-b"), previous).map { it.id },
        )
    }

    private fun cardsUnder(step: CascadeStep, steps: List<CascadeStep>): List<String> =
        AutomationMentions.newlyNamed(step.finalReplyText.orEmpty(), step.stepIndex, listOf(standup), "mac-a", "mac-a") { steps }
            .map { it.id }

    private fun reply(text: String, index: Int) = CascadeStep(
        cascadeId = "cas",
        stepIndex = index,
        type = CortexStepType.PLANNER_RESPONSE,
        status = CortexStepStatus.DONE,
        plannerResponse = PlannerResponsePayload(response = text),
    )

    private fun item(id: String, title: String, computer: String? = null) = AutomationItem(
        id = id,
        title = title,
        projectSlug = "",
        scheduleSummary = "",
        section = AutomationSectionKind.SCHEDULED,
        nextRunText = "",
        lastRunText = "",
        originInstanceUuid = computer,
    )
}
