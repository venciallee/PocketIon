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
        assertEquals(emptyList(), AutomationMentions.named("I wrote a log and called it a1.", listOf(short)))
        assertEquals(listOf(standup), AutomationMentions.named("Its id is AUTO-STANDUP.", listOf(short, standup)))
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
        AutomationMentions.newlyNamed(step.finalReplyText.orEmpty(), step.stepIndex, listOf(standup)) { steps }.map { it.id }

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
