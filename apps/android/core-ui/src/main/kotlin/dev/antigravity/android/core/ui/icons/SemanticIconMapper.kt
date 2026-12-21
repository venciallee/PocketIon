package dev.antigravity.android.core.ui.icons

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DeviceHub
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.QuestionAnswer
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.ui.graphics.vector.ImageVector
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.SemanticIcon

/**
 * Exhaustive mapping from platform-neutral KMP [SemanticIcon] identifiers to
 * Material Symbols Rounded (`Icons.Rounded.*`) vectors — zero SF Symbols on Android.
 */
fun SemanticIcon.toMaterialIcon(): ImageVector = when (this) {
    // Markdown Alert Callouts (Board 084)
    SemanticIcon.ALERT_INFO -> Icons.Rounded.Info
    SemanticIcon.ALERT_TIP -> Icons.Rounded.Lightbulb
    SemanticIcon.ALERT_IMPORTANT -> Icons.Rounded.PriorityHigh
    SemanticIcon.ALERT_WARNING -> Icons.Rounded.Warning
    SemanticIcon.ALERT_CAUTION -> Icons.Rounded.LocalFireDepartment

    // Markdown Embed Kinds (Board 086)
    SemanticIcon.EMBED_HTML_WIDGET -> Icons.Rounded.Widgets
    SemanticIcon.EMBED_IMAGE -> Icons.Rounded.Image
    SemanticIcon.EMBED_SVG -> Icons.Rounded.Brush
    SemanticIcon.EMBED_VIDEO -> Icons.Rounded.SmartDisplay
    SemanticIcon.EMBED_AUDIO -> Icons.Rounded.GraphicEq
    SemanticIcon.EMBED_PDF -> Icons.Rounded.PictureAsPdf
    SemanticIcon.EMBED_DOCUMENT -> Icons.Rounded.Description
    SemanticIcon.EMBED_MARKDOWN -> Icons.Rounded.Description
    SemanticIcon.EMBED_WEB_LINK -> Icons.Rounded.Public
    SemanticIcon.EMBED_SIDECAR -> Icons.Rounded.Extension
    SemanticIcon.EMBED_ARTIFACT -> Icons.AutoMirrored.Rounded.InsertDriveFile

    // Permission Presets (Board 001 + Board 100)
    SemanticIcon.PERMISSION_REVIEW -> Icons.Rounded.Visibility
    SemanticIcon.PERMISSION_SANDBOX -> Icons.Rounded.Lock
    SemanticIcon.PERMISSION_AUTO -> Icons.Rounded.VerifiedUser
    SemanticIcon.PERMISSION_TURBO -> Icons.Rounded.GppMaybe
    SemanticIcon.PERMISSION_INHERIT_GLOBAL -> Icons.Rounded.Tune

    // Slash Commands (Board 059)
    SemanticIcon.COMMAND_PLAN -> Icons.Rounded.FindInPage
    SemanticIcon.COMMAND_GRILL_ME -> Icons.Rounded.QuestionAnswer
    SemanticIcon.COMMAND_GOAL -> Icons.Rounded.Flag
    SemanticIcon.COMMAND_COMPACT -> Icons.Rounded.Compress
    SemanticIcon.COMMAND_BOOST -> Icons.Rounded.Bolt
    SemanticIcon.COMMAND_SWARM -> Icons.Rounded.DeviceHub
    SemanticIcon.COMMAND_TEAMWORK -> Icons.Rounded.Groups
    SemanticIcon.COMMAND_WORKFLOW -> Icons.Rounded.AccountTree
    SemanticIcon.COMMAND_SIDE_QUESTION -> Icons.Rounded.Forum
    SemanticIcon.COMMAND_SCHEDULE -> Icons.Rounded.Schedule
    SemanticIcon.COMMAND_BROWSER -> Icons.Rounded.Explore
    SemanticIcon.COMMAND_LEARN -> Icons.Rounded.AutoAwesome
    SemanticIcon.COMMAND_PLUGIN -> Icons.Rounded.Extension
    SemanticIcon.COMMAND_CUSTOMIZATIONS -> Icons.Rounded.Tune
    SemanticIcon.COMMAND_GUIDE -> Icons.AutoMirrored.Rounded.MenuBook
    SemanticIcon.COMMAND_AUTOMATION -> Icons.Rounded.History
    SemanticIcon.COMMAND_GENERATIVE_UI -> Icons.Rounded.AutoFixHigh
    SemanticIcon.COMMAND_VOICE -> Icons.Rounded.GraphicEq
    SemanticIcon.COMMAND_NEW_CHAT -> Icons.Rounded.AddComment
    SemanticIcon.COMMAND_MODEL -> Icons.Rounded.Memory
    SemanticIcon.COMMAND_PERMISSIONS -> Icons.Rounded.Shield
    SemanticIcon.COMMAND_CONVERSATIONS -> Icons.Rounded.ChatBubbleOutline
    SemanticIcon.COMMAND_MIGRATE -> Icons.Rounded.SyncAlt
    SemanticIcon.COMMAND_CUSTOM_SKILL -> Icons.Rounded.Category
    SemanticIcon.COMMAND_FEEDBACK -> Icons.Rounded.Sms
}

/**
 * Exhaustive mapping from [SemanticIcon] to PocketIon v2's closed 7-slot [PocketIonAccentSlot]
 * palette (Boards 001, 059, 084, 086, 100).
 */
fun SemanticIcon.toAccentSlot(): PocketIonAccentSlot = when (this) {
    // Markdown Alert Callouts (Board 084)
    SemanticIcon.ALERT_INFO -> PocketIonAccentSlot.ION_BLUE
    SemanticIcon.ALERT_TIP -> PocketIonAccentSlot.EMERALD
    SemanticIcon.ALERT_IMPORTANT -> PocketIonAccentSlot.VIOLET
    SemanticIcon.ALERT_WARNING -> PocketIonAccentSlot.AMBER
    SemanticIcon.ALERT_CAUTION -> PocketIonAccentSlot.CORAL

    // Markdown Embed Kinds (Board 086)
    SemanticIcon.EMBED_HTML_WIDGET -> PocketIonAccentSlot.CYAN
    SemanticIcon.EMBED_IMAGE -> PocketIonAccentSlot.VIOLET
    SemanticIcon.EMBED_SVG -> PocketIonAccentSlot.AMBER
    SemanticIcon.EMBED_VIDEO -> PocketIonAccentSlot.ION_BLUE
    SemanticIcon.EMBED_AUDIO -> PocketIonAccentSlot.CORAL
    SemanticIcon.EMBED_PDF -> PocketIonAccentSlot.CORAL
    SemanticIcon.EMBED_DOCUMENT -> PocketIonAccentSlot.NEUTRAL
    SemanticIcon.EMBED_MARKDOWN -> PocketIonAccentSlot.ION_BLUE
    SemanticIcon.EMBED_WEB_LINK -> PocketIonAccentSlot.EMERALD
    SemanticIcon.EMBED_SIDECAR -> PocketIonAccentSlot.CYAN
    SemanticIcon.EMBED_ARTIFACT -> PocketIonAccentSlot.VIOLET

    // Permission Risk Ramp (Board 001 + Board 100): Request Review=Emerald, Auto=IonBlue, Turbo=Amber
    SemanticIcon.PERMISSION_REVIEW -> PocketIonAccentSlot.EMERALD
    SemanticIcon.PERMISSION_SANDBOX -> PocketIonAccentSlot.EMERALD
    SemanticIcon.PERMISSION_AUTO -> PocketIonAccentSlot.ION_BLUE
    SemanticIcon.PERMISSION_TURBO -> PocketIonAccentSlot.AMBER
    SemanticIcon.PERMISSION_INHERIT_GLOBAL -> PocketIonAccentSlot.NEUTRAL

    // Slash Commands (Board 059)
    SemanticIcon.COMMAND_PLAN -> PocketIonAccentSlot.VIOLET
    SemanticIcon.COMMAND_GRILL_ME -> PocketIonAccentSlot.VIOLET
    SemanticIcon.COMMAND_GOAL -> PocketIonAccentSlot.ION_BLUE
    SemanticIcon.COMMAND_COMPACT -> PocketIonAccentSlot.NEUTRAL
    SemanticIcon.COMMAND_BOOST -> PocketIonAccentSlot.AMBER
    SemanticIcon.COMMAND_SWARM -> PocketIonAccentSlot.ION_BLUE
    SemanticIcon.COMMAND_TEAMWORK -> PocketIonAccentSlot.ION_BLUE
    SemanticIcon.COMMAND_WORKFLOW -> PocketIonAccentSlot.CYAN
    SemanticIcon.COMMAND_SIDE_QUESTION -> PocketIonAccentSlot.CYAN
    SemanticIcon.COMMAND_SCHEDULE -> PocketIonAccentSlot.VIOLET
    SemanticIcon.COMMAND_BROWSER -> PocketIonAccentSlot.EMERALD
    SemanticIcon.COMMAND_LEARN -> PocketIonAccentSlot.VIOLET
    SemanticIcon.COMMAND_PLUGIN -> PocketIonAccentSlot.CYAN
    SemanticIcon.COMMAND_CUSTOMIZATIONS -> PocketIonAccentSlot.NEUTRAL
    SemanticIcon.COMMAND_GUIDE -> PocketIonAccentSlot.NEUTRAL
    SemanticIcon.COMMAND_AUTOMATION -> PocketIonAccentSlot.VIOLET
    SemanticIcon.COMMAND_GENERATIVE_UI -> PocketIonAccentSlot.CYAN
    SemanticIcon.COMMAND_VOICE -> PocketIonAccentSlot.ION_BLUE
    SemanticIcon.COMMAND_NEW_CHAT -> PocketIonAccentSlot.NEUTRAL
    SemanticIcon.COMMAND_MODEL -> PocketIonAccentSlot.ION_BLUE
    SemanticIcon.COMMAND_PERMISSIONS -> PocketIonAccentSlot.AMBER
    SemanticIcon.COMMAND_CONVERSATIONS -> PocketIonAccentSlot.NEUTRAL
    SemanticIcon.COMMAND_MIGRATE -> PocketIonAccentSlot.CYAN
    SemanticIcon.COMMAND_CUSTOM_SKILL -> PocketIonAccentSlot.CYAN
    SemanticIcon.COMMAND_FEEDBACK -> PocketIonAccentSlot.CYAN
}

/**
 * Maps [AgentPermissionPreset] to PocketIon v2's Permission Risk Ramp (Board 001 + Board 100):
 * Request Review (and legacy Default) → [PocketIonAccentSlot.EMERALD],
 * Auto → [PocketIonAccentSlot.ION_BLUE],
 * Turbo → [PocketIonAccentSlot.AMBER],
 * Inherit Global → [PocketIonAccentSlot.NEUTRAL].
 */
fun AgentPermissionPreset.toAccentSlot(): PocketIonAccentSlot = when (this) {
    AgentPermissionPreset.REQUEST_REVIEW -> PocketIonAccentSlot.EMERALD
    AgentPermissionPreset.DEFAULT_POLICY -> PocketIonAccentSlot.EMERALD
    AgentPermissionPreset.AUTO -> PocketIonAccentSlot.ION_BLUE
    AgentPermissionPreset.TURBO -> PocketIonAccentSlot.AMBER
    AgentPermissionPreset.INHERIT_GLOBAL -> PocketIonAccentSlot.NEUTRAL
}
