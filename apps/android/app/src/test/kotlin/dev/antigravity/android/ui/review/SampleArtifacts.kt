package dev.antigravity.android.ui.review

import dev.antigravity.android.ui.automations.AutomationLiveHost
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.DiffLine
import dev.antigravity.shared.model.FilePatchDiff

private const val PLAN = "file:///Users/dev/ledger-svc/brain/outbox_plan.md"

/** One plan, as the computer sends it. */
internal const val SAMPLE_ANSWER =
    """{"artifactSnapshots":[{"artifactName":"outbox_plan.md","title":"Move transfers to the outbox","artifactAbsoluteUri":"$PLAN"}]}"""

private val sampleArtifacts = listOf(
    ArtifactSnapshot(
        artifactPath = PLAN,
        title = "Move transfers to the outbox",
        summary = "Draft · needs your review",
        kind = ArtifactKind.IMPLEMENTATION_PLAN,
        content = "# Move transfers to the outbox\n\nWrite the transfer and its event in one transaction.",
    ),
    ArtifactSnapshot(
        artifactPath = "file:///Users/dev/ledger-svc/brain/walkthrough.md",
        title = "What changed and why",
        summary = "Ready · v2",
        kind = ArtifactKind.WALKTHROUGH,
        content = "# What changed\n\nRetries no longer write a transfer twice.",
    ),
)

internal val sampleDiffs: List<FilePatchDiff> = listOf("TransferLedger.kt" to 48, "OutboxWriter.kt" to 31, "OutboxWriterTest.kt" to 22).map { (name, added) ->
    FilePatchDiff(
        filePath = "/Users/dev/ledger-svc/src/$name",
        additions = added,
        deletions = 6,
        lines = listOf(
            DiffLine(id = 1, kind = DiffLine.Kind.CONTEXT, oldLineNumber = 1, newLineNumber = 1, text = "fun write(transfer: Transfer) {"),
            DiffLine(id = 2, kind = DiffLine.Kind.ADDITION, newLineNumber = 2, text = "    outbox.append(transfer.event())"),
            DiffLine(id = 3, kind = DiffLine.Kind.CONTEXT, oldLineNumber = 2, newLineNumber = 3, text = "}"),
        ),
    )
}

private const val CONVERSATION = "cas-ledger-outbox"

internal fun AutomationLiveHost.openSampleConversation() =
    coordinator.chatStore.setActiveCascade(CONVERSATION, markLoadingIfEmpty = false)

/** Reads the list the way a page does when it opens. */
internal suspend fun AutomationLiveHost.readArtifacts() =
    coordinator.reviewStore.refreshArtifacts(client = coordinator.connectionStore.activeClient(), cascadeId = CONVERSATION)

/** What the phone still knows from last time. */
internal fun AutomationLiveHost.storeSampleArtifacts() = coordinator.reviewStore.seedFixture(
    artifacts = sampleArtifacts,
    planChanges = emptyList(),
    planComments = emptyList(),
    diffs = sampleDiffs,
    selectedArtifactPath = PLAN,
)
