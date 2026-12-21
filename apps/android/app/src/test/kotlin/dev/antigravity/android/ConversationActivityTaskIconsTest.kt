package dev.antigravity.android

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Terminal
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.ui.chat.ActivityTaskLeadBadge
import dev.antigravity.android.ui.chat.activityTaskKindIcon
import dev.antigravity.android.ui.chat.activityTaskLeadBadge
import dev.antigravity.shared.model.ActivityTaskKind
import dev.antigravity.shared.model.ConversationActivityTask
import dev.antigravity.shared.model.CortexStepStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class ConversationActivityTaskIconsTest {

    @Test
    fun taskLeadBadgeMapsAllKindsAcrossWaitingRunningDoneAndErrorStates() {
        val expectedIcons = listOf(
            ActivityTaskKind.SHELL to Icons.Rounded.Terminal,
            ActivityTaskKind.SUBAGENT to Icons.Rounded.AutoAwesome,
            ActivityTaskKind.WORKFLOW to Icons.Rounded.AccountTree,
            ActivityTaskKind.BACKGROUND to Icons.Rounded.Bolt,
        )

        assertEquals(ActivityTaskKind.entries, expectedIcons.map { it.first })

        for ((kind, expectedIcon) in expectedIcons) {
            assertEquals(expectedIcon, activityTaskKindIcon(kind))

            for (waitingStatus in listOf(CortexStepStatus.WAITING, CortexStepStatus.BLOCKED)) {
                val waitingTask = ConversationActivityTask(
                    id = "wait-${kind.name}-${waitingStatus.name}",
                    kind = kind,
                    title = "Waiting task",
                    status = waitingStatus,
                )
                assertEquals(
                    ActivityTaskLeadBadge(icon = expectedIcon, slot = PocketIonAccentSlot.AMBER),
                    activityTaskLeadBadge(waitingTask),
                )
            }

            for (runningStatus in listOf(CortexStepStatus.IN_PROGRESS, CortexStepStatus.PENDING)) {
                val runningTask = ConversationActivityTask(
                    id = "run-${kind.name}-${runningStatus.name}",
                    kind = kind,
                    title = "Running task",
                    status = runningStatus,
                )
                assertEquals(
                    ActivityTaskLeadBadge(icon = expectedIcon, slot = PocketIonAccentSlot.ION_BLUE),
                    activityTaskLeadBadge(runningTask),
                )
            }

            val doneTask = ConversationActivityTask(
                id = "done-${kind.name}",
                kind = kind,
                title = "Done task",
                status = CortexStepStatus.DONE,
            )
            assertEquals(
                ActivityTaskLeadBadge(icon = Icons.Rounded.Check, slot = PocketIonAccentSlot.EMERALD),
                activityTaskLeadBadge(doneTask),
            )

            val cancelledTask = ConversationActivityTask(
                id = "cancelled-${kind.name}",
                kind = kind,
                title = "Cancelled task",
                status = CortexStepStatus.CANCELLED,
            )
            assertEquals(
                ActivityTaskLeadBadge(icon = Icons.Rounded.Check, slot = PocketIonAccentSlot.EMERALD),
                activityTaskLeadBadge(cancelledTask),
            )

            val errorTask = ConversationActivityTask(
                id = "err-${kind.name}",
                kind = kind,
                title = "Error task",
                status = CortexStepStatus.ERROR,
            )
            assertEquals(
                ActivityTaskLeadBadge(icon = Icons.Rounded.Close, slot = PocketIonAccentSlot.CORAL),
                activityTaskLeadBadge(errorTask),
            )
        }
    }
}
