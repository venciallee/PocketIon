package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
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

/** What a computer refuses is told with what didn't work, the name of the computer or its own words, and no code. */
class FailedWriteWordsTest {
    private fun clientThatFails() = AntigravityKmpRpcClient(
        host = RemoteHostInstance(
            instanceId = "lan-dev",
            hostname = "dev-mac",
            channel = RemoteConnectionChannel.DIRECT_HOST,
            endpointUrl = "http://127.0.0.1:9",
            isOnline = true,
        ),
        httpClientOverride = HttpClient(
            MockEngine {
                respond(
                    content = """{"code":"internal","message":"disk is full"}""",
                    status = HttpStatusCode.InternalServerError,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        ),
    )

    private fun told(act: suspend (AntigravityKmpRpcClient, AppLanguage, (String) -> Unit) -> Unit, expected: Map<AppLanguage, String>) =
        runTest {
            withContext(Dispatchers.Default) {
                for ((language, sentence) in expected) {
                    val said = mutableListOf<String>()
                    act(clientThatFails(), language, said::add)
                    assertEquals(listOf(sentence), said)
                }
            }
        }

    private fun chatStore(language: AppLanguage, tell: (String) -> Unit) = CascadeChatDomainStore(
        projectionStorage = InMemoryProjectionStorage(),
        onCapabilityError = tell,
        language = { language },
        computerName = { "MacBook Pro" },
    )

    private fun orchestration(language: AppLanguage, tell: (String) -> Unit) = OrchestrationAndSideChannelStore(
        onCapabilityError = tell,
        language = { language },
        computerName = { "MacBook Pro" },
    )

    @Test
    fun aRevertThatFails() = told(
        act = { client, language, tell -> chatStore(language, tell).revertToStep(client, cascadeId = "cas-1", stepIndex = 0) },
        expected = mapOf(
            AppLanguage.ENGLISH to "Couldn’t revert the conversation · disk is full",
            AppLanguage.ZH_HANS to "无法回退对话 · disk is full",
        ),
    )

    @Test
    fun aForkThatFailsSaysTheSameOverTheBox() = told(
        act = { client, language, tell ->
            val store = chatStore(language, tell)
            store.forkConversation(client, cascadeId = "cas-1", forkAtStepIndex = 0)
            assertEquals(language.t("Couldn’t fork the conversation · disk is full", "无法分叉对话 · disk is full"), store.state.value.stepLoadErrorText)
        },
        expected = mapOf(
            AppLanguage.ENGLISH to "Couldn’t fork the conversation · disk is full",
            AppLanguage.ZH_HANS to "无法分叉对话 · disk is full",
        ),
    )

    @Test
    fun aBackgroundTaskThatCannotBeStopped() = told(
        act = { client, language, tell -> orchestration(language, tell).cancelBackgroundTask(client, cascadeId = "cas-1", taskId = "race") },
        expected = mapOf(
            AppLanguage.ENGLISH to "Couldn’t stop the background task · disk is full",
            AppLanguage.ZH_HANS to "无法停止后台任务 · disk is full",
        ),
    )

    @Test
    fun aSubagentThatCannotBeStopped() = told(
        act = { client, language, tell -> orchestration(language, tell).stopSubagent(client, cascadeId = "cas-1", subagentId = "sub-1") },
        expected = mapOf(
            AppLanguage.ENGLISH to "Couldn’t stop the subagent · disk is full",
            AppLanguage.ZH_HANS to "无法停止子 Agent · disk is full",
        ),
    )
}
