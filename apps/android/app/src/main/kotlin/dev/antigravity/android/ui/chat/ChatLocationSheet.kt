package dev.antigravity.android.ui.chat

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.spokenAs
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.core.ui.theme.wholeLines
import dev.antigravity.android.ui.time.LocalPageClock
import dev.antigravity.android.ui.time.LocalPageNow
import dev.antigravity.android.ui.time.ProvidePageNow
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.model.ApprovalDisplayFormatter
import dev.antigravity.shared.model.ConversationPlace
import dev.antigravity.shared.model.UeTime
import dev.antigravity.shared.model.UeWords

/** What one conversation runs on. */
internal data class ChatLocation(
    val computer: String,
    /** The computer's own id, for the time it was last seen. */
    val computerId: String?,
    val state: ConversationPlace.State,
    val isCloud: Boolean,
    val project: String,
    /** What a tap copies. The row shows it with the home folder shortened to `~`. */
    val path: String,
    val branch: String,
)

/**
 * Where this conversation runs (`v2-and-chat-location`): the computer, the project's folder and the branch. The folder and
 * the branch show in full; a tap copies them, and the row says so.
 */
@Composable
internal fun ChatLocationSheet(
    coordinator: AntigravityCoreCoordinator,
    location: ChatLocation,
    onReconnect: () -> Unit,
    onDismiss: () -> Unit,
) {
    val copied = rememberCopiedMark()
    val path = tr("Path", "路径")
    val branch = tr("Branch", "分支")
    ProvidePageNow(clock = LocalPageClock.current) {
        PocketIonModalSheet(
            kind = SheetKind.Short,
            header = SheetHeader.Title(tr("Where it runs", "运行位置")),
            onDismiss = onDismiss,
            modifier = Modifier.testTag("chat-host-info-popover"),
        ) {
            section {
                item(key = "computer") { ComputerRow(coordinator, location) }
                if (location.path.isNotBlank()) {
                    item(key = PATH) {
                        CopyRow(
                            key = PATH,
                            valueTag = "chat-host-popover-path",
                            icon = SolidGlyphs.Folder,
                            title = location.project.ifBlank { path },
                            what = path,
                            value = location.path,
                            shown = ApprovalDisplayFormatter.abbreviateHomePath(location.path),
                            action = tr("Copy path", "复制路径"),
                            copied = copied,
                        )
                    }
                } else if (location.project.isNotBlank()) {
                    item(key = "project") {
                        PocketIonListRow(title = location.project, leadingContent = { LocationIcon(SolidGlyphs.Folder) })
                    }
                }
                if (location.branch.isNotBlank()) {
                    item(key = BRANCH) {
                        CopyRow(
                            key = BRANCH,
                            valueTag = "chat-host-popover-branch",
                            icon = ChatGlyphs.Branch,
                            title = branch,
                            what = branch,
                            value = location.branch,
                            shown = location.branch,
                            action = tr("Copy branch", "复制分支"),
                            copied = copied,
                        )
                    }
                }
                if (location.state != ConversationPlace.State.ONLINE) {
                    item(key = "reconnect") {
                        PocketIonListRow(
                            title = UeWords.reconnect(LocalAppLanguage.current),
                            onClick = onReconnect,
                            leadingContent = { LocationIcon(LineGlyphs.Refresh) },
                            modifier = Modifier.testTag("btn-host-popover-reconnect"),
                        )
                    }
                }
            }
        }
    }
}

private const val PATH = "path"
private const val BRANCH = "branch"

@Composable
private fun ComputerRow(coordinator: AntigravityCoreCoordinator, location: ChatLocation) {
    val language = LocalAppLanguage.current
    val colors = LocalPocketIonStyle.current.colors
    val now = LocalPageNow.current
    val connection by coordinator.connectionState.collectAsStateWithLifecycle()
    val sync by coordinator.syncState.collectAsStateWithLifecycle()
    val place = ConversationPlace(
        state = location.state,
        isCloud = location.isCloud,
        lastSeenAtEpochMs = if (location.isCloud) {
            null
        } else {
            connection.lastSeenAt(location.computerId, location.computer, sync.confirmedSyncedAtByHostKey, now.nowMs)
        },
    )
    val dot = when (place.state) {
        ConversationPlace.State.ONLINE -> if (place.isCloud) PocketIonAccentSlot.ION_BLUE else PocketIonAccentSlot.EMERALD
        ConversationPlace.State.RECONNECTING -> PocketIonAccentSlot.AMBER
        ConversationPlace.State.OFFLINE -> PocketIonAccentSlot.CORAL
    }
    PocketIonListRow(
        title = location.computer.ifBlank { UeWords.thisComputer(language) },
        titleLines = Int.MAX_VALUE,
        subtitle = place.statusText(now.nowMs, now.utcOffsetSeconds, language),
        subtitleSpoken = place.statusText(now.nowMs, now.utcOffsetSeconds, language, UeTime.Style.VOICE),
        subtitleDot = dot.fillColor(colors),
        leadingContent = { LocationIcon(if (place.isCloud) SolidGlyphs.Cloud else SolidGlyphs.Laptop) },
        modifier = Modifier
            .testTag("chat-host-popover-hostname")
            .semantics(mergeDescendants = true) {},
    )
}

/**
 * When this computer could last be reached: what the relay heard and what it answered itself. A name counts only when it is
 * the only one of its kind, so that no computer ever gets the time of another.
 */
internal fun ConnectionState.lastSeenAt(
    computerId: String?,
    computerName: String,
    syncedAtByHostKey: Map<String, Long>,
    nowMs: Long,
): Long? {
    val id = computerId?.trim().orEmpty()
    val heard = availableRelayInstances.firstOrNull { id.isNotEmpty() && it.uuid == id }
        ?: availableRelayInstances.singleOrNull { id.isEmpty() && it.name.equals(computerName, ignoreCase = true) }
    val answered = id.ifEmpty { heard?.uuid.orEmpty() }.takeIf { it.isNotEmpty() }?.let { syncedAtByHostKey["host:$it"] }
    return ConversationPlace.lastSeen(nowMs, heard?.updatedAtEpochMs, answered)
}

/** @param value what is copied and read aloud. [shown] may be shorter, and breaks where a path or a branch may break. */
@Composable
private fun CopyRow(
    key: String,
    valueTag: String,
    icon: ImageVector,
    title: String,
    what: String,
    value: String,
    shown: String,
    action: String,
    copied: CopiedMark,
) {
    val style = LocalPocketIonStyle.current
    val language = LocalAppLanguage.current
    val isCopied = copied.key == key
    val breakable = ConversationPlace.breakable(shown)
    PocketIonListRow(
        title = if (isCopied) UeWords.copied(what, language) else title,
        titleLines = Int.MAX_VALUE,
        subtitleContent = {
            Text(
                text = breakable,
                style = style.typography.mono14.wholeLines(),
                color = style.colors.inkSecondary,
                modifier = Modifier.testTag(valueTag).spokenAs(breakable, value),
            )
        },
        onClick = { copied.copy(key, value) },
        leadingContent = { LocationIcon(icon) },
        trailingContent = {
            Icon(
                imageVector = if (isCopied) LineGlyphs.Tick else LineGlyphs.Copy,
                contentDescription = null,
                tint = style.colors.inkSecondary,
                modifier = Modifier.size(style.iconSizes.toolbar),
            )
        },
        modifier = Modifier
            .testTag("btn-host-popover-copy-$key")
            .semantics {
                onClick(label = action, action = null)
                if (isCopied) liveRegion = LiveRegionMode.Polite
            },
    )
}

@Composable
private fun LocationIcon(icon: ImageVector) {
    val style = LocalPocketIonStyle.current
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = style.colors.inkSecondary,
        modifier = Modifier.size(style.iconSizes.toolbar),
    )
}
