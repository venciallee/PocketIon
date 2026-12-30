package dev.antigravity.android.ui.notebooklm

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonDropdownMenu
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonMenuDivider
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.ReplyGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.NotebookLmFormat
import dev.antigravity.shared.model.NotebookLmIncrementalScope
import dev.antigravity.shared.model.NotebookLmSavedNote
import dev.antigravity.shared.model.UeWords

/**
 * First-time connect body inside `PocketIonModalSheet` (`v2-and-notebooklm-connect`, `v2-ds-notebooklm`).
 */
internal fun SheetListScope.notebookLmConnectBody(
    language: AppLanguage,
) {
    item(key = "connect-intro") {
        val style = LocalPocketIonStyle.current
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = style.spacing.s4),
            verticalArrangement = Arrangement.spacedBy(style.spacing.s4),
        ) {
            Text(
                text = UeWords.connectGoogleTitle(language),
                style = style.typography.titleMedium,
                color = style.colors.inkReading,
                modifier = Modifier.testTag("notebooklm-connect-title"),
            )
            Text(
                text = UeWords.connectGoogleWhy(language),
                style = style.typography.bodyMedium,
                color = style.colors.inkSecondary,
            )
        }
    }

    section(key = "connect-facts") {
        item(key = "fact-only-notebooks") {
            ConnectFactRow(
                icon = SolidGlyphs.Eye,
                title = UeWords.onlyNotebooks(language),
                subtitle = UeWords.onlyNotebooksWhy(language),
            )
        }
        item(key = "fact-stays-here") {
            ConnectFactRow(
                icon = SolidGlyphs.Lock,
                title = UeWords.signInStaysHere(language),
                subtitle = UeWords.signInStaysHereWhy(language),
            )
        }
        item(key = "fact-personal") {
            ConnectFactRow(
                icon = SolidGlyphs.People,
                title = UeWords.personalAccount(language),
                subtitle = UeWords.personalAccountWhy(language),
            )
        }
    }

    item(key = "connect-renamed-note", belongsAbove = true) {
        val style = LocalPocketIonStyle.current
        Text(
            text = UeWords.notebookRenamed(language),
            style = style.typography.bodySmall,
            color = style.colors.inkSecondary,
            modifier = Modifier.padding(top = style.spacing.s4),
        )
    }
}

@Composable
internal fun NotebookLmConnectFooter(
    language: AppLanguage,
    isConnecting: Boolean,
    onConnectGoogle: () -> Unit,
    onSharePdfInstead: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PocketIonPrimaryButton(
            text = UeWords.connectGoogle(language),
            onClick = onConnectGoogle,
            size = PocketIonButtonSize.MEDIUM_56,
            isLoading = isConnecting,
            modifier = Modifier.fillMaxWidth().testTag("btn-notebooklm-connect"),
        )
        PocketIonTextActionButton(
            text = UeWords.sharePdfInstead(language),
            onClick = onSharePdfInstead,
            size = PocketIonButtonSize.REGULAR_48,
            tint = LocalPocketIonStyle.current.colors.inkSecondary,
            modifier = Modifier.fillMaxWidth().testTag("btn-notebooklm-share-pdf"),
        )
    }
}

@Composable
private fun ConnectFactRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
) {
    val style = LocalPocketIonStyle.current
    PocketIonListRow(
        title = title,
        subtitle = subtitle,
        subtitleMaxLines = 3,
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = style.colors.inkSecondary,
                modifier = Modifier.size(style.iconSizes.row),
            )
        },
    )
}

/**
 * Main Sync to NotebookLM configuration sheet (`v2-and-notebooklm-sheet`, `v2-ds-notebooklm`).
 */
internal fun SheetListScope.notebookLmMainBody(
    language: AppLanguage,
    selectedFormat: NotebookLmFormat,
    onSelectFormat: (NotebookLmFormat) -> Unit,
    selectedNotebookTitle: String?,
    onOpenNotebookPicker: () -> Unit,
    lastSavedNote: NotebookLmSavedNote?,
    lastSyncedRelativeLabel: String?,
    onOpenLastNote: () -> Unit,
    isHostOffline: Boolean,
    hostDisplayName: String,
    onUseQuickClean: () -> Unit,
    includeConversation: Boolean,
    onToggleIncludeConversation: (Boolean) -> Unit,
    conversationTurnCount: Int,
    incrementalScope: NotebookLmIncrementalScope,
    onSelectIncrementalScope: (NotebookLmIncrementalScope) -> Unit,
    newTurnCount: Int,
    selectedArtifactNamesSummary: String,
    selectedArtifactCount: Int,
    totalArtifactCount: Int,
    onOpenArtifactsPicker: () -> Unit,
    webLinkCount: Int,
    includeWebLinks: Boolean,
    onToggleWebLinks: (Boolean) -> Unit,
) {
    section(key = "notebooklm-target-group") {
        item(key = "row-format") {
            FormatMenuRow(
                language = language,
                selectedFormat = selectedFormat,
                onSelectFormat = onSelectFormat,
            )
        }
        item(key = "row-notebook") {
            PocketIonListRow(
                title = UeWords.notebook(language),
                trailingValue = selectedNotebookTitle?.takeIf { it.isNotBlank() }
                    ?: UeWords.chooseNotebook(language),
                showChevron = true,
                onClick = onOpenNotebookPicker,
                modifier = Modifier.testTag("row-notebooklm-notebook"),
            )
        }
        if (lastSavedNote != null) {
            val savedSubtitle = buildString {
                append(lastSavedNote.format.label(language))
                if (!lastSyncedRelativeLabel.isNullOrBlank()) {
                    append(" · ")
                    append(UeWords.syncedAgo(lastSyncedRelativeLabel, language))
                }
            }
            item(key = "row-last-note") {
                PocketIonListRow(
                    title = UeWords.lastNote(language),
                    subtitle = savedSubtitle,
                    showChevron = true,
                    onClick = onOpenLastNote,
                    modifier = Modifier.testTag("row-notebooklm-last-note"),
                )
            }
        }
    }

    if (isHostOffline && selectedFormat.isAiDistill) {
        item(key = "row-offline-warning", belongsAbove = true) {
            OfflineDistillStrip(
                language = language,
                hostName = hostDisplayName,
                onUseQuickClean = onUseQuickClean,
            )
        }
    } else if (selectedFormat.isAiDistill) {
        item(key = "row-ai-distill-note", belongsAbove = true) {
            val style = LocalPocketIonStyle.current
            Text(
                text = UeWords.aiDistillWhy(language),
                style = style.typography.bodySmall,
                color = style.colors.inkSecondary,
                modifier = Modifier.padding(top = style.spacing.s4),
            )
        }
    }

    section(title = UeWords.include(language), key = "notebooklm-include-group") {
        item(key = "row-this-conversation") {
            val turnsSubtitle = "${UeWords.turns(conversationTurnCount, language)} · ${UeWords.toolOutputLeftOut(language)}"
            PocketIonListRow(
                title = UeWords.thisConversation(language),
                subtitle = turnsSubtitle,
                onClick = { onToggleIncludeConversation(!includeConversation) },
                trailingContent = {
                    PocketIonSwitch(
                        checked = includeConversation,
                        onCheckedChange = onToggleIncludeConversation,
                        modifier = Modifier.testTag("switch-notebooklm-conversation"),
                    )
                },
                modifier = Modifier.testTag("row-notebooklm-conversation"),
            )
        }
        if (lastSavedNote != null && includeConversation && newTurnCount > 0) {
            item(key = "row-incremental-scope") {
                IncrementalScopeMenuRow(
                    language = language,
                    scope = incrementalScope,
                    newTurnCount = newTurnCount,
                    totalTurnCount = conversationTurnCount,
                    onSelectScope = onSelectIncrementalScope,
                )
            }
        }
        if (totalArtifactCount > 0) {
            item(key = "row-artifacts") {
                PocketIonListRow(
                    title = if (language == AppLanguage.ZH_HANS) "产物" else "Artifacts",
                    subtitle = selectedArtifactNamesSummary.ifBlank { null },
                    subtitleMaxLines = 1,
                    trailingValue = selectedArtifactCount.toString(),
                    showChevron = true,
                    onClick = onOpenArtifactsPicker,
                    modifier = Modifier.testTag("row-notebooklm-artifacts"),
                )
            }
        }
        if (webLinkCount > 0) {
            item(key = "row-web-links") {
                PocketIonListRow(
                    title = UeWords.webLinks(language),
                    subtitle = UeWords.webPages(webLinkCount, language),
                    onClick = { onToggleWebLinks(!includeWebLinks) },
                    trailingContent = {
                        PocketIonSwitch(
                            checked = includeWebLinks,
                            onCheckedChange = onToggleWebLinks,
                            modifier = Modifier.testTag("switch-notebooklm-weblinks"),
                        )
                    },
                    modifier = Modifier.testTag("row-notebooklm-weblinks"),
                )
            }
        }
    }
}

@Composable
internal fun NotebookLmMainFooter(
    language: AppLanguage,
    format: NotebookLmFormat,
    previewEveryTime: Boolean,
    enabled: Boolean,
    onPrimaryClick: () -> Unit,
) {
    val label = when {
        format.isAiDistill && previewEveryTime -> UeWords.distillAndPreview(language)
        format.isAiDistill -> UeWords.distillAndSync(language)
        previewEveryTime -> UeWords.preview(language)
        else -> UeWords.syncTo(UeWords.notebookApp(language), language)
    }
    PocketIonPrimaryButton(
        text = label,
        onClick = onPrimaryClick,
        enabled = enabled,
        size = PocketIonButtonSize.MEDIUM_56,
        modifier = Modifier.fillMaxWidth().testTag("btn-notebooklm-primary"),
    )
}

@Composable
private fun FormatMenuRow(
    language: AppLanguage,
    selectedFormat: NotebookLmFormat,
    onSelectFormat: (NotebookLmFormat) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val style = LocalPocketIonStyle.current
    val haptics = rememberAntigravityHaptics()

    Box(modifier = Modifier.fillMaxWidth()) {
        PocketIonListRow(
            title = UeWords.syncFormat(language),
            subtitle = selectedFormat.subtitle(language),
            onClick = { expanded = true },
            trailingContent = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = selectedFormat.label(language),
                        style = style.typography.bodyMedium,
                        color = style.colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = LineGlyphs.ChevronUpDown,
                        contentDescription = null,
                        tint = style.colors.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            },
            modifier = Modifier.testTag("row-notebooklm-format"),
        )

        PocketIonDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            width = 288.dp,
            modifier = Modifier.testTag("menu-notebooklm-format"),
        ) {
            Text(
                text = UeWords.aiDistill(language),
                style = style.typography.labelMedium,
                color = style.colors.inkSecondary,
                modifier = Modifier.padding(start = 48.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
            )
            NotebookLmFormat.aiFormats.forEach { fmt ->
                FormatDropdownOption(
                    title = fmt.label(language),
                    subtitle = fmt.subtitle(language),
                    selected = fmt == selectedFormat,
                    onClick = {
                        if (fmt != selectedFormat) haptics.changed()
                        onSelectFormat(fmt)
                        expanded = false
                    },
                )
            }
            PocketIonMenuDivider()
            FormatDropdownOption(
                title = NotebookLmFormat.QUICK_CLEAN.label(language),
                subtitle = NotebookLmFormat.QUICK_CLEAN.subtitle(language),
                selected = selectedFormat == NotebookLmFormat.QUICK_CLEAN,
                onClick = {
                    if (selectedFormat != NotebookLmFormat.QUICK_CLEAN) haptics.changed()
                    onSelectFormat(NotebookLmFormat.QUICK_CLEAN)
                    expanded = false
                },
            )
        }
    }
}

@Composable
private fun FormatDropdownOption(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val bg = if (selected) style.colors.surfaceRowSelected else style.colors.surfaceMenu
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .clip(RoundedCornerShape(style.radii.md12))
            .background(bg)
            .clickable(onClick = onClick)
            .semantics { role = Role.RadioButton }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(modifier = Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (selected) {
                Icon(
                    imageVector = LineGlyphs.Tick,
                    contentDescription = null,
                    tint = style.colors.inkReading,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = style.typography.bodyLarge.copy(
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                ),
                color = style.colors.inkReading,
            )
            Text(
                text = subtitle,
                style = style.typography.bodySmall,
                color = style.colors.inkSecondary,
            )
        }
    }
}

@Composable
private fun IncrementalScopeMenuRow(
    language: AppLanguage,
    scope: NotebookLmIncrementalScope,
    newTurnCount: Int,
    totalTurnCount: Int,
    onSelectScope: (NotebookLmIncrementalScope) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val style = LocalPocketIonStyle.current
    val title = if (scope == NotebookLmIncrementalScope.ONLY_NEW) {
        UeWords.onlyNew(language)
    } else {
        UeWords.allOfIt(language)
    }
    val subtitle = if (scope == NotebookLmIncrementalScope.ONLY_NEW) {
        UeWords.newTurns(newTurnCount, language)
    } else {
        UeWords.turns(totalTurnCount, language)
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        PocketIonListRow(
            title = title,
            subtitle = subtitle,
            onClick = { expanded = true },
            trailingContent = {
                Icon(
                    imageVector = LineGlyphs.ChevronUpDown,
                    contentDescription = null,
                    tint = style.colors.inkMuted,
                    modifier = Modifier.size(18.dp),
                )
            },
            modifier = Modifier.testTag("row-notebooklm-scope"),
        )
        PocketIonDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            width = 240.dp,
        ) {
            FormatDropdownOption(
                title = UeWords.onlyNew(language),
                subtitle = UeWords.newTurns(newTurnCount, language),
                selected = scope == NotebookLmIncrementalScope.ONLY_NEW,
                onClick = {
                    onSelectScope(NotebookLmIncrementalScope.ONLY_NEW)
                    expanded = false
                },
            )
            FormatDropdownOption(
                title = UeWords.allOfIt(language),
                subtitle = UeWords.turns(totalTurnCount, language),
                selected = scope == NotebookLmIncrementalScope.ALL_OF_IT,
                onClick = {
                    onSelectScope(NotebookLmIncrementalScope.ALL_OF_IT)
                    expanded = false
                },
            )
        }
    }
}

@Composable
private fun OfflineDistillStrip(
    language: AppLanguage,
    hostName: String,
    onUseQuickClean: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = style.spacing.s4)
            .testTag("strip-notebooklm-offline"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = ReplyGlyphs.Warning,
            contentDescription = null,
            tint = style.colors.slotAmber,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = UeWords.distillNeeds(hostName.ifBlank { "Computer" }, language),
            style = style.typography.bodySmall,
            color = style.colors.slotAmber,
            modifier = Modifier.weight(1f),
        )
        PocketIonSecondaryButton(
            text = UeWords.useQuickClean(language),
            onClick = onUseQuickClean,
            size = PocketIonButtonSize.SMALL_40,
            modifier = Modifier.testTag("btn-notebooklm-use-quick-clean"),
        )
    }
}
