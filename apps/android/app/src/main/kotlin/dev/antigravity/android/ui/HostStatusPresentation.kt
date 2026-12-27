package dev.antigravity.android.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonHostMark
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.HostShown
import dev.antigravity.shared.domain.HostStatusReason
import dev.antigravity.shared.domain.HostStatusShown
import dev.antigravity.shared.domain.hostStatusInput
import dev.antigravity.shared.domain.statusKey
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.UeWords

/**
 * What is shown of a computer: the same in the capsule, its menu, the sidebar, Settings and the draft page.
 * Whatever decides something asks `ConnectionState.displaySyncState`.
 */
@Composable
internal fun rememberShownHostStatus(coordinator: AntigravityCoreCoordinator): (AgentsHostFilterScope) -> HostStatusShown {
    val statuses = coordinator.hostStatuses.collectAsStateWithLifecycle()
    val connection = coordinator.connectionState.collectAsStateWithLifecycle()
    val health = coordinator.hostSyncHealthFlow.collectAsStateWithLifecycle()
    return remember(coordinator, statuses, connection, health) {
        { scope ->
            if (coordinator.isVerificationMode) {
                HostStatusShown(HostShown.ONLINE)
            } else {
                statuses.value[scope.statusKey] ?: connection.value.hostStatusInput(scope, health.value).shownAtOnce()
            }
        }
    }
}

/** The computer is lost or tried again, but not for long enough to show it. Whatever explains that waits as well. */
@Composable
internal fun rememberIsHostLossTooShortToShow(coordinator: AntigravityCoreCoordinator): (AgentsHostFilterScope) -> Boolean {
    val shown = rememberShownHostStatus(coordinator)
    val connection = coordinator.connectionState.collectAsStateWithLifecycle()
    val health = coordinator.hostSyncHealthFlow.collectAsStateWithLifecycle()
    return remember(coordinator, shown, connection, health) {
        { scope ->
            val known = connection.value.hostStatusInput(scope, health.value, coordinator.isVerificationMode)
            shown(scope).isLossTooShortToShow(known)
        }
    }
}

/** How a computer is, in one word: read aloud, and in lists that always say it. */
internal fun HostStatusShown.hostStatusText(lang: AppLanguage): String = when (state) {
    HostShown.ONLINE -> UeWords.online(lang)
    HostShown.CATCHING_UP, HostShown.SYNCING -> UeWords.syncing(lang)
    HostShown.DELAYED -> UeWords.delayed(lang)
    HostShown.TRYING -> if (reason == HostStatusReason.RECONNECTING) UeWords.reconnecting(lang) else UeWords.connecting(lang)
    HostShown.OFFLINE -> UeWords.offline(lang)
}

/** For places that only speak up when something isn't as usual. Null while a word would come too early. */
internal fun HostStatusShown.hostStatusWord(lang: AppLanguage): String? =
    if (state == HostShown.ONLINE || state == HostShown.CATCHING_UP) null else hostStatusText(lang)

/** What TalkBack says about the selected computer. */
internal fun HostStatusShown.selectedHostStatusText(lang: AppLanguage): String = when (reason) {
    HostStatusReason.NO_NETWORK -> UeWords.noNetwork(lang)
    HostStatusReason.SIGN_IN -> UeWords.signInNeeded(lang)
    HostStatusReason.NONE, HostStatusReason.RECONNECTING -> hostStatusText(lang)
}

/** The word next to the name in the capsule. The ring says enough, and "No Network" takes the place of the name. */
internal fun HostStatusShown.hostPillWord(lang: AppLanguage): String? =
    if (state == HostShown.TRYING || reason == HostStatusReason.NO_NETWORK) null else hostStatusWord(lang)?.let { selectedHostStatusText(lang) }

/** The words the capsule goes to and from by itself. */
internal fun steadyHostPillWords(lang: AppLanguage): List<String> = listOf(UeWords.syncing(lang), UeWords.delayed(lang))

internal val HostStatusShown.hostPillMark: PocketIonHostMark
    get() = when (state) {
        HostShown.TRYING -> PocketIonHostMark.RING
        HostShown.CATCHING_UP, HostShown.SYNCING -> PocketIonHostMark.HALO
        HostShown.ONLINE, HostShown.DELAYED, HostShown.OFFLINE -> PocketIonHostMark.DOT
    }

internal fun HostStatusShown.hostStatusSlot(cloud: Boolean = false): PocketIonAccentSlot = when {
    state == HostShown.OFFLINE -> PocketIonAccentSlot.CORAL
    state == HostShown.DELAYED || reason == HostStatusReason.RECONNECTING -> PocketIonAccentSlot.AMBER
    cloud -> PocketIonAccentSlot.ION_BLUE
    else -> PocketIonAccentSlot.EMERALD
}

/** Battery Saver: whatever only looks nice stands still. */
@Composable
internal fun rememberIsSavingPower(): State<Boolean> {
    val context = LocalContext.current.applicationContext
    val power = remember(context) { context.getSystemService(PowerManager::class.java) }
    val isSaving = remember(power) { mutableStateOf(power?.isPowerSaveMode == true) }
    DisposableEffect(context, power) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                isSaving.value = power?.isPowerSaveMode == true
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        isSaving.value = power?.isPowerSaveMode == true
        onDispose { context.unregisterReceiver(receiver) }
    }
    return isSaving
}
