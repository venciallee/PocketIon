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
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.WorkspaceAndAutomationState
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.PageContent
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.UeWords

// What Automations shows while nothing is listed. Swift twin: `pageContent` and `stateCard` in `AutomationsViewController`.

/**
 * What stands where the automations belong. A computer that was not read never counts as one without automations.
 *
 * @param hasContent the page lists automations
 * @param needsGoogleSignIn the way to the computer needs a new sign-in on this phone
 */
internal fun automationsPageContent(
    state: WorkspaceAndAutomationState,
    hasContent: Boolean,
    computer: AwaitedComputer,
    needsGoogleSignIn: Boolean,
): PageContent {
    val isUnread = !state.hasLoadedAutomations
    return PageContent.of(
        hasContent = hasContent,
        answered = state.hasCompleteAutomationList || computer.isMissing,
        refused = state.wereAutomationsRefused || state.signInRequiredAutomationHostNames.isNotEmpty(),
        // An expired sign-in makes the computer look offline too, and signing in again is what helps.
        offline = !needsGoogleSignIn &&
            (state.offlineAutomationHostNames.isNotEmpty() || (isUnread && computer.isOffline && !computer.isMissing)),
        failed = (needsGoogleSignIn && isUnread) ||
            state.automationsLoadError != null || state.unavailableAutomationHostNames.isNotEmpty(),
    )
}

/** The computers this page reads: the picked one, or all of them. */
internal fun ConnectionState.automationComputers(paired: List<RemoteHostInstance>, language: AppLanguage): List<String> {
    val scope = selectedHostScope
    if (scope is AgentsHostFilterScope.LocalHost) return listOf(computerName(scope.id, scope.name, language))
    return paired.map { computerName(it.instanceId, it.hostname, language) }.distinct()
        .ifEmpty { listOf(computerName(instanceId = null, fallback = null, language = language)) }
}

/** The computers [content] is about: the ones the last read named, else the ones that are [awaited]. */
internal fun WorkspaceAndAutomationState.computersBehind(content: PageContent, awaited: List<String>): List<String> =
    when (content) {
        PageContent.REFUSED -> signInRequiredAutomationHostNames
        PageContent.OFFLINE -> offlineAutomationHostNames
        PageContent.FAILED -> unavailableAutomationHostNames
        else -> emptyList()
    }.ifEmpty { awaited }

/**
 * No automations to list: grey bars while they are on their way, then why there are none and the one thing to do. The
 * computer stays named beside the title, because another one may answer.
 *
 * @param signsInToGoogle it is this phone's Google sign-in that ran out, not the one on the computer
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
    signsInToGoogle: Boolean = false,
) {
    val language = LocalAppLanguage.current
    val names = computers.joinToString(language.t(", ", "、"))
    PocketIonPageSection(title = tr("Scheduled", "定时运行"), trailing = hostAccessory) {
        if (loading.isWaiting) {
            PocketIonWaitingRoom(
                loading = loading,
                says = UeWords.connectingTo(names, language),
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
                signsInToGoogle = signsInToGoogle,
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
    signsInToGoogle: Boolean,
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
            val signInLine = UeWords.googleSignInExpired(language).takeIf { signsInToGoogle }
            LoadFailedCard(
                content = if (areSeveralOffline) PageContent.FAILED else content,
                computerName = names,
                what = tr("load automations", "加载自动化"),
                failedLine = if (areSeveralOffline) tr("$names are offline.", "$names 已离线。") else signInLine,
                refusedLine = signInLine,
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
