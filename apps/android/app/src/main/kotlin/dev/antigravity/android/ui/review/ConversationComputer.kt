package dev.antigravity.android.ui.review

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.protocol.ComputerFailureWords
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** The computer the conversation runs on, for `ComputerWords`: the picked one when the conversation names none. */
internal fun conversationComputerName(summary: CascadeSummary?, activeHostName: String?): String? =
    if (summary?.isCloud == true) "Cloud" else summary?.originHostName?.takeIf { it.isNotBlank() } ?: activeHostName

/** [conversationComputerName] of [cascadeId], and only a new name draws the page again. */
@Composable
internal fun rememberConversationComputerName(coordinator: AntigravityCoreCoordinator, cascadeId: String): String? {
    fun nameIn(summaries: List<CascadeSummary>, activeHostName: String?): String? = conversationComputerName(
        summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        },
        activeHostName,
    )
    val name by remember(coordinator, cascadeId) {
        combine(coordinator.syncState, coordinator.connectionState) { sync, connection ->
            nameIn(sync.summaries, connection.activeHost?.hostname)
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator, cascadeId) {
            nameIn(coordinator.syncState.value.summaries, coordinator.connectionState.value.activeHost?.hostname)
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
): String = "${UeWords.couldnt(what, lang)} · ${ComputerFailureWords.sentence(error, computerName, lang, isCloudRelay)}"
