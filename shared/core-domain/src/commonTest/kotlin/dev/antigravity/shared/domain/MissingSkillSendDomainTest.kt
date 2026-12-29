package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ComposerDraft
import dev.antigravity.shared.model.ComposerDraftPart
import dev.antigravity.shared.model.ComposerNameRef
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime

/** A skill was picked for a message and is gone from the computer when the message goes out. */
class MissingSkillSendDomainTest {
    private val conversation = "b1c2d3e4-0002-4000-8000-000000000002"
    private val workspace = "file:///Users/dev/sample"
    private val waitingMessage = DurableOutboxEntry(
        id = "waiting-1",
        cascadeId = conversation,
        kind = OutboxPayloadKind.USER_MESSAGE,
        messageText = "/release-notes for two",
        stepIndex = 2,
        workspaceUri = workspace,
    )

    /** A computer whose skills can go away. */
    private class Computer(var skills: List<String>?) {
        var sent = 0
        var skillReads = 0

        /** Holds the list of skills back, as a slow computer does. */
        var skillsAnswer: CompletableDeferred<Unit>? = null
        val engine = MockEngine { request ->
            val method = request.url.encodedPath.substringAfterLast('/')
            if (method == "GetAllSkills") {
                skillReads += 1
                skillsAnswer?.await()
            }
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
            val listed = phone.conversationSyncStore.state.value.summaries.first { it.cascadeId == conversation }
            assertEquals(failed.errorMessage, listed.statusSubtitle, "Retry alone would not help")
        }
    }

    @Test
    fun aMessageThatCameBackByItselfIsInlineAndEditDoesNotAddItAgain() = runTest {
        withContext(Dispatchers.Default) {
            for (message in listOf("/release-notes for two", "/release-notes")) {
                val (phone, _) = phoneThatKnewReleaseNotes(skillsNow = listOf("go-testing"))
                val photo = ComposerAttachmentChip(
                    id = "p1",
                    label = "photo.jpg",
                    kind = ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
                    targetUri = "attachment://photo/p1/photo.jpg",
                    inlinePayload = "AAAA",
                )

                phone.sendMessage(conversation, message, workspace, attachments = listOf(photo))
                val back = phone.chatStore.state.value
                assertEquals(message, back.draftInputText.trim())
                assertEquals(listOf("/release-notes"), back.draft.names.map { it.copyToken })

                assertEquals(message, phone.editFailedSend(conversation)?.text?.trim())
                assertEquals(listOf(photo), phone.workspaceStore.state.value.attachedComposerChips)
                assertNull(phone.chatStore.state.value.lastFailedSendByCascadeId[conversation])
            }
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
    fun aMessageDoesNotWaitForAListThatTheComputerHasGivenBefore() = runTest {
        withContext(Dispatchers.Default) {
            val computer = Computer(listOf("release-notes", "go-testing"))
            val phone = phone(computer, InMemoryProjectionStorage())
            phone.refreshSlashCommands(listOf("file:///Users/dev/other"), force = true, userInitiated = true)
            val readsBefore = computer.skillReads
            val slowAnswer = CompletableDeferred<Unit>()
            computer.skillsAnswer = slowAnswer
            computer.skills = listOf("go-testing")

            val took = measureTime { phone.sendMessage(conversation, "/release-notes for two", workspace) }

            assertEquals(1, computer.sent)
            assertTrue(took < 1_900.milliseconds, "It waited for the list: $took")

            slowAnswer.complete(Unit)
            phone.refreshSlashCommands(listOf(workspace), force = true, userInitiated = true)
            assertTrue(computer.skillReads > readsBefore, "The list was not read again")
            phone.sendMessage(conversation, "/release-notes for three", workspace)
            assertEquals(1, computer.sent, "By now the phone knows that the skill is gone")
            val failed = phone.chatStore.state.value.lastFailedSendByCascadeId[conversation]
            assertEquals("/release-notes", MissingSkill.nameIn(failed?.errorMessage))
        }
    }

    @Test
    fun anOldListIsReadAgainBeforeTheMessageLeaves() = runTest {
        withContext(Dispatchers.Default) {
            val computer = Computer(listOf("release-notes", "go-testing"))
            val phone = phone(computer, InMemoryProjectionStorage())
            var nowMs = 1_794_406_100_000L
            phone.slashCatalogClockMs = { nowMs }
            phone.refreshSlashCommands(listOf(workspace), force = true, userInitiated = true)

            nowMs += 4 * 60_000L
            val slowAnswer = CompletableDeferred<Unit>()
            computer.skillsAnswer = slowAnswer
            val took = measureTime { phone.sendMessage(conversation, "/release-notes for two", workspace) }
            assertEquals(1, computer.sent)
            assertTrue(took < 1_900.milliseconds, "It waited for a list that is four minutes old: $took")
            slowAnswer.complete(Unit)
            phone.refreshSlashCommands(listOf(workspace), force = true, userInitiated = true)

            nowMs += 6 * 60_000L
            computer.skills = listOf("go-testing")
            phone.sendMessage(conversation, "/release-notes for three", workspace)
            assertEquals(1, computer.sent, "It left with a list that is six minutes old")
            val failed = phone.chatStore.state.value.lastFailedSendByCascadeId[conversation]
            assertEquals("/release-notes", MissingSkill.nameIn(failed?.errorMessage))
        }
    }

    @Test
    fun aMessageThatWaitedIsCheckedAlsoWhenTheListCameInTheSameRun() = runTest {
        withContext(Dispatchers.Default) {
            val storage = InMemoryProjectionStorage()
            val computer = Computer(listOf("release-notes", "go-testing"))
            val phone = phone(computer, storage)
            var nowMs = 1_794_406_100_000L
            phone.slashCatalogClockMs = { nowMs }
            phone.refreshSlashCommands(listOf(workspace), force = true, userInitiated = true)
            storage.enqueueOutbox(waitingMessage)
            nowMs += 2 * 60_000L
            computer.skills = listOf("go-testing")

            phone.replayPendingOutbox()

            assertEquals(0, computer.sent)
            val failed = phone.chatStore.state.value.lastFailedSendByCascadeId[conversation]
            assertEquals("/release-notes", MissingSkill.nameIn(failed?.errorMessage))
        }
    }

    @Test
    fun aMessageThatWaitedForTheComputerIsCheckedWhenItGoesOut() = runTest {
        withContext(Dispatchers.Default) {
            val storage = InMemoryProjectionStorage()
            val (phone, computer) = phoneThatKnewReleaseNotes(skillsNow = listOf("go-testing"), storage)
            storage.enqueueOutbox(waitingMessage)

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
            val photo = ComposerAttachmentChip(
                id = "p1",
                label = "photo.jpg",
                kind = ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
                targetUri = "attachment://photo/p1/photo.jpg",
                inlinePayload = "AAAA",
            )
            phone.sendMessage(conversation, "/release-notes for two", workspace, attachments = listOf(photo))
            phone.retryLastFailedMessage(conversation)
            assertEquals(0, computer.sent)

            phone.chatStore.setDraftInputText("Typed")
            val edited = assertNotNull(phone.editFailedSend(conversation, draftOnScreen = "Typed since"))

            assertEquals("Typed since\n/release-notes for two", edited.text)
            assertEquals(false, edited.isConversationGone)
            assertEquals(edited.text, phone.chatStore.state.value.draftInputText)
            assertEquals(listOf("/release-notes"), phone.chatStore.state.value.draft.names.map { it.copyToken })
            assertEquals(listOf("photo.jpg"), phone.workspaceStore.state.value.attachedComposerChips.map { it.label })
            assertNull(phone.chatStore.state.value.lastFailedSendByCascadeId[conversation])
            assertNull(phone.editFailedSend(conversation), "There is nothing left to edit")
        }
    }

    /** A phone with a message in [cascadeId] that wasn't sent. */
    private suspend fun phoneWithFailedMessage(message: String, cascadeId: String = conversation): AntigravityCoreCoordinator {
        val storage = InMemoryProjectionStorage()
        storage.saveFailedSend(
            FailedSendRequest(
                cascadeId = cascadeId,
                stepIndex = 0,
                message = message,
                workspaceUri = workspace,
                errorMessage = MissingSkill.reason("go-lint"),
            ),
        )
        val phone = phone(Computer(listOf("go-testing")), storage)
        phone.hydratePersistedDeliveryState()
        phone.chatStore.setActiveCascade(cascadeId)
        return phone
    }

    @Test
    fun aPickedCommandComesBackAsAnInlineName() = runTest {
        withContext(Dispatchers.Default) {
            val phone = phoneWithFailedMessage("/automation Every morning")

            assertEquals("/automation Every morning", phone.editFailedSend(conversation)?.text)
            assertEquals(listOf("/automation"), phone.chatStore.state.value.draft.names.map { it.copyToken })
        }
    }

    @Test
    fun aCommandThatWasPickedSinceStaysInFront() = runTest {
        withContext(Dispatchers.Default) {
            val phone = phoneWithFailedMessage("/automation Every morning")
            val browserRef = ComposerNameRef.fromCommandToken("/browser")!!
            val currentDraft = ComposerDraft.of(
                listOf(ComposerDraftPart.Name(browserRef), ComposerDraftPart.Text(" Typed since")),
            )
            phone.chatStore.setDraft(currentDraft)

            val edited = phone.editFailedSend(conversation, draftObjectOnScreen = currentDraft)
            assertEquals("/browser Typed since\n/automation Every morning", edited?.text)
            assertEquals(listOf("/browser", "/automation"), phone.chatStore.state.value.draft.names.map { it.copyToken })
        }
    }

    @Test
    fun theFirstMessageOfANewConversationGoesHomeWithWhatWasTypedSince() = runTest {
        withContext(Dispatchers.Default) {
            val phone = phoneWithFailedMessage("/plan the release", cascadeId = "cascade-new-1")
            phone.chatStore.setHomeDraftInputText("On Home")

            val edited = assertNotNull(phone.editFailedSend("cascade-new-1", draftOnScreen = "Typed since"))

            assertEquals(true, edited.isConversationGone)
            assertEquals("On Home\nTyped since\n/plan the release", edited.text)
            val chat = phone.chatStore.state.value
            assertEquals(edited.text, chat.homeDraftInputText)
            assertEquals(listOf("/plan"), chat.homeDraft.names.map { it.copyToken })
            assertEquals("", chat.draftForCascade("cascade-new-1"))
        }
    }

    @Test
    fun leavingAConversationKeepsWhatWasTyped() = runTest {
        withContext(Dispatchers.Default) {
            val phone = phone(Computer(emptyList()), InMemoryProjectionStorage())
            phone.chatStore.setDraftInputText("Typed")

            phone.discardPendingDraftConversation()

            assertEquals("Typed", phone.chatStore.state.value.draftInputText)
        }
    }
}
