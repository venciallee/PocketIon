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
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** Asking the computer for an automation that a reply names. Swift twin: `NamedAutomationsRequestTests`. */
class NamedAutomationsReaderTest {
    private val asked = mutableListOf<String>()
    private var isAway = false
    private var known = emptyList<AutomationItem>()
    private var readAtMs: Long? = null
    private val lookedAt = MutableStateFlow(emptyMap<String, Set<String>>())
    private val reader = NamedAutomationsReader(
        known = { known },
        readAtMs = { readAtMs },
        ask = { computer ->
            if (!isAway) asked += computer
            !isAway
        },
        lookedAt = lookedAt,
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

    @Test
    fun aComputerWhoseAutomationsAreNoLongerListedIsAskedOnceMore() = runTest {
        reader.look(listOf(reply(CREATED)), MAC)
        lookedAt.update { it - OTHER }
        reader.look(listOf(reply(CREATED)), MAC)
        assertEquals(listOf(MAC), asked, "the list has lost another computer")

        lookedAt.update { it - MAC }
        repeat(3) { reader.look(listOf(reply(CREATED)), MAC) }
        assertEquals(listOf(MAC, MAC), asked)
    }

    @Test
    fun oneThatIsKnownOnAnotherComputerIsAskedFor() = runTest {
        known = listOf(item("auto-far", "Flaky report", OTHER))
        reader.look(listOf(reply("I set up Flaky report.")), MAC)
        assertEquals(listOf(MAC), asked)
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
    fun lateAutomationErrorDoesNotFollowTheUserToAnotherChat() = runTest {
        withContext(Dispatchers.Default) {
            val mac = DemoMac()
            val coordinator = coordinatorFor(mac)
            coordinator.say(CREATED)
            coordinator.chatStore.setActiveCascade(CONVERSATION)
            mac.refuses.value = "GetSidecars"
            mac.beforeListAnswer = { coordinator.chatStore.setActiveCascade("other") }
            coordinator.readAutomationsNamedInReplies(CONVERSATION)
            assertEquals("other", coordinator.chatState.value.activeCascadeId)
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

    @Test
    fun whenThePageOfAnotherComputerDropsThemTheyAreReadOnceMore() = runTest {
        withContext(Dispatchers.Default) {
            val mac = DemoMac(otherComputer = OTHER)
            val coordinator = coordinatorFor(mac)
            val store = coordinator.workspaceStore
            coordinator.say(CREATED)
            coordinator.readAutomationsNamedInReplies(CONVERSATION)
            assertTrue(MAC in coordinator.computersListed())
            val losses = store.state.value.automationLosses

            store.readAutomations(coordinator.connectionStore.activeClient(), targetInstanceUuid = OTHER)
            assertEquals(setOf(OTHER), coordinator.computersListed())
            assertEquals(losses + 1, store.state.value.automationLosses, "the open conversation looks again")
            assertNull(store.automationsReadAtMs(MAC))

            val before = mac.listsSent
            repeat(3) { coordinator.readAutomationsNamedInReplies(CONVERSATION) }
            assertEquals(before + 1, mac.listsSent)
            assertEquals(setOf(OTHER, MAC), coordinator.computersListed())
            assertEquals(losses + 1, store.state.value.automationLosses, "its own answer takes nothing away")
        }
    }

    @Test
    fun afterAnotherChoiceOfComputersTheReplyAsksOnceMore() = runTest {
        withContext(Dispatchers.Default) {
            val mac = DemoMac()
            val coordinator = coordinatorFor(mac)
            coordinator.say(CREATED)
            coordinator.readAutomationsNamedInReplies(CONVERSATION)

            coordinator.workspaceStore.resetAutomationReadStatus()
            val before = mac.listsSent
            repeat(3) { coordinator.readAutomationsNamedInReplies(CONVERSATION) }
            assertEquals(before + 1, mac.listsSent)
        }
    }

    @Test
    fun whatIsDoneOnACardReachesItsOwnComputerOnly() = runTest {
        withContext(Dispatchers.Default) {
            val mac = DemoMac()
            val coordinator = coordinatorFor(mac)
            val store = coordinator.workspaceStore
            // The config was copied: one id on two computers, and the other one is first in the list.
            store.seedFixture(
                projects = emptyList(),
                automations = listOf(item(SHARED_ID, "Nightly changelog", OTHER), item(SHARED_ID, "Nightly changelog", MAC)),
                availableRepos = emptyList(),
                contextCandidates = emptyList(),
            )
            fun shown() = store.state.value.automations.associate { it.originInstanceUuid to it.section }

            suspend fun sentBy(act: suspend () -> Unit): List<String> {
                val before = mac.automationActions.size
                act()
                return mac.automationActions.drop(before)
            }

            fun assertOnlyMacWasAsked(sent: List<String>, what: String) {
                assertEquals(1, sent.size, what)
                assertTrue(MAC in sent.single() && OTHER !in sent.single(), what)
            }

            val client = coordinator.connectionStore.activeClient()
            assertOnlyMacWasAsked(sentBy { store.pauseAutomation(client, SHARED_ID, MAC) }, "pause")
            assertEquals(mapOf<String?, _>(OTHER to AutomationSectionKind.SCHEDULED, MAC to AutomationSectionKind.PAUSED), shown())

            assertOnlyMacWasAsked(sentBy { store.resumeAutomation(client, SHARED_ID, MAC) }, "turn on")
            assertEquals(setOf(AutomationSectionKind.SCHEDULED), shown().values.toSet())

            assertOnlyMacWasAsked(
                sentBy { coordinator.runAutomationNow(SHARED_ID, followUpPollDelaysMs = emptyList(), originInstanceUuid = MAC) },
                "run now",
            )
            assertEquals(listOf(false, true), store.state.value.automations.map { it.isRunningNow })

            assertOnlyMacWasAsked(sentBy { store.deleteAutomation(client, SHARED_ID, MAC) }, "delete")
            assertEquals(setOf(OTHER), coordinator.computersListed())

            // The list may have lost it by the time it is tapped. That is no reason to ask the other computer.
            assertOnlyMacWasAsked(sentBy { store.pauseAutomation(client, SHARED_ID, MAC) }, "pause what is no longer listed")
            assertEquals(mapOf<String?, _>(OTHER to AutomationSectionKind.SCHEDULED), shown())
        }
    }

    @Test
    fun aConversationIsAboutTheAutomationsOfItsComputer() = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = coordinatorFor(DemoMac())
            val said = CascadeSummary(
                cascadeId = CONVERSATION,
                title = "Changelog",
                status = CortexStepStatus.DONE,
                workspaceUri = "file:///Users/dev/demo",
                stepCount = 2,
            )
            assertEquals(OTHER, coordinator.automationsComputerOf(CONVERSATION, said.copy(originInstanceUuid = OTHER)))
            assertEquals(MAC, coordinator.automationsComputerOf(CONVERSATION, said), "the active one")
            assertEquals("cloud:aicode", coordinator.automationsComputerOf(CONVERSATION, said.copy(isCloud = true)))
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

    private fun AntigravityCoreCoordinator.computersListed(): Set<String?> =
        workspaceStore.state.value.automations.map { it.originInstanceUuid }.toSet()
}

private const val MAC = DEMO_MAC
private const val OTHER = "uuid-other"
private const val SHARED_ID = "auto-shared"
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
