package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.icons.ReplyGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.EmbedSignInException
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords

/*
 * What a reply holds besides its words (`v2-ds-chat-render`, Android): one plain surface, one caption line, one Expand
 * button. Text never gets a frame.
 */

/** The computer a conversation runs on, for what only lives there. */
@Immutable
data class EmbedHost(
    /** Its name, as in the app's own list: "MacBook Pro". */
    val name: String?,
    val isOnline: Boolean = true,
    /** Whether this phone has a network at all. */
    val isPhoneOnline: Boolean = true,
)

/** Who provides it: the screen that shows the conversation. Null where no computer is known. */
val LocalEmbedHost = compositionLocalOf<EmbedHost?> { null }

/**
 * Why something that lives on the computer isn't here, in one sentence.
 *
 * @param refusal set if the sign-in was refused. That comes before "offline": without a sign-in nobody can tell whether
 * the computer is on, and the app then lists every computer as offline.
 */
@Composable
internal fun embedHostReason(refusal: EmbedSignInException? = null): String {
    val host = LocalEmbedHost.current
    val name = host?.name?.takeIf { it.isNotBlank() }
    return when {
        host?.isPhoneOnline == false -> tr("This phone is offline", "手机当前没有网络")
        refusal != null -> when {
            !refusal.isHostRefusal -> tr("Google sign-in expired", "Google 登录已过期")
            name != null -> tr("$name rejected access", "$name 拒绝了访问")
            else -> tr("The host rejected access", "主机拒绝了访问")
        }
        host == null -> tr("On your computer", "在你的电脑上")
        name == null -> tr("On your computer, which can't be reached", "在你的电脑上，目前连接不上")
        !host.isOnline -> tr("On $name, which is offline", "在 $name 上，它目前离线")
        else -> tr("Couldn't load it from $name", "无法从 $name 加载")
    }
}

internal object ReplyContentMetrics {
    val SurfaceShape = RoundedCornerShape(12.dp)
    val SurfacePadding = 16.dp
    val CaptionGap = 8.dp
    val CodeHeader = 44.dp
    val TouchTarget = 48.dp
    val RowHeight = 64.dp
    val RowIconSlot = 24.dp
    val RowIcon = 22.dp

    /** Where the line between two rows starts: under their text. */
    val RowTextStart = 56.dp
    val LoadingHeight = 96.dp
}

/** One plain surface, radius 12, no border. Nothing inside it has a frame of its own. */
@Composable
internal fun ReplySurface(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(ReplyContentMetrics.SurfaceShape)
            .background(LocalPocketIonStyle.current.colors.surfaceReply),
        content = content,
    )
}

/** The one line under a picture, a video or a sound: its name. */
@Composable
internal fun ReplyCaption(text: String, modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    Text(
        text = text,
        style = style.reply.note,
        color = style.colors.inkMuted,
        modifier = modifier.padding(top = ReplyContentMetrics.CaptionGap),
    )
}

/** The line under something shown in part: its size or its name, and Expand. */
@Composable
internal fun ReplyFootLine(
    onExpand: () -> Unit,
    expandLabel: String,
    modifier: Modifier = Modifier,
    expandTag: String = "reply-expand",
    label: @Composable () -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = ReplyContentMetrics.CaptionGap),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f)) { label() }
        ReplyExpandCapsule(onClick = onExpand, label = expandLabel, modifier = Modifier.testTag(expandTag))
    }
}

/**
 * The one button on what is shown in part: a wide table, a page, a diagram. It always means full screen.
 * 32 high; `clickable` gives it a touch target of 48.
 */
@Composable
internal fun ReplyExpandCapsule(
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(colors.surfaceCapsule)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .heightIn(min = 32.dp)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = ReplyGlyphs.Grow,
            contentDescription = null,
            tint = colors.inkReading,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = tr("Expand", "展开"),
            style = style.reply.button,
            color = colors.inkReading,
            maxLines = 1,
        )
    }
}

/** The one thing a row can do besides opening: a small tonal button. While it works, a ring takes its text's place. */
@Composable
internal fun ReplyRowButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isWorking: Boolean = false,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val workingLabel = UeWords.loading(text, LocalAppLanguage.current)
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(colors.surfaceRowButton)
            .clickable(enabled = !isWorking, role = Role.Button, onClick = onClick)
            .then(if (isWorking) Modifier.semantics { stateDescription = workingLabel } else Modifier)
            .heightIn(min = 32.dp)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        PocketIonLabelOrRing(isWorking = isWorking, ringTint = colors.inkReading) {
            Text(text = text, style = style.reply.button, color = colors.inkReading, maxLines = 1)
        }
    }
}

/**
 * A file, a plugin, a key: Android's own two-line row, 64 high, the icon in a slot of 24. A file row opens as a whole and
 * has no chevron.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReplyRow(
    name: String,
    detail: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onHold: (() -> Unit)? = null,
    holdLabel: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    icon: @Composable () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val tap = if (onClick != null) {
        Modifier.combinedClickable(role = Role.Button, onLongClick = onHold, onLongClickLabel = holdLabel, onClick = onClick)
    } else {
        Modifier
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(tap)
            .heightIn(min = ReplyContentMetrics.RowHeight)
            .padding(horizontal = ReplyContentMetrics.SurfacePadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.width(ReplyContentMetrics.RowIconSlot), contentAlignment = Alignment.Center) { icon() }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = style.reply.rowTitle,
                color = colors.inkReading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = detail,
                style = style.reply.note,
                color = colors.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing?.invoke(this)
    }
}

/** Between two rows of one surface. */
@Composable
internal fun ReplyRowDivider() {
    Spacer(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = ReplyContentMetrics.RowTextStart)
            .height(1.dp)
            .background(LocalPocketIonStyle.current.colors.cardBorder),
    )
}

/** On its way: the surface at the size of what comes, a ring and the name. */
@Composable
internal fun ReplyLoading(name: String, modifier: Modifier = Modifier, height: Dp = ReplyContentMetrics.LoadingHeight) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val label = UeWords.loading(name, LocalAppLanguage.current)
    ReplySurface(modifier = modifier.semantics { contentDescription = label }) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .padding(horizontal = ReplyContentMetrics.SurfacePadding),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PocketIonBrandRingSpinner(size = UeSpec.Ring.INLINE.dp, tint = colors.inkSecondary)
            Text(
                text = name,
                style = style.reply.note,
                color = colors.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

/** It can't be shown: what it is, why in one sentence, and the one thing to do. */
@Composable
internal fun ReplyFailedRow(
    name: String,
    reason: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    actionTag: String = "reply-retry",
    onAction: () -> Unit = {},
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    ReplySurface(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ReplyContentMetrics.SurfacePadding, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = style.reply.barSubtitle,
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(text = reason, style = style.reply.barSubtitle, color = colors.inkSecondary)
            }
            if (actionLabel != null) {
                ReplyBlueAction(text = actionLabel, onClick = onAction, modifier = Modifier.testTag(actionTag))
            }
        }
    }
}

/** Blue words that do something. The touch target is 48 around them. */
@Composable
internal fun ReplyBlueAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    Text(
        text = text,
        style = style.reply.barSubtitle.copy(fontWeight = FontWeight.Medium),
        color = style.colors.slotIonBlueText,
        maxLines = 1,
        modifier = modifier.clickable(role = Role.Button, onClick = onClick),
    )
}

/** Something to do with what is held: copy the code, the table, the picture; share a file. */
internal class ReplyHoldAction(val label: String, val tag: String? = null, val onAction: () -> Unit)

/** The system's own menu, where the finger is. The first action is also what TalkBack's long press does. */
@Composable
internal fun ReplyHoldMenu(
    actions: List<ReplyHoldAction>,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    var heldAt by remember { mutableStateOf<DpOffset?>(null) }
    val current by rememberUpdatedState(actions)
    Box(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures(
                    onLongPress = { at ->
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        heldAt = DpOffset(at.x.toDp(), at.y.toDp())
                    },
                )
            }
            .semantics {
                current.firstOrNull()?.let { first ->
                    onLongClick(label = first.label) {
                        first.onAction()
                        true
                    }
                }
                if (current.size > 1) {
                    customActions = current.drop(1).map { action ->
                        CustomAccessibilityAction(action.label) {
                            action.onAction()
                            true
                        }
                    }
                }
            },
    ) {
        content()
        heldAt?.let { at ->
            // The menu hangs off a point the size of nothing, where the finger is.
            Box(modifier = Modifier.padding(start = at.x.coerceAtLeast(0.dp), top = at.y.coerceAtLeast(0.dp))) {
                ReplyActionMenu(actions = actions, onDismiss = { heldAt = null })
            }
        }
    }
}

@Composable
internal fun ReplyActionMenu(actions: List<ReplyHoldAction>, onDismiss: () -> Unit) {
    val colors = LocalPocketIonStyle.current.colors
    DropdownMenu(expanded = true, onDismissRequest = onDismiss, containerColor = colors.surfacePopover) {
        for (action in actions) {
            DropdownMenuItem(
                text = { Text(text = action.label, color = colors.inkReading) },
                onClick = {
                    onDismiss()
                    action.onAction()
                },
                modifier = if (action.tag != null) Modifier.testTag(action.tag) else Modifier,
            )
        }
    }
}

/** The bar of everything opened full screen: close, what it is, and what can be done with it. */
@Composable
internal fun ReplyFullScreenBar(
    title: String,
    subtitle: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    closeTag: String = "reply-full-screen-close",
    actions: @Composable RowScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .defaultMinSize(minHeight = 64.dp)
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ReplyBarButton(
            icon = ReplyGlyphs.Close,
            label = tr("Close", "关闭"),
            onClick = onClose,
            iconSize = 24.dp,
            modifier = Modifier.testTag(closeTag),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = style.reply.barTitle,
                color = colors.inkReading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = subtitle,
                style = style.reply.barSubtitle,
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        actions()
    }
}

@Composable
internal fun ReplyBarButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 22.dp,
) {
    Box(
        modifier = modifier
            .size(ReplyContentMetrics.TouchTarget)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = LocalPocketIonStyle.current.colors.inkReading,
            modifier = Modifier.size(iconSize),
        )
    }
}
