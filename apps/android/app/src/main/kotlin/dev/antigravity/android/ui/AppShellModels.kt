package dev.antigravity.android.ui

import androidx.compose.runtime.saveable.Saver
import dev.antigravity.android.ui.chat.ChatPlaceScreen
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.LaunchPage
import dev.antigravity.shared.protocol.SapisidHashGenerator
import kotlinx.coroutines.Job
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

internal class DrawerAnimationJobHolder(var job: Job? = null)

@Serializable
internal sealed interface AppRoute {
    @Serializable
    data object NewConversationHome : AppRoute

    @Serializable
    data class DisplayOptions(val expandSortMenu: Boolean = false) : AppRoute

    @Serializable
    data class ContextMenu(val cascadeId: String) : AppRoute

    @Serializable
    data object CreateProject : AppRoute

    @Serializable
    data class Automations(val expandedMenuId: String? = null) : AppRoute

    /** Two computers can have an automation with the same id, so [originInstanceUuid] says which one is shown. */
    @Serializable
    data class AutomationDetail(
        val automationId: String,
        val originInstanceUuid: String?,
        val openedInChat: OpenedInChat? = null,
    ) : AppRoute

    @Serializable
    data class AutomationEdit(
        val automationId: String,
        val originInstanceUuid: String?,
        val openedInChat: OpenedInChat? = null,
        /** Its page is behind it, not the conversation. */
        val isOverDetail: Boolean = true,
    ) : AppRoute

    @Serializable
    data object AutomationNew : AppRoute

    @Serializable
    data class CascadeChat(val cascadeId: String) : AppRoute

    @Serializable
    data class PermissionsPreset(val isRemote: Boolean = false) : AppRoute

    @Serializable
    data object AddContext : AppRoute

    @Serializable
    data class SlashMenu(val includeSideQuestionPreview: Boolean = false) : AppRoute

    @Serializable
    data object ModelAndMode : AppRoute

    @Serializable
    data object StructuredQuestion : AppRoute

    @Serializable
    data object PlanReview : AppRoute

    @Serializable
    data object TurnDiffReview : AppRoute

    @Serializable
    data object LiveUpdatesSpec : AppRoute

    @Serializable
    data class RulesAndSkills(
        val projectName: String = "",
        val workspaceUri: String? = null,
        val originInstanceUuid: String? = null,
        val isCloudProject: Boolean = false,
        val isGlobalCustomizations: Boolean = false,
    ) : AppRoute

    @Serializable
    data object Settings : AppRoute

    @Serializable
    data object Pairing : AppRoute

    @Serializable
    data class CloudRelaySignIn(val targetRelayUrl: String = SapisidHashGenerator.DEFAULT_ORIGIN) : AppRoute

    @Serializable
    data object TopBarShowcase : AppRoute

    val isAutomationForm: Boolean get() = this == AutomationNew || this is AutomationEdit

    /** It can say that the Google sign-in has expired, so it comes back after the next one. */
    val waitsBehindSignIn: Boolean
        get() = isAutomationForm || this is Automations || this is RulesAndSkills || this is CascadeChat ||
            this == PlanReview || this == TurnDiffReview

    /** Back from here leads to this conversation. */
    val chatBehind: OpenedInChat?
        get() = when (this) {
            is AutomationDetail -> openedInChat
            is AutomationEdit -> openedInChat.takeUnless { isOverDetail }
            else -> null
        }

    /** Home stays where it is behind these. */
    val opensOverHome: Boolean
        get() = this == ModelAndMode || this == AddContext || this is PermissionsPreset || this is SlashMenu
}

/** The conversation whose card opened an automation, and the page behind that conversation. */
@Serializable
internal data class OpenedInChat(val cascadeId: String, val chatOrigin: AppRoute)

/** Keeps a page while the phone turns, or changes its look or its text size. After an update it can be one the app no longer has. */
internal val AppRouteSaver: Saver<AppRoute, String> = Saver(
    save = { Json.encodeToString(AppRoute.serializer(), it) },
    restore = { saved ->
        try {
            Json.decodeFromString(AppRoute.serializer(), saved)
        } catch (_: SerializationException) {
            AppRoute.NewConversationHome
        }
    },
)

internal val OptionalAppRouteSaver: Saver<AppRoute?, String> = Saver(
    save = { route -> route?.let { with(AppRouteSaver) { save(it) } } },
    restore = AppRouteSaver::restore,
)

internal fun AppRoute.chatPlaceScreen(): ChatPlaceScreen = when (this) {
    is AppRoute.CascadeChat -> ChatPlaceScreen.Chat(cascadeId)
    is AppRoute.AutomationDetail -> if (openedInChat == null) ChatPlaceScreen.Elsewhere else ChatPlaceScreen.OnTopOfChat
    is AppRoute.AutomationEdit -> if (openedInChat == null) ChatPlaceScreen.Elsewhere else ChatPlaceScreen.OnTopOfChat
    AppRoute.PlanReview,
    AppRoute.TurnDiffReview,
    AppRoute.Settings,
    is AppRoute.RulesAndSkills,
    -> ChatPlaceScreen.OnTopOfChat
    else -> ChatPlaceScreen.Elsewhere
}

internal fun AppRoute.launchPage(): LaunchPage = when (this) {
    AppRoute.NewConversationHome -> LaunchPage.HOME
    AppRoute.Pairing -> LaunchPage.WELCOME
    else -> LaunchPage.OTHER
}

internal enum class ChatOverlaySheet {
    NONE,
    ADD_CONTEXT,
    MODEL_AND_MODE,
    PERMISSIONS_PRESET,
    SLASH_MENU,
    OVERVIEW,
    SIDE_QUESTION,
    SWARM_BOARD,
    ACTIVITY_CENTER,
}

internal fun routeForVerifyScene(scene: EsddVerifySceneCase): AppRoute = when (scene) {
    EsddVerifySceneCase.AGENTS_HOME -> AppRoute.NewConversationHome
    EsddVerifySceneCase.SIDEBAR_DRAWER -> AppRoute.NewConversationHome
    EsddVerifySceneCase.DISPLAY_OPTIONS -> AppRoute.DisplayOptions(expandSortMenu = true)
    EsddVerifySceneCase.CONTEXT_MENU_PIN -> AppRoute.ContextMenu("cas-flaky-settlement")
    EsddVerifySceneCase.CREATE_PROJECT -> AppRoute.CreateProject
    EsddVerifySceneCase.AUTOMATIONS -> AppRoute.Automations()
    EsddVerifySceneCase.AUTOMATION_DETAIL -> AppRoute.AutomationDetail("auto-nightly-audit", originInstanceUuid = null)
    EsddVerifySceneCase.AUTOMATION_EDIT -> AppRoute.AutomationEdit("auto-nightly-audit", originInstanceUuid = null)
    EsddVerifySceneCase.CHAT_AND_COMPOSER -> AppRoute.CascadeChat("cas-rate-limiter")
    EsddVerifySceneCase.PERMISSIONS_PRESET -> AppRoute.PermissionsPreset(isRemote = false)
    EsddVerifySceneCase.ADD_CONTEXT -> AppRoute.AddContext
    EsddVerifySceneCase.SLASH_MENU -> AppRoute.SlashMenu(includeSideQuestionPreview = true)
    EsddVerifySceneCase.MODEL_AND_MODE -> AppRoute.ModelAndMode
    EsddVerifySceneCase.STRUCTURED_QUESTION -> AppRoute.StructuredQuestion
    EsddVerifySceneCase.PLAN_REVIEW -> AppRoute.PlanReview
    EsddVerifySceneCase.TURN_DIFF_REVIEW -> AppRoute.TurnDiffReview
    EsddVerifySceneCase.LIVE_ACTIVITY_SPEC -> AppRoute.LiveUpdatesSpec
    EsddVerifySceneCase.RULES_AND_SKILLS -> AppRoute.RulesAndSkills("ledger-svc")
    EsddVerifySceneCase.SETTINGS -> AppRoute.Settings
}

internal fun routeForShowcaseScene(scene: AndroidShowcaseScene): AppRoute = when (scene) {
    AndroidShowcaseScene.WELCOME,
    AndroidShowcaseScene.CONNECT_HOST -> AppRoute.Pairing
    AndroidShowcaseScene.GLOBAL_SEARCH,
    AndroidShowcaseScene.PICK_HOME,
    AndroidShowcaseScene.PICK_SEARCH_NO_MATCHES,
    AndroidShowcaseScene.PICK_SEARCH_NOTHING,
    AndroidShowcaseScene.PICK_BRANCH,
    AndroidShowcaseScene.PICK_BRANCH_LOADING,
    AndroidShowcaseScene.PICK_BRANCH_FAILED,
    AndroidShowcaseScene.PICK_BRANCH_OFFLINE,
    AndroidShowcaseScene.PICK_PROJECT,
    AndroidShowcaseScene.PICK_MODEL,
    AndroidShowcaseScene.PICK_MODEL_LOCKED -> AppRoute.NewConversationHome
    AndroidShowcaseScene.CONVERSATION_OVERVIEW,
    AndroidShowcaseScene.LIVE_UPDATE_NOTIFICATION -> AppRoute.CascadeChat("cas-rate-limiter")
    AndroidShowcaseScene.MODEL_USAGE -> AppRoute.ModelAndMode
    AndroidShowcaseScene.AUTOMATION_NEW -> AppRoute.AutomationNew
    AndroidShowcaseScene.STEPS_RAIL_RUNNING -> AppRoute.CascadeChat("steps-rail-running")
    AndroidShowcaseScene.STEPS_RAIL_DONE -> AppRoute.CascadeChat("steps-rail-done")
    AndroidShowcaseScene.STEPS_RAIL_OPEN -> AppRoute.CascadeChat("steps-rail-open")
    AndroidShowcaseScene.STEPS_RAIL_WAITING -> AppRoute.CascadeChat("steps-rail-waiting")
    AndroidShowcaseScene.TOP_BAR -> AppRoute.TopBarShowcase
}
