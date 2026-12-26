package dev.antigravity.android.ui.chat

import dev.antigravity.shared.domain.SettingsState
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.ThinkingEffortLevel

/** The computer's models as the sheet shows them: which one is chosen, and where the others stand. */
internal data class ModelChoices(
    val selectedModelId: String,
    val effort: ThinkingEffortLevel,
    val orchestrators: List<CascadeModelConfig>,
    val isOrchestratorOn: Boolean,
    val primary: List<CascadeModelConfig>,
    /** Behind "More models". */
    val more: List<CascadeModelConfig>,
    /** Not with this account. */
    val locked: List<CascadeModelConfig>,
) {
    /** The one the switch turns on. */
    val orchestrator: CascadeModelConfig?
        get() = orchestrators.firstOrNull { it.containsModelId(selectedModelId) } ?: orchestrators.firstOrNull()

    private fun chosenOf(models: List<CascadeModelConfig>): CascadeModelConfig? =
        models.takeUnless { isOrchestratorOn }?.firstOrNull { it.containsModelId(selectedModelId) }

    val chosen: CascadeModelConfig? get() = chosenOf(primary) ?: chosenOf(more)
    val chosenAmongMoreId: String? get() = more.firstOrNull { it.containsModelId(selectedModelId) }?.modelId
    val otherPrimary: List<CascadeModelConfig> get() = primary.filterNot { it.modelId == chosenOf(primary)?.modelId }
    val otherMore: List<CascadeModelConfig> get() = more.filterNot { it.modelId == chosenOf(more)?.modelId }

    companion object {
        fun of(settings: SettingsState, cascadeId: String?): ModelChoices {
            val catalog = settings.models.ifEmpty { CascadeModelConfig.liveDefaultCatalog }
            val orchestrators = catalog.filter { it.isOrchestrator && !it.isDisabled }
            val (primary, more) = CascadeModelConfig.partitionPrimaryAndExtraModels(catalog)
            return ModelChoices(
                selectedModelId = settings.effectiveModelIdFor(cascadeId),
                effort = settings.effectiveEffortFor(cascadeId),
                orchestrators = orchestrators,
                isOrchestratorOn = orchestrators.isNotEmpty() && settings.isEffortLockedForOrchestrator(cascadeId),
                primary = primary,
                more = more,
                locked = CascadeModelConfig.disabledModels(catalog),
            )
        }
    }
}
