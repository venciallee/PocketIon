package dev.antigravity.android.ui.review

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.conversationComputerName
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.protocol.ComputerFailureWords
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** The computer [cascadeId] runs on, for `ComputerWords`. Only a new name draws the page again. */
@Composable
internal fun rememberConversationComputerName(coordinator: AntigravityCoreCoordinator, cascadeId: String): String {
    val lang = LocalAppLanguage.current
    fun nameIn(summaries: List<CascadeSummary>, connection: ConnectionState): String {
        val summary = summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        return connection.conversationComputerName(
            isInCloud = coordinator.isSummaryCloudRuntime(cascadeId, summary),
            originInstanceUuid = summary?.originInstanceUuid,
            originHostName = summary?.originHostName,
            language = lang,
        )
    }
    val name by remember(coordinator, cascadeId, lang) {
        combine(coordinator.syncState, coordinator.connectionState) { sync, connection ->
            nameIn(sync.summaries, connection)
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator, cascadeId, lang) {
            nameIn(coordinator.syncState.value.summaries, coordinator.connectionState.value)
        },
    )
    return name
}

/** "Couldn’t …" and why, never with a code. */
internal fun couldntBecause(
    what: String,
    error: Throwable,
    computerName: String?,
    isCloudRelay: Boolean,
    lang: AppLanguage,
): String = if (ProtocolCompatibilityEngine.isMethodUnimplementedError(error)) {
    val needsNewer = lang.t("{name} needs a newer Antigravity for this.", "{name} 需要更新版本的 Antigravity。")
    "${UeWords.couldnt(what, lang)} · ${ComputerWords.fill(needsNewer, computerName, lang)}"
} else {
    ComputerFailureWords.couldnt(what, error, computerName, lang, isCloudRelay)
}
