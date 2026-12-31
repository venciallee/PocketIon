package dev.antigravity.android.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.wholeLines
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.SettingsState
import dev.antigravity.shared.domain.from
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.DeviceGroupingHelper
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.protocol.HostBusinessSyncState
import dev.antigravity.shared.protocol.HostSyncHealth
import kotlinx.coroutines.CancellationException

/** Asks for the list of models again, and keeps why it didn't come until the next answer. The list that is there stays. */
@Stable
internal class ModelListRefresh(private val coordinator: AntigravityCoreCoordinator) {
    var failure by mutableStateOf<SheetListFailure?>(null)
        private set

    suspend fun run(isForced: Boolean = false, userInitiated: Boolean = true) {
        if (coordinator.isVerificationMode) return
        failure = try {
            val result = coordinator.refreshModelCatalog(
                forceRefresh = isForced,
                userInitiated = userInitiated,
            )
            when {
                result == null -> nobodyAsked()
                result.isFromLiveServer -> null
                else -> result.error?.let { SheetListFailure.from(it, channel) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            SheetListFailure.from(e, channel)
        }
    }

    private val channel get() = coordinator.connectionState.value.activeHost?.channel

    private fun nobodyAsked(): SheetListFailure =
        coordinator.connectionState.value.failureWithoutClient ?: SheetListFailure(SheetListFailure.Kind.NO_ANSWER)
}

/** One line over the models: whose list it is, or why it isn't newer. */
internal data class ModelListNote(val text: String, val isBusy: Boolean = false)

/** `null` when the list is the account's own and nothing went wrong. */
internal fun modelListNote(
    connection: ConnectionState,
    health: Map<String, HostSyncHealth>,
    settings: SettingsState,
    failure: SheetListFailure?,
    language: AppLanguage,
): ModelListNote? {
    val isOwnList = settings.hasLiveModelCatalog
    if (!isOwnList && (settings.isRefreshingModels || connection.isConnecting)) {
        return ModelListNote(language.t("Syncing your account’s model list…", "正在同步当前账号的模型列表…"), isBusy = true)
    }
    if (failure != null) {
        val computer = DeviceGroupingHelper.cleanDeviceLabel(connection.activeHost?.hostname, fallback = "")
        val asksForSignIn = failure.kind == SheetListFailure.Kind.SIGN_IN && connection.isDeviceNetworkReachable
        val isOffline = connection.displaySyncState(connection.selectedHostScope, health) == HostBusinessSyncState.UNAVAILABLE
        val why = if (isOffline && !asksForSignIn && computer.isNotEmpty()) {
            UeWords.isOffline(computer, language)
        } else {
            failure.message(computer, language)
        }
        return ModelListNote("${UeWords.couldnt(language.t("refresh models", "刷新模型"), language)} · $why")
    }
    return if (isOwnList) null else ModelListNote(UeWords.defaultModels(language))
}

@Composable
internal fun ModelListNoteRow(note: ModelListNote) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.s4)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            .testTag("model-sync-status-banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s8),
    ) {
        if (note.isBusy) {
            PocketIonBrandRingSpinner(size = UeSpec.Ring.ROW.dp, tint = style.colors.slotIonBlue)
        } else {
            Icon(
                imageVector = SolidGlyphs.Info,
                contentDescription = null,
                tint = style.colors.inkMuted,
                modifier = Modifier.size(spacing.s16),
            )
        }
        Text(text = note.text, style = style.typography.bodyMedium.wholeLines(), color = style.colors.inkSecondary)
    }
}
