package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.platform.SecretStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A new conversation that only this phone knows is the same page as the draft. Swift twin: `UnsentPageTests.swift`. */
class UnsentPageTest {
    private val studio = RemoteHostInstance(
        instanceId = "demo-studio", hostname = "Studio", channel = RemoteConnectionChannel.DIRECT_HOST,
        endpointUrl = "http://127.0.0.1:18799", isOnline = true,
    )
    private val laptop = studio.copy(instanceId = "demo-laptop", hostname = "Laptop", endpointUrl = "http://127.0.0.1:18798")
    private val shop = project("shop", studio, branch = "main")
    private val notes = project("notes", studio, branch = "drafts")
    private val cloud = ProjectWorkspace(
        id = "cloud:demo/shop", name = "demo/shop", pathDisplay = "demo/shop", workspaceUri = "cloud://demo/shop",
        runtime = ProjectRuntimeTarget.CLOUD, hostName = "Cloud",
    )

    private fun project(id: String, computer: RemoteHostInstance, branch: String) = ProjectWorkspace(
        id = id, name = id, pathDisplay = "/demo/$id", workspaceUri = "file:///demo/$id",
        runtime = ProjectRuntimeTarget.MAC_BOOK_PRO, hostName = computer.hostname, activeBranch = branch,
        originInstanceUuid = computer.instanceId, localProjectId = "local-$id",
    )

    private fun coordinator(secrets: SecretStore = InMemorySecretStore()): AntigravityCoreCoordinator {
        val coordinator = AntigravityCoreCoordinator(
            secretStore = secrets, autoPreloadConversations = false, enableForegroundHeartbeatLoop = false,
        )
        coordinator.connectionStore.seedVerificationConnection(activeHost = studio, knownHosts = listOf(studio, laptop))
        coordinator.isVerificationMode = false
        coordinator.connectionStore.selectHostScope(AgentsHostFilterScope.LocalHost(studio.instanceId, studio.hostname))
        coordinator.workspaceStore.seedFixture(
            projects = listOf(shop, notes, cloud), automations = emptyList(), availableRepos = emptyList(),
            contextCandidates = emptyList(), selectedProjectId = shop.id,
        )
        return coordinator
    }

    private fun AntigravityCoreCoordinator.row(id: String) = syncState.value.summaries.first { it.cascadeId == id }

    @Test
    fun aNewConversationIsAPageUntilSomethingWasSent() {
        val coordinator = coordinator()
        val id = coordinator.createLocalDraftConversation(projectSlug = shop.id, workspaceUri = shop.workspaceUri)

        val page = assertNotNull(coordinator.openUnsentConversation())
        assertEquals(listOf("shop", "shop", shop.workspaceUri), listOf(page.projectId, page.projectName, page.workspaceUri))
        assertEquals(studio.instanceId, page.originInstanceUuid)
        assertFalse(page.isCloud)

        coordinator.chatStore.injectDebugSteps(
            listOf(CascadeStep(cascadeId = id, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Hello")),
        )
        assertNull(coordinator.openUnsentConversation())
    }

    @Test
    fun theDraftIsTheOpenPageAsLongAsItHasNoConversation() {
        val coordinator = coordinator()
        assertNull(coordinator.openUnsentConversation())
        val draft = coordinator.openAutomationPromptDraft()
        assertEquals(draft, coordinator.openUnsentConversation())
    }

    @Test
    fun anotherProjectStaysInTheSameConversation() {
        val coordinator = coordinator()
        val id = coordinator.createLocalDraftConversation(projectSlug = shop.id, workspaceUri = shop.workspaceUri)
        coordinator.chatStore.setDraftInputText("A page for refunds")
        assertEquals("main", coordinator.row(id).branchName)

        coordinator.updatePendingDraftProject(notes.id)

        val row = coordinator.row(id)
        assertEquals(listOf("notes", notes.workspaceUri, "drafts"), listOf(row.projectSlug, row.workspaceUri, row.branchName))
        assertEquals("local-notes", row.localProjectId)
        assertEquals(studio.instanceId, row.originInstanceUuid)
        assertEquals(id, coordinator.chatState.value.activeCascadeId)
        assertEquals("A page for refunds", coordinator.chatState.value.draftInputText)

        coordinator.updatePendingDraftProject("")
        val without = coordinator.row(id)
        assertTrue(AntigravityCloudDetector.isNoProjectSlug(without.projectSlug))
        assertEquals(listOf("", ""), listOf(without.workspaceUri, without.branchName))
        assertNull(without.localProjectId)
    }

    @Test
    fun anotherComputerDoesNotKeepAProjectItDoesNotHave() {
        val coordinator = coordinator()
        val id = coordinator.createLocalDraftConversation(projectSlug = shop.id, workspaceUri = shop.workspaceUri)

        coordinator.updatePendingDraftHost(laptop.instanceId, laptop.hostname)

        val row = coordinator.row(id)
        assertEquals(listOf(laptop.instanceId, laptop.hostname), listOf(row.originInstanceUuid, row.originHostName))
        assertTrue(AntigravityCloudDetector.isNoProjectSlug(row.projectSlug))
        assertEquals("", row.workspaceUri)
        assertEquals(id, coordinator.chatState.value.activeCascadeId)
    }

    @Test
    fun aCloudConversationCanGoToAComputer() {
        val coordinator = coordinator()
        val id = coordinator.createLocalDraftConversation(projectSlug = cloud.id, workspaceUri = cloud.workspaceUri, isCloud = true)
        assertTrue(assertNotNull(coordinator.openUnsentConversation()).isCloud)

        coordinator.updatePendingDraftProject(shop.id)

        val row = coordinator.row(id)
        assertFalse(row.isCloud)
        assertFalse(coordinator.isSummaryCloudRuntime(id, row))
        assertEquals(listOf("shop", studio.instanceId), listOf(row.projectSlug, row.originInstanceUuid))
    }

    @Test
    fun whatIsStoredUntilItHasANameIsShownInTheLanguageOfTheApp() {
        val coordinator = coordinator()
        val conversation = coordinator.row(coordinator.createLocalDraftConversation())
        val automation = conversation.copy(title = "New Automation")
        assertEquals("New conversation", coordinator.displayTitleForSummary(conversation))
        assertEquals("New automation", coordinator.displayTitleForSummary(automation))
        assertEquals("New automation", coordinator.displayTitleForSummary(automation.copy(cascadeId = "cas-demo", stepCount = 3)))

        coordinator.settingsStore.setAppLanguage(AppLanguage.ZH_HANS)
        assertEquals("新建对话", coordinator.displayTitleForSummary(conversation))
        assertEquals("新建自动化", coordinator.displayTitleForSummary(automation))
        assertEquals("Release notes", coordinator.displayTitleForSummary(conversation.copy(title = "Release notes")))
    }

    /** The system may be wrong about the network, and who taps Retry must not get nothing. */
    @Test
    fun retryLooksEvenWithoutInternet() = runTest {
        val secrets = CountingSecrets()
        val coordinator = coordinator(secrets)
        try {
            coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
            secrets.reads = 0
            assertFalse(coordinator.reconnectNowInternal(userInitiated = false))
            assertEquals(0, secrets.reads, "nobody asked")
            coordinator.lookForUnsentPageComputer()
            assertTrue(secrets.reads > 0, "Retry did nothing")
        } finally {
            coordinator.close()
        }
    }

    private class CountingSecrets(private val store: InMemorySecretStore = InMemorySecretStore()) : SecretStore by store {
        var reads = 0

        override suspend fun loadCredentials(): SavedBackendCredentials? {
            reads += 1
            return store.loadCredentials()
        }
    }
}
