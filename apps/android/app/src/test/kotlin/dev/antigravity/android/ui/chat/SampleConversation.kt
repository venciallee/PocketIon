package dev.antigravity.android.ui.chat

import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.BackgroundTaskItem
import dev.antigravity.shared.model.ConversationOverviewSnapshot
import dev.antigravity.shared.model.ConversationPlace
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.SwarmBoardPayload
import dev.antigravity.shared.model.SwarmMemberItem

/** Longer than a phone is wide, at any text size. */
internal const val LONG_BRANCH = "feature/payments-ledger-rate-limiter-with-token-bucket-retry"
internal const val LONG_PATH = "/Users/dev/projects/payments/services/ledger-svc"

internal val sampleTasks = listOf(
    BackgroundTaskItem("deploy", "Deploy to staging", "make deploy", CortexStepStatus.WAITING),
    BackgroundTaskItem("race", "Race test", "go test -race ./...", CortexStepStatus.IN_PROGRESS, elapsedLabel = "2m 41s"),
    BackgroundTaskItem("lint", "Lint", "make lint", CortexStepStatus.DONE),
    BackgroundTaskItem("bench", "Benchmark", "make bench", CortexStepStatus.ERROR),
)

internal fun AntigravityCoreCoordinator.seedSampleTasks() =
    orchestrationStore.seedFixture(overview = ConversationOverviewSnapshot(backgroundTasks = sampleTasks))

internal fun AntigravityCoreCoordinator.seedSampleSwarm() = orchestrationStore.seedFixture(
    overview = ConversationOverviewSnapshot(),
    swarmBoard = SwarmBoardPayload(
        swarmId = chatState.value.activeCascadeId,
        title = "Ledger Swarm",
        members = listOf(SwarmMemberItem(name = "Lead", role = "Architect", status = CortexStepStatus.DONE)),
    ),
)

internal fun sampleLocation(
    state: ConversationPlace.State = ConversationPlace.State.ONLINE,
    computerId: String? = null,
    path: String = LONG_PATH,
) = ChatLocation(
    computer = "MacBook Pro",
    computerId = computerId,
    state = state,
    isCloud = false,
    project = "ledger-svc",
    path = path,
    branch = LONG_BRANCH,
)

internal val sampleCommand = ApprovalCommandDetailPreview(
    title = "Race test",
    detail = "go test -race ./...",
    output = "ok  ledger 4.2s\nok  outbox 1.1s",
    exitCode = 0,
)
