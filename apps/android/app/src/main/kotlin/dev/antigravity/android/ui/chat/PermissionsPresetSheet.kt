package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPermissionRiskRamp
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.pocketIonSegmentedShape
import dev.antigravity.android.core.ui.icons.toAccentSlot
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.localizedSummaryDescription
import dev.antigravity.shared.model.localizedTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * PocketIon v2 Android Permissions Preset Bottom Sheet (`100_Android_Permissions.html` /
 * `v2-and-permissions.png` + Porcelain Light `095`):
 * - Full-width M3 modal bottom sheet (`PocketIonModalSheet`, `shadowElevation = 0.dp`, `28dp` corners)
 * - Color-coded Permission Risk Ramp (Emerald → Ion Blue → Amber on local; Emerald → Amber on Cloud)
 * - Android 16 M3 Expressive segmented cards (`2dp` gaps, `20dp`/`4dp` corners, `40×40dp r12` icon boxes)
 * - Honest Turbo risk copy (`"Run all commands without restrictions."`) + Amber `"High risk"` badge
 * - Monochrome checkmark indicator (zero blue-flood, zero amber button fill).
 */
@Composable
fun PermissionsPresetOverlayScreen(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit = {},
    isRemote: Boolean = false,
    isGlobalSettings: Boolean? = null,
    cascadeId: String? = null,
    showHomeBackdrop: Boolean = true,
    actionScope: CoroutineScope? = null,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val lang = LocalAppLanguage.current
    val haptics = LocalHapticFeedback.current
    val fallbackScope = rememberCoroutineScope()
    val effectiveScope = actionScope ?: fallbackScope

    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val targetCascadeId = if (showHomeBackdrop) null else cascadeId?.takeIf { it.isNotBlank() }
    val resolvedIsGlobalSettings = isGlobalSettings ?: (showHomeBackdrop || targetCascadeId == null)
    val activeSummary = remember(syncState.summaries, targetCascadeId) {
        if (targetCascadeId == null) null
        else syncState.summaries.firstOrNull { it.cascadeId == targetCascadeId }
    }
    val activePreset = if (resolvedIsGlobalSettings) {
        settingsState.permissionPresetFor(isRemote = isRemote)
    } else {
        settingsState.effectivePermissionPresetFor(
            cascadeId = targetCascadeId,
            isRemote = isRemote,
            summaryOverride = activeSummary?.permissionPreset,
        )
    }
    val availablePresets = remember(isRemote) {
        AgentPermissionPreset.availablePresets(isRemote = isRemote)
    }

    val homeBackdrop: (@Composable androidx.compose.foundation.layout.BoxScope.() -> Unit)? = if (showHomeBackdrop) {
        {
            AgentsHomeScreen(
                coordinator = coordinator,
                onOpenSidebar = {},
                onOpenConversation = {},
                highlightPermissionsPill = true,
                showNeedsApprovalBanner = false,
                showSearchAction = false,
                showHostChevron = false,
                modifier = Modifier.fillMaxSize(),
            )
        }
    } else {
        null
    }

    PocketIonModalSheet(
        title = if (isRemote) {
            tr("Remote permissions", "远程权限")
        } else {
            tr("Permissions", "权限")
        },
        onDismiss = onDismiss,
        modifier = modifier.background(if (showHomeBackdrop) colors.canvasObsidian else Color.Transparent),
        sheetModifier = Modifier.testTag("permissions-preset-popover"),
        showCloseButton = true,
        closeTestTag = "btn-permissions-close",
        backdrop = homeBackdrop,
    ) {
        // Permission Risk Ramp (3 segments local: Emerald / Ion Blue / Amber; 2 segments Cloud: Emerald / Amber)
        if (!isRemote) {
            PocketIonPermissionRiskRamp(
                modifier = Modifier.padding(horizontal = spacing.s4),
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.s4),
                horizontalArrangement = Arrangement.spacedBy(style.metrics.progressSegmentGap),
            ) {
                listOf(colors.slotEmerald, colors.slotAmber).forEach { color ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(style.metrics.progressSegmentHeight)
                            .clip(RoundedCornerShape(radii.full))
                            .background(color),
                    )
                }
            }
        }

        // Android 16 M3 Expressive Segmented Preset Cards
        PocketIonSegmentedGroup {
            availablePresets.forEachIndexed { index, preset ->
                val isSelected = activePreset == preset
                val position = PocketIonSegmentedPosition.forIndex(index, availablePresets.size)
                val shape = pocketIonSegmentedShape(position)
                val interactionSource = remember { MutableInteractionSource() }
                val cardBg = if (isSelected) colors.surfaceSelectionTint else colors.surfacePopover

                Surface(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        effectiveScope.launch(start = CoroutineStart.UNDISPATCHED) {
                            try {
                                if (resolvedIsGlobalSettings) {
                                    coordinator.updateGlobalPermissionPreset(
                                        preset = preset,
                                        isRemote = isRemote,
                                    )
                                } else {
                                    coordinator.updateConversationPermissionPreset(
                                        cascadeId = targetCascadeId,
                                        preset = preset,
                                        isRemote = isRemote,
                                    )
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                // Rolled back & surfaced via settingsStore
                            }
                        }
                        onDismiss()
                    },
                    interactionSource = interactionSource,
                    shape = shape,
                    color = cardBg,
                    border = if (colors.isDark) null else BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
                    shadowElevation = 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = spacing.androidRowTwoLineHeight)
                        .antigravityTactilePress(
                            interactionSource = interactionSource,
                            pressedScale = AntigravityMotion.ModelSwitch.PRESS_SCALE,
                        )
                        .semantics {
                            selected = isSelected
                            role = Role.RadioButton
                        }
                        .testTag("preset-option-${preset.name.lowercase()}"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.s16, vertical = spacing.s12),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.s16),
                    ) {
                        PocketIonLeadingIconBox(
                            icon = preset.semanticIcon.toMaterialIcon(),
                            slot = preset.toAccentSlot(),
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(spacing.s2),
                        ) {
                            Text(
                                text = preset.localizedTitle(lang),
                                style = style.typography.titleMedium.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = colors.inkReading,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = permissionPresetSubtitle(preset, lang),
                                style = style.typography.bodyMedium,
                                color = colors.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (preset == AgentPermissionPreset.TURBO) {
                            Surface(
                                shape = RoundedCornerShape(radii.xs4 + spacing.s2),
                                color = colors.slotAmber.copy(alpha = if (colors.isDark) 0.15f else 0.14f),
                            ) {
                                Text(
                                    text = tr("High risk", "高风险"),
                                    style = style.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = colors.slotAmberText,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(
                                        horizontal = spacing.s8,
                                        vertical = spacing.s4,
                                    ),
                                )
                            }
                        }

                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = tr("Selected", "已选"),
                                tint = colors.inkReading,
                                modifier = Modifier.size(style.iconSizes.row),
                            )
                        }
                    }
                }
            }
        }

        // Scope & Settings guidance footer
        Text(
            text = if (resolvedIsGlobalSettings) {
                if (isRemote) {
                    tr(
                        "Default for new Cloud conversations. Syncs with Settings › Permissions. Auto is local-only — Cloud offers Request Review or Turbo.",
                        "新云端会话的默认权限，将与「设置 › 权限」同步。Auto 仅限本地主机，云端会话提供「每次审批」与「Turbo」。",
                    )
                } else {
                    tr(
                        "Default for new conversations. Syncs with Settings › Permissions. Auto is local-only — Cloud offers Request Review or Turbo.",
                        "新会话的默认权限，将与「设置 › 权限」同步。Auto 仅限本地主机，云端会话提供「每次审批」与「Turbo」。",
                    )
                }
            } else {
                tr(
                    "This conversation only. Default for new conversations: Settings › Permissions. Auto is local-only — Cloud offers Request Review or Turbo.",
                    "仅作用于当前会话。新会话默认策略：设置 › 权限。Auto 仅限本地主机，云端会话提供「每次审批」与「Turbo」。",
                )
            },
            style = style.typography.secondary,
            color = colors.inkSecondary,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(radii.sm8))
                .clickable {
                    onDismiss()
                    onOpenSettings()
                }
                .padding(horizontal = spacing.s4, vertical = spacing.s4)
                .testTag("preset-settings-footer"),
        )
    }
}

private fun permissionPresetSubtitle(preset: AgentPermissionPreset, lang: AppLanguage): String = when (preset) {
    AgentPermissionPreset.REQUEST_REVIEW ->
        lang.t("Every command requires approval", "每条命令都需要你的审批")
    AgentPermissionPreset.AUTO ->
        lang.t("Sandboxed · safe commands auto-evaluated", "沙箱隔离 · 安全命令自动评估执行")
    AgentPermissionPreset.TURBO ->
        lang.t("Run all commands without restrictions.", "无审批直接运行所有命令。")
    else -> preset.localizedSummaryDescription(lang)
}
