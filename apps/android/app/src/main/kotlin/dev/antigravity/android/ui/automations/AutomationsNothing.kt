package dev.antigravity.android.ui.automations

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import dev.antigravity.android.core.ui.components.PocketIonLoadingState
import dev.antigravity.android.core.ui.components.PocketIonPageSection
import dev.antigravity.android.core.ui.components.PocketIonSkeletonListCard
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonWaitingRoom
import dev.antigravity.android.core.ui.components.PocketIonWayOut
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.AwaitedComputer
import dev.antigravity.android.ui.LoadFailedCard
import dev.antigravity.android.ui.computerName
import dev.antigravity.android.ui.pageContentOf
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.WorkspaceAndAutomationState
import dev.antigravity.shared.domain.conversationComputerName
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.PageContent
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.UeWords

// What Automations shows while nothing is listed. Swift twin: `pageContent` and `stateCard` in `AutomationsViewController`.

/**
 * Why automations are missing. null: every computer was read, or is offline, or nobody was asked.
 *
 * @param needsGoogleSignIn the way to the computer needs a new sign-in on this phone
 */
internal fun WorkspaceAndAutomationState.whyAutomationsAreMissing(needsGoogleSignIn: Boolean): SheetListFailure? = when {
    // These are read through Google, never at the computer itself.
    signInRequiredAutomationHostNames.isNotEmpty() || (needsGoogleSignIn && !hasCompleteAutomationList) ->
        SheetListFailure(SheetListFailure.Kind.SIGN_IN, isHostRefusal = false)
    automationsLoadFailure != null -> automationsLoadFailure
    automationsLoadError != null || unavailableAutomationHostNames.isNotEmpty() ->
        SheetListFailure(SheetListFailure.Kind.NO_ANSWER)
    else -> null
}

/**
 * What stands where the automations belong. A computer that was not read never counts as one without automations.
 *
 * @param hasContent the page lists automations
 */
internal fun automationsPageContent(
    state: WorkspaceAndAutomationState,
    hasContent: Boolean,
    computer: AwaitedComputer,
    failure: SheetListFailure?,
): PageContent = pageContentOf(
    hasContent = hasContent,
    answered = state.hasCompleteAutomationList || computer.isMissing,
    failure = failure,
    offline = state.offlineAutomationHostNames.isNotEmpty() ||
        (!state.hasLoadedAutomations && computer.isOffline && !computer.isMissing),
)

/** The computers this page reads: the picked one, or all of them. */
internal fun ConnectionState.automationComputers(paired: List<RemoteHostInstance>, language: AppLanguage): List<String> {
    val scope = selectedHostScope
    fun nameNow(id: String?, name: String?) =
        conversationComputerName(isInCloud = false, originInstanceUuid = id, originHostName = name, language = language)
    if (scope is AgentsHostFilterScope.LocalHost) return listOf(nameNow(scope.id, scope.name))
    return paired.map { nameNow(it.instanceId, it.hostname) }.distinct().ifEmpty { listOf(nameNow(null, null)) }
}

/** The computers [content] is about: the ones the last read named, else the ones that are [awaited]. */
internal fun WorkspaceAndAutomationState.computersBehind(content: PageContent, awaited: List<String>): List<String> =
    when (content) {
        PageContent.OFFLINE -> offlineAutomationHostNames
        PageContent.FAILED -> unavailableAutomationHostNames
        else -> emptyList()
    }.ifEmpty { awaited }

/**
 * No automations to list: grey bars while they are on their way, then why there are none and the one thing to do. The
 * computer stays named beside the title, because another one may answer.
 */
@Composable
internal fun AutomationsNothing(
    content: PageContent,
    computers: List<String>,
    loading: PocketIonLoadingState,
    onRetry: () -> Unit,
    onNewAutomation: () -> Unit,
    hostAccessory: @Composable () -> Unit,
    isTryingAgain: Boolean = false,
    failure: SheetListFailure? = null,
) {
    val language = LocalAppLanguage.current
    val names = ComputerWords.joined(computers, language)
    PocketIonPageSection(title = tr("Scheduled", "定时运行"), trailing = hostAccessory) {
        if (loading.isWaiting) {
            PocketIonWaitingRoom(
                loading = loading,
                says = ComputerWords.connectingTo(names, language),
                wayOut = PocketIonWayOut(text = UeWords.retry(language), onClick = onRetry),
                modifier = Modifier.fillMaxWidth(),
            ) {
                PocketIonSkeletonListCard(
                    label = tr("automations", "自动化"),
                    lines = 2,
                    hasLead = true,
                    modifier = Modifier.testTag("automations-syncing-indicator"),
                )
            }
        } else {
            AutomationsCard(
                content = content,
                computers = computers,
                names = names,
                onRetry = onRetry,
                onNewAutomation = onNewAutomation,
                isTryingAgain = isTryingAgain,
                failure = failure,
                modifier = Modifier.graphicsLayer { alpha = loading.contentAlpha },
            )
        }
    }
}

/** Why no automations are listed. */
@Composable
private fun AutomationsCard(
    content: PageContent,
    computers: List<String>,
    names: String,
    onRetry: () -> Unit,
    onNewAutomation: () -> Unit,
    isTryingAgain: Boolean,
    failure: SheetListFailure?,
    modifier: Modifier,
) {
    val language = LocalAppLanguage.current
    when (content) {
        PageContent.EMPTY -> PocketIonStateCard(
            title = tr("No automations yet", "还没有自动化"),
            subtitle = tr("Say what should run, and when.", "说说要做什么、什么时候做。"),
            icon = SolidGlyphs.Clock,
            iconSlot = PocketIonAccentSlot.VIOLET,
            actionText = UeWords.newAutomation(language),
            actionTestTag = "btn-empty-agent-automation",
            onActionClick = onNewAutomation,
            modifier = modifier.testTag("automations-empty-card"),
        )

        PageContent.REFUSED, PageContent.OFFLINE, PageContent.FAILED -> {
            // "A, B is offline" is no sentence: with several of them the title says what is missing, the line why.
            val areSeveralOffline = content == PageContent.OFFLINE && computers.size > 1
            LoadFailedCard(
                content = if (areSeveralOffline) PageContent.FAILED else content,
                computerName = names,
                what = tr("load automations", "加载自动化"),
                failure = failure,
                failedLine = when {
                    !areSeveralOffline -> null
                    names.isEmpty() -> tr("Your computers are offline.", "你的电脑都已离线。")
                    else -> ComputerWords.fill(tr("{name} are offline.", "{name} 已离线。"), names, language)
                },
                isTryingAgain = isTryingAgain,
                onRetry = onRetry,
                modifier = modifier.testTag(
                    when (content) {
                        PageContent.REFUSED -> "automations-refused-card"
                        PageContent.OFFLINE -> "automations-hosts-offline"
                        else -> "automations-not-loaded"
                    },
                ),
            )
        }

        // Pulled while nothing was there yet: the ring of the pull says that it works.
        PageContent.BARS, PageContent.CONTENT, PageContent.NO_MATCHES -> Unit
    }
}
