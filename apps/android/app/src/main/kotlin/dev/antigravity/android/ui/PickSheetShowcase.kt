package dev.antigravity.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.ui.chat.ModelAndModeSheetScreen
import dev.antigravity.android.ui.home.BranchPages
import dev.antigravity.android.ui.home.BranchPickerSheet
import dev.antigravity.android.ui.home.GlobalSearchSheet
import dev.antigravity.android.ui.home.HomeProjectPickerSheet
import dev.antigravity.android.ui.home.ProjectChoice
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.BranchSheet
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.LiveModelCatalogResult
import dev.antigravity.shared.model.ModelUsageQuota
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RepoBranchInfo
import dev.antigravity.shared.model.RepoBranchesSnapshot
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.ThinkingEffortLevel

// Search, Branch, Project and Model over Home, with the made-up data of their boards. The iPhone has the same scenes in
// `PickSheetShowcase.swift`.

internal val AndroidShowcaseScene.isPickSheet: Boolean get() = rawValue.startsWith("UE21_")

internal fun AndroidShowcaseScene.setUpPickSheet(coordinator: AntigravityCoreCoordinator) {
    val workspace = coordinator.workspaceStore.state.value
    coordinator.workspaceStore.seedFixture(
        projects = PickSheetSamples.projects,
        automations = workspace.automations,
        availableRepos = workspace.availableRepos,
        contextCandidates = workspace.contextCandidates,
        selectedProjectId = PickSheetSamples.project.id,
    )
    coordinator.workspaceStore.seedRepoBranchesForFixture(PickSheetSamples.branches())
    coordinator.settingsStore.applyModelCatalog(PickSheetSamples.catalog)
    val sync = coordinator.syncState.value
    coordinator.conversationSyncStore.seedFixtureData(
        workspaces = sync.workspaces,
        projects = PickSheetSamples.projects,
        summaries = if (this == AndroidShowcaseScene.PICK_SEARCH_NOTHING) emptyList() else sync.summaries,
    )
}

@Composable
internal fun PickSheetShowcase(scene: AndroidShowcaseScene, coordinator: AntigravityCoreCoordinator) {
    var isOpen by rememberSaveable(scene) { mutableStateOf(scene != AndroidShowcaseScene.PICK_HOME) }
    if (!isOpen) return
    val close = { isOpen = false }
    when (scene) {
        AndroidShowcaseScene.PICK_SEARCH_NO_MATCHES, AndroidShowcaseScene.PICK_SEARCH_NOTHING ->
            SearchShowcase(coordinator, if (scene == AndroidShowcaseScene.PICK_SEARCH_NO_MATCHES) "payroll" else "", close)
        AndroidShowcaseScene.PICK_PROJECT -> HomeProjectPickerSheet(
            coordinator = coordinator,
            projects = PickSheetSamples.projects,
            choice = ProjectChoice.Project(PickSheetSamples.project.id),
            noRepositories = null,
            createScope = rememberCoroutineScope(),
            onSelectNoProject = close,
            onSelectProject = { close() },
            onDismiss = close,
        )
        AndroidShowcaseScene.PICK_MODEL -> ModelAndModeSheetScreen(coordinator, onDismiss = close)
        AndroidShowcaseScene.PICK_MODEL_LOCKED ->
            ModelAndModeSheetScreen(coordinator, onDismiss = close, initialLockedModelId = PickSheetSamples.LOCKED_MODEL)
        else -> BranchShowcase(scene, close)
    }
}

@Composable
private fun SearchShowcase(coordinator: AntigravityCoreCoordinator, typed: String, onClose: () -> Unit) {
    var query by rememberSaveable { mutableStateOf(typed) }
    GlobalSearchSheet(
        coordinator = coordinator,
        query = query,
        onQueryChange = { query = it },
        summaries = remember(coordinator) { coordinator.syncState.value.summaries },
        projects = PickSheetSamples.projects,
        onSelectConversation = { onClose() },
        onSelectProject = { onClose() },
        onDismiss = onClose,
    )
}

/** Loading, failed and offline can't be had from a made-up computer, so the sheet gets its state from here. */
@Composable
private fun BranchShowcase(scene: AndroidShowcaseScene, onClose: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    var createNewWorktree by rememberSaveable { mutableStateOf(false) }
    val query = typed.trim()
    val pages = remember(query) { BranchPages() }
    val branches = remember { PickSheetSamples.branches() }
    val isLoading = scene == AndroidShowcaseScene.PICK_BRANCH_LOADING
    val hasFailed = scene == AndroidShowcaseScene.PICK_BRANCH_FAILED
    BranchPickerSheet(
        project = PickSheetSamples.project,
        sheet = BranchSheet.of(
            project = PickSheetSamples.project,
            snapshot = branches.takeUnless { isLoading || hasFailed },
            needsNoComputer = false,
            query = query,
            shown = pages.shown,
            firstLoadEnded = !isLoading,
            isRetrying = false,
            isAskingForQuery = false,
            isOffline = scene == AndroidShowcaseScene.PICK_BRANCH_OFFLINE,
            failure = if (hasFailed) SheetListFailure(SheetListFailure.Kind.NO_ANSWER) else null,
            computer = PickSheetSamples.COMPUTER,
            language = LocalAppLanguage.current,
        ),
        typed = typed,
        onType = { typed = it },
        pages = pages,
        selectedBranch = PickSheetSamples.project.defaultBranchName,
        createNewWorktree = createNewWorktree,
        onNewWorktree = { createNewWorktree = it },
        onSelect = { onClose() },
        onRetry = {},
        onDismiss = onClose,
        fetchedAtEpochMs = branches.fetchedAtEpochMs,
    )
}

internal object PickSheetSamples {
    const val COMPUTER = "MacBook Pro" // Only a showcase link gets here. no-prod-mock-leak: allow
    const val LOCKED_MODEL = "marble-5-max"

    /** 60 letters: two lines beside its time. */
    const val LONG_BRANCH = "feat/transfers-idempotency-key-for-partial-refunds-in-ledger"

    val project = local("ledger-svc") // Only a showcase link gets here. no-prod-mock-leak: allow

    /** Eight on this computer, two of them with one name, and one in the cloud. */
    val projects = listOf(
        project,
        local("web-console"),
        local("payments-gateway"),
        local("payments-gateway", folder = "archive"),
        local("design-tokens"),
        local("release-notes"),
        local("status-page"),
        ProjectWorkspace(
            id = "docs-site",
            name = "docs-site",
            pathDisplay = "Cloud · acme/docs-site",
            workspaceUri = "cloud://acme/docs-site",
            runtime = ProjectRuntimeTarget.CLOUD,
            hostName = "Cloud",
        ),
        local("load-tests"),
    )

    private fun local(name: String, folder: String = "code") = ProjectWorkspace(
        id = if (folder == "code") name else "$folder-$name",
        name = name,
        pathDisplay = "~/$folder/$name",
        workspaceUri = "file:///Users/alex/$folder/$name",
        hostName = COMPUTER,
    )

    /** 214 of them: those of the board, and enough others for five pages. */
    fun branches(count: Int = 214): RepoBranchesSnapshot {
        val named = listOf(
            RepoBranchInfo("main", isCurrentBranch = true),
            RepoBranchInfo("feat/tenant-quota-limits", lastCommitAgeLabel = "12m"),
            RepoBranchInfo("fix/redis-timeout-retry", lastCommitAgeLabel = "2h"),
            RepoBranchInfo(
                name = "feat/rate-limiter-per-tenant",
                worktreePath = "/Users/alex/code/ledger-svc-wt",
                lastCommitAgeLabel = "5h",
            ),
            RepoBranchInfo(LONG_BRANCH, lastCommitAgeLabel = "1d"),
            RepoBranchInfo("docs/api-error-codes", lastCommitAgeLabel = "3d"),
            RepoBranchInfo("ci/release-e2e-gate", lastCommitAgeLabel = "4d"),
            RepoBranchInfo("refactor/ledger-store-interface", lastCommitAgeLabel = "6d"),
            RepoBranchInfo("fix/flaky-retry-clock", lastCommitAgeLabel = "8d"),
            RepoBranchInfo("feat/webhook-signatures", lastCommitAgeLabel = "2w"),
        )
        val others = (named.size + 1..count).map { number ->
            RepoBranchInfo("chore/cleanup-$number", lastCommitAgeLabel = "${number * 2}d")
        }
        return RepoBranchesSnapshot(
            repoUri = project.workspaceUri,
            repoName = project.name,
            branches = named.take(count) + others,
            fetchedAtEpochMs = System.currentTimeMillis(),
        )
    }

    /** Not from a computer, so the sheet says that it is the default one. */
    val catalog = LiveModelCatalogResult(
        models = listOf(
            CascadeModelConfig(
                modelId = "orchestrator-pro",
                displayName = "Orchestrator (Pro)",
                subtitle = "",
                isOrchestrator = true,
                isModelAlias = true,
                plannerModelName = "Pro",
                executorModelName = "Lite",
            ),
            model(
                "quill-4-pro",
                "Quill 4 Pro",
                "Default frontier reasoning · 512K context",
                ThinkingEffortLevel.entries,
                isNew = true,
            ),
            model("quill-4-flash", "Quill 4 Flash", "Strongest long-horizon coding and research"),
            model("quill-4-nano", "Quill 4 Nano", "High-depth architecture & multi-file debugging"),
            model("quill-4-lite", "Quill 4 Lite", "Fast, dependable coding & agentic execution"),
            model("marble-5-large", "Marble 5 Large", "Frontier reasoning for complex architecture"),
            model("marble-5-mid", "Marble 5 Mid", "Balanced coding & reasoning"),
            model("quill-3-pro", "Quill 3 Pro", "Deep reasoning for long, multi-step tasks"),
            model("quill-3-flash", "Quill 3 Flash", "Fastest responses and lightweight edits"),
            CascadeModelConfig(modelId = LOCKED_MODEL, displayName = "Marble 5 Max", subtitle = "", isDisabled = true),
        ),
        quota = ModelUsageQuota(geminiWeeklyRemaining = 0.48, geminiFiveHourRemaining = 0.72, geminiFiveHourResetLabel = "Resets in 2h"),
        defaultModelId = "quill-4-pro",
        isFromLiveServer = false,
    )

    private fun model(
        id: String,
        name: String,
        subtitle: String,
        levels: List<ThinkingEffortLevel> = ThinkingEffortLevel.entries.take(3),
        isNew: Boolean = false,
    ) = CascadeModelConfig(
        modelId = id,
        displayName = name,
        subtitle = subtitle,
        thinkingEffort = levels.last(),
        supportedEfforts = levels,
        isNewBadge = isNew,
    )
}
