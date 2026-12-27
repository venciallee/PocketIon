package dev.antigravity.android.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.home.HomeSelectorPillRow
import dev.antigravity.android.ui.hostStatusSlot
import dev.antigravity.android.ui.hostStatusText
import dev.antigravity.shared.domain.HostShown
import dev.antigravity.shared.domain.HostStatusShown
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords

/** Where a message that wasn't sent yet goes: the two pills of Home. With one computer there is nothing to pick. */
@Composable
internal fun DraftTargetSelectorBar(
    draft: PendingDraftConversation,
    selectableProjects: List<ProjectWorkspace>,
    pairedLocalHosts: List<RemoteHostInstance>,
    hostName: String,
    pickedHostStatus: HostStatusShown,
    hostStatus: (RemoteHostInstance) -> HostStatusShown,
    onSelectProject: (String) -> Unit,
    onSelectHost: (RemoteHostInstance) -> Unit,
    modifier: Modifier = Modifier,
) {
    HomeSelectorPillRow(modifier = modifier, spacing = UeSpec.NewPage.PILLS.dp) {
        DraftProjectPill(draft, selectableProjects, onSelectProject)
        if (pairedLocalHosts.size > 1) {
            DraftComputerPill(
                name = hostName,
                status = pickedHostStatus,
                isCloud = draft.isCloud,
                computers = pairedLocalHosts,
                isPicked = { host ->
                    !draft.isCloud && (
                        draft.originInstanceUuid == host.instanceId ||
                            (draft.originInstanceUuid.isNullOrBlank() && host.hostname == hostName)
                        )
                },
                hostStatus = hostStatus,
                onSelect = onSelectHost,
            )
        }
    }
}

@Composable
private fun DraftProjectPill(
    draft: PendingDraftConversation,
    projects: List<ProjectWorkspace>,
    onSelect: (String) -> Unit,
) {
    val colors = LocalPocketIonStyle.current.colors
    val haptics = rememberAntigravityHaptics()
    val hasProject = !AntigravityCloudDetector.isNoProjectSlug(draft.projectId)
    val language = LocalAppLanguage.current
    val noProject = UeWords.noProject(language)
    val title = if (hasProject) AntigravityCloudDetector.stripProjectScopePrefix(draft.projectName) else noProject
    var isOpen by remember { mutableStateOf(false) }
    Box {
        ComposerTargetPill(
            title = title,
            onClick = { isOpen = true },
            modifier = Modifier
                .testTag("draft-project-selector")
                .semantics {
                    contentDescription = UeWords.targetProject(title, language)
                    onClick(label = UeWords.pickAnotherProject(language), action = null)
                },
        ) {
            ComposerProjectMark(hasProject = hasProject, isCloud = draft.isCloud)
        }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }, containerColor = colors.surfaceMenu) {
            DropdownMenuItem(
                text = { Text(noProject, color = colors.inkReading) },
                trailingIcon = { if (!hasProject) PickedMark() },
                onClick = {
                    if (hasProject) haptics.changed()
                    isOpen = false
                    onSelect(AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME)
                },
            )
            if (projects.isNotEmpty()) HorizontalDivider(color = colors.subtleDivider)
            projects.forEach { project ->
                val isPicked = hasProject && (draft.projectId == project.id || draft.projectName == project.name)
                DropdownMenuItem(
                    text = { Text(project.name, color = colors.inkReading) },
                    trailingIcon = { if (isPicked) PickedMark() },
                    onClick = {
                        if (!isPicked) haptics.changed()
                        isOpen = false
                        onSelect(project.id)
                    },
                )
            }
        }
    }
}

@Composable
private fun DraftComputerPill(
    name: String,
    status: HostStatusShown,
    isCloud: Boolean,
    computers: List<RemoteHostInstance>,
    isPicked: (RemoteHostInstance) -> Boolean,
    hostStatus: (RemoteHostInstance) -> HostStatusShown,
    onSelect: (RemoteHostInstance) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val haptics = rememberAntigravityHaptics()
    val language = LocalAppLanguage.current
    var isOpen by remember { mutableStateOf(false) }
    Box {
        ComposerTargetPill(
            title = name,
            onClick = { isOpen = true },
            modifier = Modifier
                .testTag("draft-host-selector")
                .semantics {
                    contentDescription = UeWords.targetComputer(name, language)
                    stateDescription = status.hostStatusText(language)
                    onClick(label = UeWords.pickAnotherComputer(language), action = null)
                },
        ) {
            Box(
                modifier = Modifier
                    .size(UeSpec.Computer.DOT.dp)
                    .background(status.hostStatusSlot(cloud = isCloud).fillColor(colors), CircleShape),
            )
        }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }, containerColor = colors.surfaceMenu) {
            computers.forEach { host ->
                val shown = hostStatus(host)
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(host.hostname, color = colors.inkReading, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = shown.hostStatusText(language),
                                style = style.typography.labelSmall,
                                color = shown.hostStatusSlot().fillColor(colors),
                            )
                        }
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = SolidGlyphs.Laptop,
                            contentDescription = null,
                            tint = if (shown.state != HostShown.OFFLINE) colors.inkSecondary else colors.inkMuted,
                        )
                    },
                    trailingIcon = { if (isPicked(host)) PickedMark() },
                    onClick = {
                        if (!isPicked(host)) haptics.changed()
                        isOpen = false
                        onSelect(host)
                    },
                    modifier = Modifier.testTag("draft-host-option-${host.instanceId}"),
                )
            }
        }
    }
}

@Composable
private fun PickedMark() {
    Icon(Icons.Rounded.Check, contentDescription = tr("Selected", "已选中"), tint = LocalPocketIonStyle.current.colors.accentPeriwinkle)
}
