package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ContextCandidateCategory
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** The offline demo has the data of the pictures, but it goes on like the real app. */
class OfflineDemoTest {
    private val asking = "cas-rate-limiter"

    private suspend fun inDemo(check: suspend AntigravityCoreCoordinator.() -> Unit) {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false)
        try {
            coordinator.enterInteractiveDemoMode()
            coordinator.check()
        } finally {
            coordinator.close()
        }
    }

    private fun AntigravityCoreCoordinator.row(id: String) = syncState.value.summaries.first { it.cascadeId == id }

    private fun AntigravityCoreCoordinator.stepsOf(id: String) = chatState.value.stepsByCascadeId[id].orEmpty()

    private fun AntigravityCoreCoordinator.needsYou() =
        approvalSyncCoordinator.waitingApprovalSummaries(syncState.value.summaries).map { it.cascadeId }

    @Test
    fun onlyThePicturesStandStill() = runTest {
        inDemo {
            assertTrue(isVerificationMode)
            assertFalse(isPictureMode)
            assertTrue(abs(currentTimeMillis() - row(asking).updatedAtEpochMs) < 60_000L, "the demo's times don't end now")
        }
        val pictures = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            assertTrue(pictures.isPictureMode)
            assertEquals(EsddVerificationFixtures.BASE_NOW_EPOCH_MS, pictures.row(asking).updatedAtEpochMs)
        } finally {
            pictures.close()
        }
    }

    @Test
    fun everyConversationHasSomethingInIt() = runTest {
        inDemo {
            for (summary in syncState.value.summaries) {
                val steps = stepsOf(summary.cascadeId)
                assertEquals(CortexStepType.USER_INPUT, steps.firstOrNull()?.type, "${summary.title} opens empty")
                assertTrue(steps.size > 1, "${summary.title} has no answer")
                assertTrue(steps.all { it.createdAtEpochMs <= currentTimeMillis() })
            }
        }
    }

    @Test
    fun filesBelongToTheirProjectAndNoneIsChosen() = runTest {
        inDemo {
            val candidates = workspaceStore.state.value.contextCandidates
            assertTrue(candidates.none { it.isSelected })
            for (project in workspaceStore.state.value.projects) {
                val files = candidates.filter {
                    it.category == ContextCandidateCategory.FILES && it.targetUri.orEmpty().startsWith(project.workspaceUri)
                }
                assertTrue(files.isNotEmpty(), "${project.name} has no files")
            }
        }
    }

    @Test
    fun anAnswerInTheConversationTakesItsRowOutOfNeedsYou() = runTest {
        for (approved in listOf(true, false)) {
            inDemo {
                assertTrue(asking in needsYou())
                val request = stepsOf(asking).first { it.isWaitingForUser }
                answerRequestLocally(asking, request.stepIndex, approved, request.waitingInteractionKey)
                assertFalse(asking in needsYou(), "Home still asks after approved=$approved")
                assertEquals(approved, isCascadeActivelyStreaming(asking))
            }
        }
    }

    @Test
    fun stopEndsTheTurnBeforeAndAfterAllow() = runTest {
        for (allowsFirst in listOf(true, false)) {
            inDemo {
                if (allowsFirst) {
                    val request = stepsOf(asking).first { it.isWaitingForUser }
                    answerRequestLocally(asking, request.stepIndex, approved = true)
                }
                stopConversation(asking, instanceUuidOverride = null)
                assertFalse(isCascadeActivelyStreaming(asking))
                assertEquals(CortexStepStatus.CANCELLED, row(asking).status)
                assertFalse(row(asking).isEffectivelyRunning)
                assertFalse(asking in needsYou())
            }
        }
    }

    @Test
    fun aMessageFromHomeBeginsAConversationInTheChosenProject() = runTest {
        inDemo {
            val before = stepsOf(asking)
            val project = workspaceStore.state.value.projects.first { it.id == "web-console" }
            val id = startDemoConversation(title = "Make the header smaller", project = project, isCloud = true)
            sendMessage(cascadeId = id, message = "Make the header smaller", workspaceUri = project.workspaceUri, isCloud = true)

            assertNotEquals(asking, id)
            assertEquals(before, stepsOf(asking), "the message went into another conversation")
            assertEquals("web-console", row(id).projectSlug)
            assertTrue(row(id).isCloud)
            assertEquals(listOf(CortexStepType.USER_INPUT, CortexStepType.PLANNER_RESPONSE), stepsOf(id).map { it.type })
            assertEquals("Make the header smaller", stepsOf(id).first().userInput)
            assertFalse(isCascadeActivelyStreaming(id))
        }
    }

    @Test
    fun aPullEndsQuietlyAndChangesNothing() = runTest {
        inDemo {
            val rows = syncState.value.summaries
            val steps = stepsOf(asking)
            PulledList.entries.forEach { refreshFromPull(it) }
            refreshAutomationsFromPull()
            refreshConversationFromPull(asking)
            assertEquals(rows, syncState.value.summaries)
            assertEquals(steps, stepsOf(asking))
            assertEquals(null, chatState.value.stepLoadErrorText)
        }
    }
}
