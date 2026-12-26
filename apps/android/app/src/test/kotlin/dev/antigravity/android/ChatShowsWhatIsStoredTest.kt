package dev.antigravity.android

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.chat.ChatScrollLiveUpdateGate
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.CascadeChatState
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.PlannerResponsePayload
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The chat page reads the stored state when it is drawn and starts to listen a little later, and again each time the
 * app comes back. Messages that arrive in between must be on the screen, not only in the store.
 */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ChatShowsWhatIsStoredTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `messages that arrive before the page listens are shown`() = runTest {
        val store = MutableStateFlow(CascadeChatState(activeCascadeId = "chat", isSyncingLatestSteps = true))
        var shown = store.value
        val updates = ChatScrollLiveUpdateGate().gatedFlow(source = store, isVerificationMode = { false })

        val loaded = CascadeChatState(
            activeCascadeId = "chat",
            stepsByCascadeId = mapOf("chat" to listOf(answer("chat", 0, "Hello"))),
        )
        store.value = loaded
        val page = launch { updates.collect { shown = it } }
        runCurrent()

        assertEquals(loaded, shown)
        page.cancel()
    }

    @Test
    fun `messages that arrive while the app is away are on the screen when it comes back`() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER)
        }
        composeRule.waitForIdle()
        val chat = coordinator.chatState.value.activeCascadeId
        val next = coordinator.chatState.value.stepsByCascadeId[chat].orEmpty().maxOf { it.stepIndex } + 1

        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        coordinator.chatStore.injectDebugSteps(listOf(answer(chat, next, "Written while the app was away")))
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        composeRule.waitUntilAtLeastOneExists(hasText("Written while the app was away", substring = true), 5_000)
    }

    private fun answer(chat: String, index: Int, text: String) = CascadeStep(
        cascadeId = chat,
        stepIndex = index,
        type = CortexStepType.PLANNER_RESPONSE,
        status = CortexStepStatus.DONE,
        plannerResponse = PlannerResponsePayload(response = text),
    )
}
