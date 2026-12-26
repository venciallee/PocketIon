package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationRunStatus
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.localizedTitle

private val AutoViolet = Color(0xFF8B5CF6)
private val AutoEmerald = Color(0xFF10B981)
private val AutoCoral = Color(0xFFEF5350)

object InChatAutomationMatcher {
    fun matchedAutomations(
        prose: String,
        automations: List<AutomationItem>,
        maxCount: Int = 2,
    ): List<AutomationItem> {
        if (prose.isBlank() || automations.isEmpty()) return emptyList()
        val lower = prose.lowercase()
        val out = mutableListOf<AutomationItem>()
        val seen = mutableSetOf<String>()
        for (item in automations) {
            if (!seen.add(item.id)) continue
            val title = item.title.trim()
            val matchId = item.id.length >= 6 && lower.contains(item.id.lowercase())
            val matchTitle = title.length >= 4 && lower.contains(title.lowercase())
            if (matchId || matchTitle) {
                out.add(item)
                if (out.size >= maxCount) break
            }
        }
        return out
    }
}

private enum class AutoCardState { OFF, ON, STARTING, RUNNING, FAILED }

/**
 * Interactive in-chat automation card matching UE `v2-ds-auto-cards` (Antigravity 2.42.0 parity).
 */
@Composable
fun InChatAutomationCard(
    item: AutomationItem,
    hostName: String,
    lang: AppLanguage,
    onTurnOn: () -> Unit,
    onPause: () -> Unit,
    onRunNow: () -> Unit,
    onEdit: () -> Unit,
    onOpenRun: () -> Unit,
    onCancelRun: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketIonStyle.current.colors
    val isZh = lang == AppLanguage.ZH_HANS
    fun tr(en: String, zh: String): String = if (isZh) zh else en
    var isStartingLocally by remember(item.id) { mutableStateOf(false) }

    LaunchedEffect(item.isRunningNow) {
        if (item.isRunningNow) isStartingLocally = false
    }

    val state = when {
        isStartingLocally && !item.isRunningNow -> AutoCardState.STARTING
        item.isRunningNow -> AutoCardState.RUNNING
        !item.lastError.isNullOrBlank() -> AutoCardState.FAILED
        item.isEnabled -> AutoCardState.ON
        else -> AutoCardState.OFF
    }

    val scheduleLine = buildString {
        append(item.scheduleSummary.trim())
        val slug = item.projectSlug.trim()
        if (slug.isNotEmpty() && !contains(slug, ignoreCase = true)) {
            if (isNotEmpty()) append(" · ")
            append(slug)
        }
    }
    val promptPreview = item.prompt.trim().ifEmpty { item.descriptionText.trim() }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("card-inchat-automation-${item.id}"),
        shape = RoundedCornerShape(LocalPocketIonStyle.current.radii.card),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.cardBorder),
    ) {
        Column(
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(AutoViolet.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = SolidGlyphs.Clock,
                        contentDescription = null,
                        tint = AutoViolet,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        color = colors.inkReading,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (scheduleLine.isNotEmpty()) {
                        Text(
                            text = scheduleLine,
                            color = colors.inkSecondary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                AutoCardStatePill(state = state, lang = lang)
            }

            if (promptPreview.isNotEmpty()) {
                Text(
                    text = promptPreview,
                    color = colors.inkReading.copy(alpha = 0.88f),
                    fontSize = 13.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            when (state) {
                AutoCardState.OFF -> Text(
                    text = tr("Created by the agent · not scheduled yet", "由 Agent 创建 · 尚未启用定时运行"),
                    color = colors.inkSecondary,
                    fontSize = 13.sp,
                )
                AutoCardState.ON -> Text(
                    text = if (item.nextRunText.isBlank()) tr("Scheduled", "已启用定时运行")
                    else tr("Next run ${item.nextRunText}", "下次运行 ${item.nextRunText}"),
                    color = colors.inkSecondary,
                    fontSize = 13.sp,
                )
                AutoCardState.STARTING -> Text(
                    text = ComputerWords.fill(tr("Starting on {name}…", "正在 {name} 上启动…"), hostName, lang),
                    color = colors.inkSecondary,
                    fontSize = 13.sp,
                )
                AutoCardState.RUNNING -> Text(
                    text = ComputerWords.fill(tr("Running on {name}…", "正在 {name} 上运行…"), hostName, lang),
                    color = colors.inkSecondary,
                    fontSize = 13.sp,
                )
                AutoCardState.FAILED -> Text(
                    text = item.lastError ?: tr("Last run failed", "上次运行失败"),
                    color = AutoCoral,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (state) {
                    AutoCardState.OFF -> {
                        Button(
                            onClick = onTurnOn,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.height(36.dp),
                        ) {
                            Text(tr("Turn on", "开启"), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = colors.surfaceElevated,
                            modifier = Modifier
                                .height(36.dp)
                                .clickable(onClick = onEdit),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 14.dp),
                            ) {
                                Text(UeWords.edit(lang), color = colors.inkReading, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    AutoCardState.ON -> {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = colors.surfaceElevated,
                            modifier = Modifier
                                .height(36.dp)
                                .clickable {
                                    isStartingLocally = true
                                    onRunNow()
                                },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 14.dp),
                            ) {
                                Icon(LineGlyphs.Play, contentDescription = null, tint = colors.inkReading, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(tr("Run now", "立即运行"), color = colors.inkReading, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        PocketIonSwitch(
                            checked = item.isEnabled,
                            onCheckedChange = { enabled -> if (enabled) onTurnOn() else onPause() },
                        )
                    }
                    AutoCardState.STARTING, AutoCardState.RUNNING -> {
                        Text(
                            text = tr("Open run", "查看运行"),
                            color = colors.inkReading,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable(onClick = onOpenRun)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = UeWords.cancel(lang),
                            color = AutoCoral,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable {
                                    isStartingLocally = false
                                    onCancelRun()
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                    AutoCardState.FAILED -> {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = colors.surfaceElevated,
                            modifier = Modifier
                                .height(36.dp)
                                .clickable {
                                    isStartingLocally = true
                                    onRunNow()
                                },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 14.dp),
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = colors.inkReading, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(UeWords.retry(lang), color = colors.inkReading, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Text(
                            text = UeWords.edit(lang),
                            color = colors.inkReading,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable(onClick = onEdit)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AutoCardStatePill(state: AutoCardState, lang: AppLanguage) {
    val colors = LocalPocketIonStyle.current.colors
    val isZh = lang == AppLanguage.ZH_HANS
    fun tr(en: String, zh: String): String = if (isZh) zh else en
    val (bg, fg, label) = when (state) {
        AutoCardState.OFF -> Triple(colors.surfaceElevated, colors.inkSecondary, tr("Off", "已关闭"))
        AutoCardState.ON -> Triple(AutoEmerald.copy(alpha = 0.14f), AutoEmerald, tr("On", "已开启"))
        AutoCardState.STARTING -> Triple(colors.surfaceElevated, colors.inkReading, tr("Starting", "启动中"))
        AutoCardState.RUNNING -> Triple(colors.surfaceElevated, colors.inkReading, AutomationRunStatus.RUNNING.localizedTitle(lang))
        AutoCardState.FAILED -> Triple(AutoCoral.copy(alpha = 0.14f), AutoCoral, AutomationRunStatus.FAILED.localizedTitle(lang))
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            when (state) {
                AutoCardState.ON -> Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(AutoEmerald),
                )
                AutoCardState.STARTING, AutoCardState.RUNNING -> CircularProgressIndicator(
                    modifier = Modifier.size(11.dp),
                    strokeWidth = 1.8.dp,
                    color = colors.inkReading,
                )
                else -> Unit
            }
            Text(text = label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
