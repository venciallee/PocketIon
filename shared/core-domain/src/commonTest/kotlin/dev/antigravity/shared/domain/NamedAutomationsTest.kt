package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** Asking the computer for an automation that a reply names. Swift twin: `NamedAutomationsRequestTests`. */
class NamedAutomationsReaderTest {
    private val asked = mutableListOf<String>()
    private var isAway = false
    private var known = emptyList<AutomationItem>()
    private var readAtMs: Long? = null
    private val reader = NamedAutomationsReader(
        known = { known },
        readAtMs = { readAtMs },
        ask = { computer ->
            if (!isAway) asked += computer
            !isAway
        },
    )

    @Test
    fun aFinishedReplyAsksOnce() = runTest {
        reader.look(listOf(reply("The build is green."), reply("I am creating an automation", 2, CortexStepStatus.IN_PROGRESS)), MAC)
        assertEquals(emptyList(), asked, "nothing repeats, and one isn't finished")

        val done = listOf(reply("The build is green."), reply(CREATED, 2))
        repeat(3) { reader.look(done, MAC) }
        assertEquals(listOf(MAC), asked)

        reader.look(done + reply("It runs daily at nine.", 4), MAC)
        assertEquals(listOf(MAC, MAC), asked, "that is another reply")
    }

    @Test
    fun aComputerThatIsAwayIsAskedWhenItIsBack() = runTest {
        isAway = true
        reader.look(listOf(reply(CREATED)), MAC)
        isAway = false
        repeat(2) { reader.look(listOf(reply(CREATED)), MAC) }
        assertEquals(listOf(MAC), asked)
    }

    @Test
    fun aListThatIsNewerThanTheReplyIsEnough() = runTest {
        known = listOf(item("auto-new", "Nightly changelog", MAC))
        readAtMs = SAID_AT_MS + 3_600_000L
        reader.look(listOf(reply("Nightly changelog is on.")), MAC)
        assertEquals(emptyList(), asked)

        readAtMs = SAID_AT_MS - 3_600_000L
        reader.look(listOf(reply("Nightly changelog is off.", 2)), MAC)
        assertEquals(listOf(MAC), asked, "what is known of it may have changed")
    }
}

/** The same with a computer behind the relay, and the request of the Automations page. */
class NamedAutomationsRequestTest {
    @Test
    fun anAutomationNobodyKnowsIsAskedForOnceAndTheOthersStay() = runTest {
        withContext(Dispatchers.Default) {
            val mac = DemoMac()
            val coordinator = coordinatorFor(mac)
            coordinator.workspaceStore.seedFixture(
                projects = emptyList(),
                automations = listOf(item("auto-far", "Far away", "uuid-other")),
                availableRepos = emptyList(),
                contextCandidates = emptyList(),
            )
            val before = mac.listsSent
            coordinator.say(CREATED)
            repeat(2) { coordinator.readAutomationsNamedInReplies(CONVERSATION) }

            assertEquals(before + 1, mac.listsSent)
            assertEquals(setOf("auto-far", "auto-new"), coordinator.automationIds())
            assertNull(coordinator.currentActionFeedback.value)
        }
    }

    @Test
    fun notWhileTheTurnGoesOnOrThePhoneHasNoNetwork() = runTest {
        withContext(Dispatchers.Default) {
            val mac = DemoMac()
            val coordinator = coordinatorFor(mac)
            val before = mac.listsSent
            coordinator.say(CREATED, waiting = true)
            coordinator.readAutomationsNamedInReplies(CONVERSATION)
            coordinator.say(CREATED)
            coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
            coordinator.readAutomationsNamedInReplies(CONVERSATION)
            assertEquals(before, mac.listsSent)
            assertNull(coordinator.currentActionFeedback.value)
        }
    }

    @Test
    fun anAnswerThatFailsIsSaidOnceAndOnlyRetryAsksAgain() = runTest {
        withContext(Dispatchers.Default) {
            val mac = DemoMac()
            val coordinator = coordinatorFor(mac)
            mac.refuses.value = "GetSidecars"
            coordinator.say(CREATED)
            coordinator.readAutomationsNamedInReplies(CONVERSATION)
            val toast = assertNotNull(coordinator.currentActionFeedback.value)
            assertEquals("Couldn’t load automations", toast.textEn)
            assertEquals("无法加载自动化", toast.textZh)
            assertEquals("Retry", toast.action?.labelEn)

            val before = mac.listsSent
            coordinator.readAutomationsNamedInReplies(CONVERSATION)
            assertEquals(before, mac.listsSent)

            mac.refuses.value = null
            coordinator.invokeCurrentActionFeedbackAction()
            withTimeout(5_000L) { while ("auto-new" !in coordinator.automationIds()) delay(10L) }
            assertNull(coordinator.currentActionFeedback.value)
        }
    }

    private fun AntigravityCoreCoordinator.say(text: String, waiting: Boolean = false) {
        conversationSyncStore.upsertSummary(
            CascadeSummary(
                cascadeId = CONVERSATION,
                title = "Changelog",
                status = if (waiting) CortexStepStatus.WAITING else CortexStepStatus.DONE,
                workspaceUri = "file:///Users/dev/demo",
                stepCount = 2,
                originInstanceUuid = MAC,
                originHostName = "demo-mac",
            ),
        )
        val question = CascadeStep(CONVERSATION, 2, CortexStepType.RUN_COMMAND, CortexStepStatus.WAITING)
        // Without a time: a session that begins may have read the list a moment ago.
        val steps = listOfNotNull(reply(text).copy(createdAtEpochMs = 0L), question.takeIf { waiting })
        chatStore.seedFixtureSteps(stepsByCascade = mapOf(CONVERSATION to steps), questions = emptyList())
    }

    private fun AntigravityCoreCoordinator.automationIds(): Set<String> =
        workspaceStore.state.value.automations.map { it.id }.toSet()
}

private const val MAC = DEMO_MAC
private const val CONVERSATION = "cas-named"
private const val CREATED = "I created the automation Nightly changelog."
private const val SAID_AT_MS = 1_798_300_000_000L

private fun reply(text: String, index: Int = 1, status: CortexStepStatus = CortexStepStatus.DONE) = CascadeStep(
    cascadeId = CONVERSATION,
    stepIndex = index,
    type = CortexStepType.PLANNER_RESPONSE,
    status = status,
    createdAtEpochMs = SAID_AT_MS,
    plannerResponse = PlannerResponsePayload(response = text),
)

private fun item(id: String, title: String, computer: String) = AutomationItem(
    id = id,
    title = title,
    projectSlug = "",
    scheduleSummary = "",
    section = AutomationSectionKind.SCHEDULED,
    nextRunText = "",
    lastRunText = "",
    originInstanceUuid = computer,
)
