package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.MissingSkill
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A skill was picked for a message and is gone from the computer when the message goes out. */
class MissingSkillSendDomainTest {
    private val conversation = "b1c2d3e4-0002-4000-8000-000000000002"
    private val workspace = "file:///Users/dev/sample"

    /** A computer whose skills can go away. */
    private class Computer(var skills: List<String>?) {
        var sent = 0
        val engine = MockEngine { request ->
            val method = request.url.encodedPath.substringAfterLast('/')
            val names = skills
            val body = when (method) {
                "GetAllCascadeTrajectories" -> """{"trajectorySummaries":{}}"""
                "GetSlashCommands" -> """{"commands":[]}"""
                "GetAllWorkflows" -> """{"workflows":[]}"""
                "ListMcpPrompts" -> """{"prompts":[]}"""
                "GetAllSkills" -> names?.joinToString(",", """{"skills":[""", "]}") { name ->
                    """{"name":"$name","description":"A skill","path":"/Users/dev/.gemini/config/skills/$name/SKILL.md","customizationScope":"CUSTOMIZATION_SCOPE_GLOBAL"}"""
                }
                "SendUserCascadeMessage" -> "{}".also { sent += 1 }
                else -> "{}"
            }
            if (body == null) {
                respond("shed", HttpStatusCode.ServiceUnavailable)
            } else {
                respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
    }

    private suspend fun phone(computer: Computer, storage: InMemoryProjectionStorage): AntigravityCoreCoordinator {
        val secrets = InMemorySecretStore()
        secrets.saveCredentials(
            SavedBackendCredentials(
                endpointUrlString = "https://127.0.0.1:42100",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                hostname = "demo-mac",
                csrfToken = "test-csrf",
            ),
        )
        val coordinator = AntigravityCoreCoordinator(
            secretStore = secrets,
            projectionStorage = storage,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
            clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                AntigravityKmpRpcClient(
                    host = host,
                    csrfToken = csrf,
                    sessionCookie = cookie,
                    authUser = authUser,
                    resolvedInstanceUuid = resolvedUuid,
                    relayApiKey = relayApiKey,
                    tlsConfig = tlsConfig,
                    httpClientOverride = HttpClient(computer.engine),
                )
            },
        )
        coordinator.restoreSavedSession(startSummaryStream = false)
        coordinator.conversationSyncStore.upsertSummary(
            CascadeSummary(
                cascadeId = conversation,
                title = "Release",
                projectSlug = "sample",
                workspaceUri = workspace,
                branchName = "main",
                status = CortexStepStatus.DONE,
                stepCount = 2,
                updatedAtEpochMs = 1_794_406_100_000L,
            ),
        )
        coordinator.chatStore.setActiveCascade(conversation)
        return coordinator
    }

    /** The phone has seen `/release-notes`, was closed, and by now the computer has [skillsNow]. */
    private suspend fun phoneThatKnewReleaseNotes(
        skillsNow: List<String>?,
        storage: InMemoryProjectionStorage = InMemoryProjectionStorage(),
    ): Pair<AntigravityCoreCoordinator, Computer> {
        val computer = Computer(listOf("release-notes", "go-testing"))
        val before = phone(computer, storage)
        val known = before.refreshSlashCommands(workspaceUris = listOf(workspace), force = true, userInitiated = true)
        assertTrue(known.orEmpty().any { it.command == "/release-notes" })
        computer.skills = skillsNow
        return phone(computer, storage) to computer
    }

    @Test
    fun aMessageWithASkillThatIsGoneStaysAndSaysWhatIsMissing() = runTest {
        withContext(Dispatchers.Default) {
            val (phone, computer) = phoneThatKnewReleaseNotes(skillsNow = listOf("go-testing"))

            val outcome = phone.sendMessage(conversation, "/release-notes for two", workspace)

            assertEquals(false, outcome.dispatchedLive)
            assertEquals(false, outcome.queuedInOutbox, "Waiting would not bring the skill back")
            assertEquals(0, computer.sent)
            val failed = assertNotNull(phone.chatStore.state.value.lastFailedSendByCascadeId[conversation])
            assertEquals("/release-notes", MissingSkill.nameIn(failed.errorMessage))
            assertEquals(SendDeliveryState.FAILED.wireValue, failed.deliveryStateCode)
        }
    }

    @Test
    fun aSkillThatWentWhileTheMessageWasInTheBoxIsStillMissed() = runTest {
        withContext(Dispatchers.Default) {
            val computer = Computer(listOf("release-notes", "go-testing"))
            val phone = phone(computer, InMemoryProjectionStorage())
            phone.refreshSlashCommands(workspaceUris = listOf(workspace), force = true, userInitiated = true)
            computer.skills = listOf("go-testing")
            // The list was read again before the message goes out, so the newest list says nothing about the skill.
            phone.refreshSlashCommands(workspaceUris = listOf(workspace), force = true, userInitiated = true)

            phone.sendMessage(conversation, "/release-notes for two", workspace)

            assertEquals(0, computer.sent)
            val failed = phone.chatStore.state.value.lastFailedSendByCascadeId[conversation]
            assertEquals("/release-notes", MissingSkill.nameIn(failed?.errorMessage))
        }
    }

    @Test
    fun aMessageGoesOutWhenItsSkillIsThereOrTheComputerCannotSay() = runTest {
        withContext(Dispatchers.Default) {
            for (skillsNow in listOf(listOf("release-notes", "go-testing"), null)) {
                val (phone, computer) = phoneThatKnewReleaseNotes(skillsNow)
                phone.sendMessage(conversation, "/release-notes for two", workspace)
                assertEquals(1, computer.sent, "skills now: $skillsNow")
                assertNull(phone.chatStore.state.value.lastFailedSendByCascadeId[conversation])
            }
        }
    }

    @Test
    fun aMessageThatWaitedForTheComputerIsCheckedWhenItGoesOut() = runTest {
        withContext(Dispatchers.Default) {
            val storage = InMemoryProjectionStorage()
            val (phone, computer) = phoneThatKnewReleaseNotes(skillsNow = listOf("go-testing"), storage)
            storage.enqueueOutbox(
                DurableOutboxEntry(
                    id = "waiting-1",
                    cascadeId = conversation,
                    kind = OutboxPayloadKind.USER_MESSAGE,
                    messageText = "/release-notes for two",
                    stepIndex = 2,
                    workspaceUri = workspace,
                ),
            )

            phone.replayPendingOutbox()

            assertEquals(0, computer.sent)
            val failed = phone.chatStore.state.value.lastFailedSendByCascadeId[conversation]
            assertEquals("/release-notes", MissingSkill.nameIn(failed?.errorMessage))
            assertEquals(emptyList(), storage.loadPendingOutbox(), "Waiting longer would not bring the skill back")
        }
    }

    @Test
    fun aPathAtTheStartIsNotASkill() = runTest {
        withContext(Dispatchers.Default) {
            val (phone, computer) = phoneThatKnewReleaseNotes(skillsNow = listOf("go-testing"))
            phone.sendMessage(conversation, "/tmp is full", workspace)
            assertEquals(1, computer.sent)
        }
    }

    @Test
    fun retryChecksAgainAndEditPutsEverythingBackIntoTheBox() = runTest {
        withContext(Dispatchers.Default) {
            val (phone, computer) = phoneThatKnewReleaseNotes(skillsNow = listOf("go-testing"))
            val file = ComposerAttachmentChip(id = "f1", label = "@main.go", kind = ComposerAttachmentChip.Kind.FILE_MENTION)
            phone.sendMessage(conversation, "/release-notes for two", workspace, attachments = listOf(file))
            phone.retryLastFailedMessage(conversation)
            assertEquals(0, computer.sent)

            phone.chatStore.setDraftInputText("Typed since")
            val edited = assertNotNull(phone.editFailedSend(conversation))

            assertEquals("Typed since\n/release-notes for two", edited.text)
            assertEquals(false, edited.isConversationGone)
            assertEquals(edited.text, phone.chatStore.state.value.draftInputText)
            assertEquals(listOf("@main.go"), phone.workspaceStore.state.value.attachedComposerChips.map { it.label })
            assertNull(phone.chatStore.state.value.lastFailedSendByCascadeId[conversation])
            assertNull(phone.editFailedSend(conversation), "There is nothing left to edit")
        }
    }

    @Test
    fun aPickedCommandComesBackAsAChip() = runTest {
        withContext(Dispatchers.Default) {
            val storage = InMemoryProjectionStorage()
            storage.saveFailedSend(
                FailedSendRequest(
                    cascadeId = conversation,
                    stepIndex = 0,
                    message = "/automation Every morning",
                    workspaceUri = workspace,
                    errorMessage = MissingSkill.reason("go-lint"),
                ),
            )
            val phone = phone(Computer(listOf("go-testing")), storage)
            phone.hydratePersistedDeliveryState()

            assertEquals("Every morning", phone.editFailedSend(conversation)?.text)
            assertEquals("/automation", phone.chatStore.state.value.composerWorkflowCommand)
        }
    }
}
