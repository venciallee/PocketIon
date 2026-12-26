package dev.antigravity.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonStateCardPlace
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.PageContent
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// What a page says while it waits for a computer, and when that computer gave nothing.
// Swift twin: `WaitingForComputer.swift` and `LoadFailedLine.swift`.

/** The computer a page waits for. */
@Immutable
internal data class AwaitedComputer(
    val name: String,
    /** It can't be reached. While the app is still connecting nobody knows that yet. */
    val isOffline: Boolean,
    /** Asking it now can give an answer. */
    val canAnswer: Boolean,
    /** No computer is paired at all, so nothing will ever come. */
    val isMissing: Boolean = false,
)

/** What the computer with this id is called now. [fallback] is the name that came with the thing it owns. */
internal fun ConnectionState.computerName(instanceId: String?, fallback: String?, language: AppLanguage): String {
    val id = instanceId?.trim().orEmpty()
    val names = sequenceOf(
        availableRelayInstances.firstOrNull { id.isNotEmpty() && it.uuid == id }?.name,
        knownHosts.firstOrNull { id.isNotEmpty() && it.instanceId == id }?.hostname,
        fallback,
        activeHost?.takeIf { it.instanceId != "unpaired" }?.hostname,
    )
    return names.map { it?.trim().orEmpty() }.firstOrNull { it.isNotEmpty() }
        ?: language.t("Your computer", "你的电脑")
}

/** Whether a computer that [isOnline] or not can be asked now. */
internal fun ConnectionState.awaitedComputer(name: String, isOnline: Boolean, isVerification: Boolean): AwaitedComputer {
    val isStillConnecting = isConnecting && !isConnected
    return AwaitedComputer(
        name = name,
        isOffline = !isVerification && !isOnline && !isStillConnecting,
        canAnswer = isVerification || (isOnline && !isStillConnecting),
        isMissing = !isVerification && !hasPairedBackend && !isConnected && !isStillConnecting,
    )
}

/** The computer the conversation [summary] runs on. */
@Composable
internal fun rememberConversationComputer(
    coordinator: AntigravityCoreCoordinator,
    summary: CascadeSummary?,
): AwaitedComputer {
    val language = LocalAppLanguage.current
    val connection by coordinator.connectionState.collectAsStateWithLifecycle()
    return remember(coordinator, summary, connection, language) {
        val name = if (summary?.isCloud == true) {
            language.t("Antigravity Cloud", "Antigravity 云端")
        } else {
            connection.computerName(summary?.originInstanceUuid, summary?.originHostName, language)
        }
        connection.awaitedComputer(
            name = name,
            isOnline = coordinator.isHostOnlineForSummary(summary),
            isVerification = coordinator.isVerificationMode,
        )
    }
}

/** The computer itself turned this phone down. */
internal val SheetListFailure.isRefusal: Boolean
    get() = kind == SheetListFailure.Kind.SIGN_IN && isHostRefusal

/** Over the relay it is this phone's own Google sign-in that ran out, so the way back is on the phone. */
internal val SheetListFailure.isGoogleSignIn: Boolean
    get() = kind == SheetListFailure.Kind.SIGN_IN && !isHostRefusal

/**
 * What stands on a page whose last read ended with [failure]. A sign-in that ran out makes the computer look offline too,
 * and then signing in again is what helps.
 */
internal fun pageContentOf(
    hasContent: Boolean,
    answered: Boolean,
    failure: SheetListFailure?,
    offline: Boolean = false,
    isSearching: Boolean = false,
): PageContent = PageContent.of(
    hasContent = hasContent,
    answered = answered,
    isSearching = isSearching,
    refused = failure?.isRefusal == true,
    offline = offline && failure?.kind != SheetListFailure.Kind.SIGN_IN,
    failed = failure != null,
)

/**
 * What stands where things of a conversation belong.
 *
 * @param hasRead they were read once. It counts only when there was a computer to ask
 */
internal fun conversationPageContent(
    hasContent: Boolean,
    hasRead: Boolean,
    failure: SheetListFailure?,
    computer: AwaitedComputer,
): PageContent {
    val answered = hasRead || computer.isMissing
    // The store calls it a failure when there is no way to the computer yet. While the app still connects it is a wait.
    val isStillConnecting = !computer.canAnswer && !computer.isOffline && failure?.kind != SheetListFailure.Kind.SIGN_IN
    return pageContentOf(
        hasContent = hasContent,
        answered = answered,
        failure = failure.takeUnless { isStillConnecting },
        offline = !answered && computer.isOffline,
    )
}

/** The page says why it is empty, and offers to try again. */
internal val PageContent.isFailure: Boolean
    get() = this == PageContent.REFUSED || this == PageContent.OFFLINE || this == PageContent.FAILED

/**
 * A card that is tried again stays, with a ring in its button, until the try ends. It never turns into grey bars.
 *
 * @param last the last card that said why nothing is here
 */
internal fun PageContent.orStays(last: PageContent?, isTryingAgain: Boolean, canAnswer: Boolean): PageContent {
    if (this != PageContent.BARS || last == null) return this
    // Reachable again: the computer is being read, and "is offline" is no longer true.
    val isOutOfDate = last == PageContent.OFFLINE && canAnswer && !isTryingAgain
    return if (isOutOfDate) this else last
}

/** Runs what Retry does, once at a time, and remembers the card it belongs to. */
@Stable
internal class PageRetry(private val scope: CoroutineScope, private val coordinator: AntigravityCoreCoordinator) {
    /** Retry was tapped and has not ended. */
    var isRunning by mutableStateOf(false)
        private set
    private var lastCard by mutableStateOf<PageContent?>(null)

    /**
     * Without a way to the computer a read ends at once and says nothing, so [computer] is reached first.
     */
    fun run(computer: AwaitedComputer, read: suspend () -> Unit) {
        if (isRunning) return
        isRunning = true
        scope.launch {
            try {
                // A computer that failed twice isn't asked for a while. Whoever taps Retry wants it asked now.
                coordinator.connectionStore.notifyExplicitUserReconnect()
                if (!computer.canAnswer) coordinator.reconnectNow()
                read()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The store keeps why a list could not be read, and the card says it.
                coordinator.connectionStore.recordDiagnosticEvent("Retry.failed", e.message.orEmpty())
            } finally {
                isRunning = false
            }
        }
    }

    /** What the page shows for [now]. */
    @Composable
    fun shown(now: PageContent, computer: AwaitedComputer): PageContent {
        SideEffect { if (now != PageContent.BARS) lastCard = now.takeIf { it.isFailure } }
        return now.orStays(lastCard, isTryingAgain = isRunning, canAnswer = computer.canAnswer)
    }
}

/** @param key what the page shows: another conversation or project starts without a card */
@Composable
internal fun rememberPageRetry(coordinator: AntigravityCoreCoordinator, key: Any?): PageRetry {
    val scope = rememberCoroutineScope()
    return remember(coordinator, key) { PageRetry(scope, coordinator) }
}

/** Opens the Google sign-in. null: there is no way to it from here. */
internal val LocalGoogleSignIn = compositionLocalOf<(() -> Unit)?> { null }

/**
 * Why nothing is here: the computer refused, can't be reached, or gave nothing. With the one thing to do about it.
 *
 * @param content [PageContent.REFUSED], [PageContent.OFFLINE] or [PageContent.FAILED]
 * @param what "load artifacts" · "加载产物"
 * @param failure how the last read ended
 * @param failedLine why it failed, when [failure] can't say it
 * @param stillPossible what can be done without the computer
 */
@Composable
internal fun LoadFailedCard(
    content: PageContent,
    computerName: String,
    what: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    place: PocketIonStateCardPlace = PocketIonStateCardPlace.PAGE,
    isTryingAgain: Boolean = false,
    retryTestTag: String = "btn-state-action",
    failure: SheetListFailure? = null,
    failedLine: String? = null,
    stillPossible: String? = null,
) {
    val language = LocalAppLanguage.current
    val isRefused = content == PageContent.REFUSED
    val isOffline = content == PageContent.OFFLINE
    // Some stores forget why it failed as soon as the next try starts. The card stays until that one has ended.
    var lastFailure by remember { mutableStateOf(failure) }
    SideEffect { if (failure != null || !isTryingAgain) lastFailure = failure }
    val why = failure ?: lastFailure.takeIf { isTryingAgain }
    val signIn = LocalGoogleSignIn.current.takeIf { content == PageContent.FAILED && why?.isGoogleSignIn == true }
    PocketIonStateCard(
        title = when {
            isRefused -> UeWords.refusedAccess(computerName, language)
            isOffline -> UeWords.isOffline(computerName, language)
            else -> UeWords.couldnt(what, language)
        },
        subtitle = when {
            isRefused -> UeWords.signInAgain(computerName, language)
            isOffline -> stillPossible
            else -> listOfNotNull(
                failedLine ?: (why ?: SheetListFailure(SheetListFailure.Kind.NO_ANSWER)).message(computerName, language),
                stillPossible.takeUnless { why?.isGoogleSignIn == true },
            ).joinToString(language.t(" ", ""))
        },
        icon = when {
            isRefused -> Icons.Rounded.Lock
            isOffline -> Icons.Rounded.WifiOff
            else -> Icons.Rounded.WarningAmber
        },
        iconSlot = if (isOffline) PocketIonAccentSlot.NEUTRAL else PocketIonAccentSlot.CORAL,
        place = place,
        isWorking = isTryingAgain,
        actionText = if (signIn != null) UeWords.signInToGoogle(language) else UeWords.retry(language),
        actionTestTag = retryTestTag,
        onActionClick = signIn ?: onRetry,
        modifier = modifier,
    )
}

/** The free room of a page or sheet with a state card in its middle. With large text the card can be scrolled. */
@Composable
internal fun StateCardRoom(modifier: Modifier = Modifier, card: @Composable () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        card()
    }
}

/** What is on the page stays, and one line says that it could not be brought up to date. */
@Composable
internal fun LoadFailedLine(
    text: String,
    retryTestTag: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    isWorking: Boolean = false,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.slotAmber.copy(alpha = 0.10f),
        border = BorderStroke(style.metrics.dividerThickness, colors.slotAmber.copy(alpha = 0.24f)),
    ) {
        Row(
            modifier = Modifier.padding(start = spacing.s14, end = spacing.s10, top = spacing.s10, bottom = spacing.s10),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s10),
        ) {
            Icon(
                imageVector = Icons.Rounded.Warning,
                contentDescription = null,
                tint = colors.slotAmber,
                modifier = Modifier.size(style.iconSizes.badge),
            )
            Text(
                text = text,
                style = style.typography.secondary.copy(fontWeight = FontWeight.Medium),
                color = colors.slotAmberText,
                modifier = Modifier.weight(1f),
            )
            PocketIonSecondaryButton(
                text = UeWords.retry(LocalAppLanguage.current),
                onClick = onRetry,
                size = PocketIonButtonSize.SMALL_40,
                isLoading = isWorking,
                modifier = Modifier.testTag(retryTestTag),
            )
        }
    }
}
