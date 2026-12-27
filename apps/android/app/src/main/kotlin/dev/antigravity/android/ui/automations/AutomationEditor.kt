package dev.antigravity.android.ui.automations

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonChoiceMenuItem
import dev.antigravity.android.core.ui.components.PocketIonDestructiveButton
import dev.antigravity.android.core.ui.components.PocketIonMenuDivider
import dev.antigravity.android.core.ui.components.PocketIonPageNote
import dev.antigravity.android.core.ui.components.PocketIonPageSection
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.haptics.AntigravityHaptics
import dev.antigravity.android.core.ui.haptics.ended
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationProjectChange
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.automationOn
import dev.antigravity.shared.model.scheduleText
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.ComputerFailureWords
import dev.antigravity.shared.protocol.DirectOnePlatformCodec
import dev.antigravity.shared.protocol.HostCapability
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/** `null` in [arg] means the host's own default model. */
private data class AutomationModelChoice(val arg: String?, val label: String) : java.io.Serializable

/** Why an automation was not saved, and whether signing in again is what it needs. */
private data class AutomationSaveError(val message: String, val needsSignIn: Boolean = false)

/** Everything New and Edit let you change. */
private data class AutomationDraft(
    val name: String,
    val prompt: String,
    val projectSlug: String,
    val schedule: AutomationSchedule,
    val model: AutomationModelChoice,
)

/**
 * New Automation (UE `v2-and-automation-new`): Instructions first with the cursor waiting, then Schedule, then Options.
 * Only the instructions are needed to create one.
 */
@Composable
fun AutomationNewScreen(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    onCreated: () -> Unit,
    onRequestSignIn: () -> Unit = {},
    /** Outlives the form, so closing it doesn't stop a request halfway through its steps. */
    saveScope: CoroutineScope = rememberCoroutineScope(),
    modifier: Modifier = Modifier,
) {
    val lang = LocalAppLanguage.current
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val haptics = rememberAntigravityHaptics()
    val models = rememberAutomationModels(settingsState.models, settingsState.selectedModelId)

    var name by rememberSaveable { mutableStateOf("") }
    var prompt by rememberSaveable { mutableStateOf("") }
    var projectSlug by rememberSaveable { mutableStateOf(AutomationProjectSlug.NONE) }
    val firstSchedule = remember { AutomationSchedule(AutomationCadence.DAILY) }
    var schedule by rememberSaveable { mutableStateOf(firstSchedule) }
    var pickedModel by rememberSaveable { mutableStateOf<AutomationModelChoice?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }
    var submitError by remember { mutableStateOf<AutomationSaveError?>(null) }

    val isDirty = prompt.isNotBlank() || name.isNotBlank() || projectSlug != AutomationProjectSlug.NONE ||
        schedule != firstSchedule || pickedModel != null

    val runsIn = newAutomationScope(connectionState)
    val isCloud = runsIn == AgentsHostFilterScope.AntigravityCloud
    val projects = remember(workspaceState.projects, connectionState, runsIn) {
        coordinator.projectsIn(runsIn, workspaceState.projects)
    }

    val focusRequester = remember { FocusRequester() }
    // The one field that is needed has the cursor. A frame later, so the field is already listening and draws its focus.
    LaunchedEffect(focusRequester) {
        withFrameNanos { }
        focusRequester.requestFocus()
    }

    fun submit() {
        if (isSubmitting || prompt.isBlank()) return
        isSubmitting = true
        submitError = null
        val draft = AutomationDraft(name, prompt.trim(), projectSlug, schedule, pickedModel ?: models.default)
        val askedAtMs = SystemClock.elapsedRealtime()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val error = saveScope.async(start = CoroutineStart.UNDISPATCHED) {
                createAutomation(coordinator, draft, projects, runsIn, lang)
            }.await()
            isSubmitting = false
            submitError = error
            haptics.saved(error, askedAtMs, coordinator)
            if (error == null) onCreated()
        }
    }

    Box(modifier = modifier.fillMaxSize().background(LocalPocketIonStyle.current.colors.canvasObsidian)) {
        AutomationFormSheet(
            title = UeWords.newAutomation(lang),
            submitLabel = tr("Create", "创建"),
            submitTestTag = "btn-submit-new-automation",
            canSubmit = prompt.isNotBlank(),
            isSubmitting = isSubmitting,
            isDirty = isDirty,
            onSubmit = ::submit,
            onDismiss = onDismiss,
        ) {
            submitError?.let { error ->
                val needsSignIn = error.needsSignIn || connectionState.requiresCloudSignIn
                AutomationSaveErrorBanner(error.message, onSignIn = onRequestSignIn.takeIf { needsSignIn })
            }
            AutomationInstructionsSection(
                text = prompt,
                onTextChange = { prompt = it },
                testTag = "input-new-automation-prompt",
                focusRequester = focusRequester,
            )
            AutomationScheduleSection(
                schedule = schedule,
                customLabel = "",
                zoneLabel = shortZoneLabel(schedule.zoneId, currentTimeMillis()),
                onScheduleChange = { schedule = it },
            )
            AutomationOptionsSection(
                models = models,
                selectedModel = pickedModel ?: models.default,
                onSelectModel = { pickedModel = it },
                offersModel = !isCloud,
                projects = selectableProjects(projects, projectSlug),
                projectChoices = AutomationProjectChoices.forNew(isCloud),
                projectSlug = projectSlug,
                onSelectProject = { projectSlug = it },
                name = name,
                onNameChange = { name = it },
                nameTestTag = "input-new-automation-name",
                note = automationRunNote(isCloud, runsIn.computerName()),
            )
        }
    }
}

/**
 * Edit Automation (UE `v2-and-automation-edit`): the same form as New Automation, filled in, and the way to delete it.
 * An automation can't move to another computer, so the note only says where it runs.
 */
@Composable
fun AutomationEditScreen(
    coordinator: AntigravityCoreCoordinator,
    automationId: String = "auto-nightly-audit",
    /** The computer it runs on, empty for the active one. Null: the first one with this id. */
    originInstanceUuid: String? = null,
    onDismiss: () -> Unit,
    onDeleted: () -> Unit = onDismiss,
    onRequestSignIn: () -> Unit = {},
    /** Outlives the form, so closing it doesn't stop a request halfway through its steps. */
    saveScope: CoroutineScope = rememberCoroutineScope(),
    modifier: Modifier = Modifier,
) {
    val lang = LocalAppLanguage.current
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val haptics = rememberAntigravityHaptics()
    val models = rememberAutomationModels(settingsState.models, settingsState.selectedModelId)

    // What the form was opened with: a background refresh of the list must not change it under the user's fingers.
    val original by rememberSaveable(automationId, stateSaver = AutomationItemSaver) {
        val shown = coordinator.workspaceStore.state.value.automations
        mutableStateOf(shown.automationOn(originInstanceUuid, automationId, connectionState.activeHost?.instanceId))
    }
    val isStartedByEvents = original?.isStartedByEvents == true
    val originalSchedule = remember(original) {
        original?.let(AutomationSchedule::of) ?: AutomationSchedule(AutomationCadence.DAILY)
    }

    var name by rememberSaveable(automationId) { mutableStateOf(original?.title.orEmpty()) }
    var prompt by rememberSaveable(automationId) { mutableStateOf(original?.prompt.orEmpty()) }
    var projectSlug by rememberSaveable(automationId) { mutableStateOf(original?.projectSlug.orEmpty()) }
    var schedule by rememberSaveable(automationId) { mutableStateOf(originalSchedule) }
    val originalModel by rememberSaveable(automationId) { mutableStateOf(models.savedWith(original)) }
    var pickedModel by rememberSaveable(automationId) { mutableStateOf(originalModel) }
    var isSubmitting by remember { mutableStateOf(false) }
    var submitError by remember { mutableStateOf<AutomationSaveError?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val isDirty = prompt != original?.prompt.orEmpty() || name != original?.title.orEmpty() ||
        projectSlug != original?.projectSlug.orEmpty() || schedule != originalSchedule || pickedModel != originalModel

    val runsIn = automationScope(original, connectionState)
    val projects = remember(workspaceState.projects, connectionState, runsIn) {
        coordinator.projectsIn(runsIn, workspaceState.projects)
    }

    fun submit() {
        val target = original ?: return
        if (isSubmitting || isStartedByEvents || prompt.isBlank()) return
        isSubmitting = true
        submitError = null
        val draft = AutomationDraft(name, prompt.trim(), projectSlug, schedule, pickedModel ?: models.default)
        val askedAtMs = SystemClock.elapsedRealtime()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val error = saveScope.async(start = CoroutineStart.UNDISPATCHED) {
                updateAutomation(coordinator, target, originalSchedule, draft, projects, runsIn.computerName(), lang)
            }.await()
            isSubmitting = false
            submitError = error
            haptics.saved(error, askedAtMs, coordinator)
            if (error == null) onDismiss()
        }
    }

    Box(modifier = modifier.fillMaxSize().background(LocalPocketIonStyle.current.colors.canvasObsidian)) {
        AutomationFormSheet(
            title = UeWords.editAutomation(lang),
            submitLabel = tr("Save", "保存"),
            submitTestTag = "btn-save-automation",
            canSubmit = original != null && !isStartedByEvents && prompt.isNotBlank(),
            isSubmitting = isSubmitting,
            isDirty = isDirty,
            onSubmit = ::submit,
            onDismiss = onDismiss,
            dialog = {
                if (showDeleteConfirm) {
                    DeleteAutomationConfirmDialog(
                        title = name.ifBlank { original?.title.orEmpty() },
                        onDismiss = { showDeleteConfirm = false },
                        onConfirm = {
                            showDeleteConfirm = false
                            saveScope.launch(start = CoroutineStart.UNDISPATCHED) {
                                try {
                                    coordinator.deleteAutomation(
                                        automationId = automationId,
                                        originInstanceUuid = original?.originInstanceUuid ?: originInstanceUuid,
                                    )
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Throwable) {
                                    // Rollback & error surfaced via coordinator.workspaceStore
                                }
                                coordinator.presentAutomationActionError(automationId)
                            }
                            onDeleted()
                        },
                    )
                }
            },
        ) {
            submitError?.let { error ->
                val needsSignIn = error.needsSignIn || connectionState.requiresCloudSignIn
                AutomationSaveErrorBanner(error.message, onSignIn = onRequestSignIn.takeIf { needsSignIn })
            }
            AutomationInstructionsSection(
                text = prompt,
                onTextChange = { prompt = it },
                testTag = "input-edit-automation-prompt",
                readOnly = isStartedByEvents,
            )
            if (isStartedByEvents) {
                AutomationAlwaysOnSection()
            } else {
                AutomationScheduleSection(
                    schedule = schedule,
                    customLabel = original?.scheduleText(LocalAppLanguage.current)?.takeIf { it.isNotBlank() } ?: tr("Custom", "自定义"),
                    zoneLabel = editZoneLabel(original, schedule),
                    onScheduleChange = { schedule = it },
                )
            }
            AutomationOptionsSection(
                models = models,
                selectedModel = pickedModel ?: models.default,
                onSelectModel = { pickedModel = it },
                offersModel = original?.isCloudAutomation != true && !isStartedByEvents,
                canChange = !isStartedByEvents,
                projects = selectableProjects(projects, original?.projectSlug.orEmpty()),
                projectChoices = AutomationProjectChoices.forEdit(original),
                projectSlug = projectSlug,
                onSelectProject = { projectSlug = it },
                name = name,
                onNameChange = { name = it },
                nameTestTag = "input-edit-automation-name",
                note = if (isStartedByEvents) {
                    automationStartedByEventsNote()
                } else {
                    automationRunNote(runsIn == AgentsHostFilterScope.AntigravityCloud, runsIn.computerName())
                },
            )
            PocketIonDestructiveButton(
                text = tr("Delete automation", "删除自动化"),
                size = PocketIonButtonSize.MEDIUM_56,
                onClick = { showDeleteConfirm = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("btn-delete-automation"),
            )
        }
    }
}

@Composable
private fun ColumnScope.AutomationOptionsSection(
    models: AutomationModels,
    selectedModel: AutomationModelChoice,
    onSelectModel: (AutomationModelChoice) -> Unit,
    /** The cloud picks the model itself, and an automation started by events has none to show. */
    offersModel: Boolean,
    projects: List<String>,
    projectChoices: AutomationProjectChoices,
    projectSlug: String,
    onSelectProject: (String) -> Unit,
    name: String,
    onNameChange: (String) -> Unit,
    nameTestTag: String,
    note: String,
    canChange: Boolean = true,
) {
    val none = tr("None", "无")
    val all = tr("All projects", "所有项目")
    PocketIonPageSection(title = tr("Options", "选项")) {
        PocketIonSegmentedGroup {
            if (offersModel) AutomationModelRow(models = models, selected = selectedModel, onSelect = onSelectModel)
            AutomationOptionRow(
                icon = SolidGlyphs.Folder,
                title = tr("Project", "项目"),
                value = when {
                    AutomationProjectSlug.isNone(projectSlug) -> none
                    AutomationProjectSlug.isAll(projectSlug) -> all
                    else -> projectSlug
                },
                segmentPosition = if (offersModel) PocketIonSegmentedPosition.MIDDLE else PocketIonSegmentedPosition.TOP,
                testTag = "picker-automation-project",
                canChange = canChange,
            ) { close ->
                if (projectChoices.offersNone) {
                    PocketIonChoiceMenuItem(
                        label = none,
                        selected = AutomationProjectSlug.isNone(projectSlug),
                        onClick = { close(); onSelectProject(AutomationProjectSlug.NONE) },
                        modifier = Modifier.testTag("project-option-none"),
                    )
                }
                if (projectChoices.offersAll) {
                    PocketIonChoiceMenuItem(
                        label = all,
                        selected = AutomationProjectSlug.isAll(projectSlug),
                        onClick = { close(); onSelectProject(AutomationProjectSlug.ALL) },
                        modifier = Modifier.testTag("project-option-all"),
                    )
                }
                if (projects.isNotEmpty() && (projectChoices.offersNone || projectChoices.offersAll)) PocketIonMenuDivider()
                projects.forEach { slug ->
                    PocketIonChoiceMenuItem(
                        label = slug,
                        selected = slug == projectSlug,
                        onClick = { close(); onSelectProject(slug) },
                        modifier = Modifier.testTag("project-option-$slug"),
                    )
                }
            }
            AutomationNameRow(name = name, onNameChange = onNameChange, testTag = nameTestTag, readOnly = !canChange)
        }
        PocketIonPageNote(note)
    }
}

@Composable
private fun AutomationModelRow(
    models: AutomationModels,
    selected: AutomationModelChoice,
    onSelect: (AutomationModelChoice) -> Unit,
) {
    AutomationOptionRow(
        icon = SolidGlyphs.Sparkle,
        title = tr("Model", "模型"),
        value = selected.label,
        segmentPosition = PocketIonSegmentedPosition.TOP,
        testTag = "picker-automation-model",
    ) { close ->
        PocketIonChoiceMenuItem(
            label = tr("${models.default.label} (Default)", "${models.default.label}（默认）"),
            selected = selected.arg == null,
            onClick = { close(); onSelect(models.default) },
            modifier = Modifier.testTag("model-option-default"),
        )
        PocketIonMenuDivider()
        models.choices.forEach { choice ->
            PocketIonChoiceMenuItem(
                label = choice.label,
                selected = selected.arg == choice.arg,
                onClick = { close(); onSelect(choice) },
                modifier = Modifier.testTag("model-option-${choice.arg}"),
            )
        }
    }
}

private data class AutomationModels(val default: AutomationModelChoice, val choices: List<AutomationModelChoice>, val catalog: List<CascadeModelConfig>) {
    /**
     * The model [automation] was saved with. One the phone doesn't know is kept as the host wrote it, or saving the
     * form would quietly put the automation on the default model.
     */
    fun savedWith(automation: AutomationItem?): AutomationModelChoice? {
        val saved = automation?.modelArg?.trim().orEmpty()
        if (saved.isNotEmpty()) return AutomationModelChoice(arg = saved, label = find(saved)?.displayName ?: saved)
        return find(automation?.modelLabel?.trim().orEmpty())?.let { AutomationModelChoice(it.modelId, it.displayName) }
    }

    private fun find(name: String): CascadeModelConfig? =
        if (name.isEmpty()) {
            null
        } else {
            catalog.firstOrNull { model ->
                model.containsModelId(name) ||
                    listOf(model.modelId, model.displayName, model.canonicalDisplayName).any { it.equals(name, ignoreCase = true) }
            }
        }
}

@Composable
private fun rememberAutomationModels(models: List<CascadeModelConfig>, selectedModelId: String): AutomationModels =
    remember(models, selectedModelId) {
        val catalog = models.ifEmpty { CascadeModelConfig.liveDefaultCatalog }
        val enabled = catalog.filter { !it.isDisabled }
        val default = catalog.firstOrNull { it.containsModelId(selectedModelId) } ?: enabled.firstOrNull()
        AutomationModels(
            default = AutomationModelChoice(arg = null, label = default?.displayName ?: "Gemini 4 Neon"),
            choices = enabled.map { AutomationModelChoice(it.modelId, it.displayName) },
            catalog = enabled,
        )
    }

/**
 * The projects of the place an automation runs in. Two computers can have a project of the same name, and its ID only
 * means something on its own computer.
 */
internal fun AntigravityCoreCoordinator.projectsIn(
    place: AgentsHostFilterScope?,
    projects: List<ProjectWorkspace>,
): List<ProjectWorkspace> {
    val isCloud = place == AgentsHostFilterScope.AntigravityCloud
    return projects.filter { project ->
        !project.isNoProject &&
            (project.runtime == ProjectRuntimeTarget.CLOUD) == isCloud &&
            (place == null || projectMatchesHostScope(project, place))
    }
}

/** The names to pick from, and the project the automation already has even when the list doesn't know it. */
internal fun selectableProjects(projects: List<ProjectWorkspace>, selected: String): List<String> {
    val known = projects
        .map { it.name }
        .filter { it.isNotBlank() }
        .distinct()
    val isListed = AutomationProjectSlug.isNone(selected) || AutomationProjectSlug.isAll(selected) || selected in known
    return if (isListed) known else listOf(selected) + known
}

private fun ConnectionState.selectedLocalHost(): AgentsHostFilterScope.LocalHost? =
    (selectedHostScope as? AgentsHostFilterScope.LocalHost)?.takeIf { it.id.isNotBlank() }

private fun ConnectionState.activeLocalHost(): AgentsHostFilterScope.LocalHost? =
    activeHost?.let { AgentsHostFilterScope.LocalHost(id = it.instanceId, name = it.hostname) }

/** Where a new automation will run: the picked computer, the connected one, or the cloud when no computer is there. */
private fun newAutomationScope(state: ConnectionState): AgentsHostFilterScope? =
    state.selectedLocalHost()
        ?: if (state.isCloudOnlyOnline) AgentsHostFilterScope.AntigravityCloud else state.activeLocalHost()

/** Where [automation] runs: the cloud or its own computer, `null` when no computer is known. */
private fun automationScope(automation: AutomationItem?, state: ConnectionState): AgentsHostFilterScope? {
    if (automation?.isCloudAutomation == true) return AgentsHostFilterScope.AntigravityCloud
    val origin = automation?.originInstanceUuid?.trim().orEmpty()
    if (origin.isEmpty()) return state.activeLocalHost()
    val name = state.availableRelayInstances.firstOrNull { it.uuid == origin }?.name?.takeIf { it.isNotBlank() }
        ?: state.knownHosts.firstOrNull { it.instanceId == origin }?.hostname?.takeIf { it.isNotBlank() }
        ?: state.activeHost?.hostname
    return AgentsHostFilterScope.LocalHost(id = origin, name = name.orEmpty())
}

/** The name of the place [automation] runs in, `null` when it isn't known. */
internal fun automationComputerName(automation: AutomationItem, state: ConnectionState): String? =
    automationScope(automation, state).computerName()

/** The name of that computer, `null` when it isn't known. */
private fun AgentsHostFilterScope?.computerName(): String? = when (this) {
    AgentsHostFilterScope.AntigravityCloud -> "Cloud"
    is AgentsHostFilterScope.LocalHost -> name
    AgentsHostFilterScope.AllHosts, null -> null
}

private val AutomationItemSaver = Saver<AutomationItem?, String>(
    save = { item -> item?.let { Json.encodeToString(AutomationItem.serializer(), it) } },
    restore = { Json.decodeFromString(AutomationItem.serializer(), it) },
)

private fun editZoneLabel(original: AutomationItem?, schedule: AutomationSchedule): String {
    val hostLabel = original?.timezoneLabel?.takeIf { original.cronExpression.isBlank() && it.startsWith("GMT") }
    return hostLabel?.removeSuffix(":00") ?: shortZoneLabel(schedule.zoneId, currentTimeMillis())
}

private fun AntigravityHaptics.saved(error: AutomationSaveError?, askedAtMs: Long, coordinator: AntigravityCoreCoordinator) {
    if (error == null || coordinator.isComputerThere) {
        ended(hasWorked = error == null, waitedMs = SystemClock.elapsedRealtime() - askedAtMs)
    }
}

/** Returns what to tell the user when it failed, `null` when the automation exists. */
private suspend fun createAutomation(
    coordinator: AntigravityCoreCoordinator,
    draft: AutomationDraft,
    projects: List<ProjectWorkspace>,
    runsIn: AgentsHostFilterScope?,
    lang: AppLanguage,
): AutomationSaveError? {
    val title = effectiveAutomationName(draft.name, draft.prompt)
    val cron = draft.schedule.toCron().orEmpty()
    if (coordinator.isVerificationMode) {
        val created = coordinator.workspaceStore.createAutomationFromPrompt(client = null, prompt = draft.prompt, projectSlug = draft.projectSlug)
        if (created != null) writeAutomation(coordinator, created, draft, cron)
        return null
    }
    return try {
        val created = coordinator.createAutomationRemote(
            displayName = title,
            prompt = draft.prompt,
            cronExpression = cron,
            projectSlug = draft.projectSlug,
            projectId = localProjectId(projects, draft.projectSlug),
            allProjects = AutomationProjectSlug.isAll(draft.projectSlug),
            modelArg = draft.model.arg,
            instanceUuidOverride = if (runsIn == AgentsHostFilterScope.AntigravityCloud) {
                DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID
            } else {
                coordinator.connectionState.value.selectedLocalHost()?.id
            },
        )
        if (created == null) notConnectedError(runsIn.computerName(), lang) else null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        automationSaveError(coordinator, e, lang.t("create the automation", "创建自动化"), runsIn.computerName(), lang)
    }
}

private fun notConnectedError(computerName: String?, lang: AppLanguage) = AutomationSaveError(
    ComputerWords.fill(
        lang.t("Not connected to {name}. Reconnect, then retry.", "未连接到 {name}。请重新连接后重试。"),
        computerName,
        lang,
    ),
)

private suspend fun automationSaveError(
    coordinator: AntigravityCoreCoordinator,
    error: Throwable,
    whatFailed: String,
    computerName: String?,
    lang: AppLanguage,
): AutomationSaveError {
    val isRelay = coordinator.connectionState.value.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
    if (isRelay && error is AntigravityRpcError.Unauthorized) {
        return AutomationSaveError(
            message = lang.t("Your Google sign-in has expired. Sign in again to save.", "Google 登录已过期。请重新登录后再保存。"),
            needsSignIn = true,
        )
    }
    val unsupported = if (ProtocolCompatibilityEngine.isMethodUnimplementedError(error)) {
        coordinator.connectionStore.activeClient()?.capabilityProfile()
            ?.userFacingUnsupportedMessage(HostCapability.SIDECAR_AUTOMATIONS, lang, computerName)
    } else {
        null
    }
    return AutomationSaveError(
        unsupported ?: ComputerFailureWords.couldnt(whatFailed, error, computerName, lang, isCloudRelay = isRelay),
    )
}

/**
 * Returns what to tell the user when it failed, `null` when it is saved. The host is asked first and the list follows,
 * so a failed save leaves the list as it was and keeps its kind: an expired sign-in is not just another message.
 */
private suspend fun updateAutomation(
    coordinator: AntigravityCoreCoordinator,
    original: AutomationItem,
    originalSchedule: AutomationSchedule,
    draft: AutomationDraft,
    projects: List<ProjectWorkspace>,
    computerName: String?,
    lang: AppLanguage,
): AutomationSaveError? {
    val keepsCron = original.cronExpression.isNotBlank() && draft.schedule == originalSchedule
    val cron = if (keepsCron) original.cronExpression else draft.schedule.toCron() ?: original.cronExpression
    if (!coordinator.isVerificationMode) {
        val client = coordinator.connectionStore.activeClient() ?: return notConnectedError(computerName, lang)
        try {
            client.updateAutomation(
                automationId = original.id,
                displayName = effectiveAutomationName(draft.name, draft.prompt),
                prompt = draft.prompt,
                cronExpression = cron,
                projectSlug = draft.projectSlug,
                paused = coordinator.currentSection(original) == AutomationSectionKind.PAUSED,
                modelArg = draft.model.arg,
                instanceUuidOverride = original.originInstanceUuid,
                newProject = projectChange(original, draft.projectSlug, projects),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val whatFailed = lang.t("save the automation", "保存自动化")
            return automationSaveError(coordinator, e, whatFailed, computerName, lang)
        }
    }
    writeAutomation(coordinator, original, draft, cron)
    return null
}

/** It may have been paused or resumed on the computer since the form was opened; saving must not undo that. */
private fun AntigravityCoreCoordinator.currentSection(automation: AutomationItem): AutomationSectionKind =
    workspaceStore.state.value.automations.automationOn(automation.originInstanceUuid.orEmpty(), automation.id)?.section
        ?: automation.section

private fun localProjectId(projects: List<ProjectWorkspace>, slug: String): String? =
    projects.firstOrNull { it.name == slug }?.localProjectId

/** `null` when the project stays the same. A cloud automation sends its project with the rest of the form. */
internal fun projectChange(
    original: AutomationItem,
    slug: String,
    projects: List<ProjectWorkspace>,
): AutomationProjectChange? {
    if (original.isCloudAutomation || slug == original.projectSlug || AutomationProjectSlug.isNone(slug)) return null
    return if (AutomationProjectSlug.isAll(slug)) {
        AutomationProjectChange(allProjects = true)
    } else {
        AutomationProjectChange(projectId = localProjectId(projects, slug))
    }
}

/** Shows [draft] in the list on this phone. */
private suspend fun writeAutomation(
    coordinator: AntigravityCoreCoordinator,
    target: AutomationItem,
    draft: AutomationDraft,
    cron: String,
) {
    coordinator.workspaceStore.updateAutomation(
        client = null,
        automationId = target.id,
        title = effectiveAutomationName(draft.name, draft.prompt),
        prompt = draft.prompt,
        projectSlug = draft.projectSlug,
        section = coordinator.currentSection(target),
        repeatsLabel = draft.schedule.cadence?.wire ?: target.repeatsLabel,
        // A schedule the form has no words for is described by `repeatsLabel` alone.
        timeLabel = if (draft.schedule.cadence == null) "" else draft.schedule.timeLabel,
        modelLabel = draft.model.label,
        modelArg = draft.model.arg,
        cronExpression = cron,
        originInstanceUuid = target.originInstanceUuid.orEmpty(),
    )
}
