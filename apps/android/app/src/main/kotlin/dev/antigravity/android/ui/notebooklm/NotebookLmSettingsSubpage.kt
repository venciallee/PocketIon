package dev.antigravity.android.ui.notebooklm

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.UeTime
import dev.antigravity.shared.model.UeWords
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * `Settings › NotebookLM` subpage (`v2-ds-notebooklm` `prefs`):
 * - Connected: account email card, Default notebook + `Preview every time` switch card,
 *   coral `Disconnect` card + `disconnectGoogleWhy` explanation.
 * - Not connected: 3 connect facts + `Connect Google` CTA.
 */
@Composable
fun NotebookLmSettingsSubpage(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val language = LocalAppLanguage.current
    val style = LocalPocketIonStyle.current
    val scope = rememberCoroutineScope()

    val connectedEmail by NotebookLmAuthClient.connectedEmail.collectAsStateWithLifecycle()
    val notebooks by NotebookLmSyncController.notebooks.collectAsStateWithLifecycle()
    val isLoadingNotebooks by NotebookLmSyncController.isLoadingNotebooks.collectAsStateWithLifecycle()
    val notebooksError by NotebookLmSyncController.notebooksError.collectAsStateWithLifecycle()

    var prefs by remember { mutableStateOf(NotebookLmAuthClient.loadPreferences(context)) }
    var showNotebookPickerSheet by remember { mutableStateOf(false) }
    var showNewNotebookStep by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var newNotebookTitle by remember { mutableStateOf("") }
    var isCreatingNotebook by remember { mutableStateOf(false) }
    var connectError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        NotebookLmAuthClient.refreshState(context)
        prefs = NotebookLmAuthClient.loadPreferences(context)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = style.spacing.s16)
            .testTag("settings-subpage-notebooklm"),
        verticalArrangement = Arrangement.spacedBy(style.spacing.s20),
    ) {
        if (!connectedEmail.isNullOrBlank()) {
            PocketIonSegmentedGroup {
                PocketIonListRow(
                    title = connectedEmail.orEmpty(),
                    segmentPosition = PocketIonSegmentedPosition.SINGLE,
                    modifier = Modifier.testTag("row-settings-notebooklm-email"),
                )
            }

            PocketIonSegmentedGroup {
                PocketIonListRow(
                    title = UeWords.defaultNotebook(language),
                    trailingValue = prefs.defaultNotebookTitle?.takeIf { it.isNotBlank() }
                        ?: UeWords.chooseNotebook(language),
                    showChevron = true,
                    segmentPosition = PocketIonSegmentedPosition.TOP,
                    onClick = {
                        showNotebookPickerSheet = true
                        showNewNotebookStep = false
                        if (notebooks.isEmpty()) {
                            scope.launch { NotebookLmSyncController.loadNotebooks(context) }
                        }
                    },
                    modifier = Modifier.testTag("row-settings-notebooklm-default"),
                )
                PocketIonListRow(
                    title = UeWords.previewEveryTime(language),
                    segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                    onClick = {
                        val next = !prefs.previewEveryTime
                        prefs = prefs.copy(previewEveryTime = next)
                        NotebookLmAuthClient.updatePreferences(context) { it.copy(previewEveryTime = next) }
                    },
                    trailingContent = {
                        PocketIonSwitch(
                            checked = prefs.previewEveryTime,
                            onCheckedChange = { next ->
                                prefs = prefs.copy(previewEveryTime = next)
                                NotebookLmAuthClient.updatePreferences(context) { it.copy(previewEveryTime = next) }
                            },
                            modifier = Modifier.testTag("switch-settings-notebooklm-preview"),
                        )
                    },
                    modifier = Modifier.testTag("row-settings-notebooklm-preview"),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(style.spacing.s8)) {
                PocketIonSegmentedGroup {
                    PocketIonListRow(
                        title = UeWords.disconnect(language),
                        isDestructive = true,
                        titleWeight = FontWeight.Medium,
                        segmentPosition = PocketIonSegmentedPosition.SINGLE,
                        onClick = {
                            NotebookLmAuthClient.disconnect(context)
                            prefs = NotebookLmAuthClient.loadPreferences(context)
                        },
                        modifier = Modifier.testTag("btn-settings-notebooklm-disconnect"),
                    )
                }
                Text(
                    text = UeWords.disconnectGoogleWhy(language),
                    style = style.typography.bodySmall,
                    color = style.colors.inkSecondary,
                    modifier = Modifier.padding(horizontal = style.spacing.s4),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(style.spacing.s4)) {
                Text(
                    text = UeWords.connectGoogleTitle(language),
                    style = style.typography.titleMedium,
                    color = style.colors.inkReading,
                )
                Text(
                    text = UeWords.connectGoogleWhy(language),
                    style = style.typography.bodyMedium,
                    color = style.colors.inkSecondary,
                )
            }

            PocketIonSegmentedGroup {
                SettingsConnectFactRow(
                    icon = SolidGlyphs.Eye,
                    title = UeWords.onlyNotebooks(language),
                    subtitle = UeWords.onlyNotebooksWhy(language),
                    position = PocketIonSegmentedPosition.TOP,
                )
                SettingsConnectFactRow(
                    icon = SolidGlyphs.Lock,
                    title = UeWords.signInStaysHere(language),
                    subtitle = UeWords.signInStaysHereWhy(language),
                    position = PocketIonSegmentedPosition.MIDDLE,
                )
                SettingsConnectFactRow(
                    icon = SolidGlyphs.People,
                    title = UeWords.personalAccount(language),
                    subtitle = UeWords.personalAccountWhy(language),
                    position = PocketIonSegmentedPosition.BOTTOM,
                )
            }

            if (!connectError.isNullOrBlank()) {
                Text(
                    text = connectError.orEmpty(),
                    style = style.typography.bodySmall,
                    color = style.colors.slotCoral,
                    modifier = Modifier.padding(horizontal = style.spacing.s4),
                )
            }

            Text(
                text = UeWords.notebookRenamed(language),
                style = style.typography.bodySmall,
                color = style.colors.inkSecondary,
            )

            PocketIonPrimaryButton(
                text = UeWords.connectGoogle(language),
                onClick = {
                    connectError = null
                    val res = NotebookLmAuthClient.launchGoogleSignIn(context)
                    if (res.isFailure) {
                        connectError = if (language == AppLanguage.ZH_HANS) {
                            "当前安装包未配置 Google 登录，仍可在会话中分享 PDF 导入。"
                        } else {
                            "Google sign-in isn't configured in this build. You can still share notes as PDF."
                        }
                    }
                },
                size = PocketIonButtonSize.MEDIUM_56,
                modifier = Modifier.fillMaxWidth().testTag("btn-settings-notebooklm-connect"),
            )
        }
    }

    if (showNotebookPickerSheet) {
        PocketIonModalSheet(
            kind = SheetKind.List,
            header = SheetHeader.Title(title = UeWords.defaultNotebook(language)),
            onDismiss = { showNotebookPickerSheet = false },
            page = {
                if (showNewNotebookStep) {
                    NotebookLmNewNotebookPage(
                        language = language,
                        titleInput = newNotebookTitle,
                        isCreating = isCreatingNotebook,
                        errorText = null,
                        onTitleChange = { newNotebookTitle = it },
                        onCreate = {
                            val trimmed = newNotebookTitle.trim()
                            if (trimmed.isEmpty() || isCreatingNotebook) return@NotebookLmNewNotebookPage
                            isCreatingNotebook = true
                            scope.launch {
                                val res = NotebookLmSyncController.createNotebook(context, trimmed)
                                isCreatingNotebook = false
                                res.onSuccess { nb ->
                                    prefs = prefs.copy(
                                        defaultNotebookName = nb.name,
                                        defaultNotebookTitle = nb.displayName,
                                    )
                                    showNotebookPickerSheet = false
                                }
                            }
                        },
                        onBack = { showNewNotebookStep = false },
                    )
                } else {
                    NotebookLmNotebookPickerPage(
                        language = language,
                        notebooks = notebooks,
                        selectedNotebookName = prefs.defaultNotebookName,
                        isLoading = isLoadingNotebooks,
                        errorMessage = notebooksError?.let { UeWords.didntAnswer(UeWords.notebookApp(language), language) },
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it },
                        onSelectNotebook = { nb ->
                            prefs = prefs.copy(
                                defaultNotebookName = nb.name,
                                defaultNotebookTitle = nb.displayName,
                            )
                            NotebookLmAuthClient.updatePreferences(context) { p ->
                                p.copy(defaultNotebookName = nb.name, defaultNotebookTitle = nb.displayName)
                            }
                            showNotebookPickerSheet = false
                        },
                        onOpenNewNotebook = {
                            newNotebookTitle = ""
                            showNewNotebookStep = true
                        },
                        onRetry = { scope.launch { NotebookLmSyncController.loadNotebooks(context) } },
                        onBack = { showNotebookPickerSheet = false },
                        relativeTimeFormatter = { ts ->
                            val now = System.currentTimeMillis()
                            val offsetSec = java.util.TimeZone.getDefault().getOffset(now) / 1000
                            UeTime.ago(ts, now, offsetSec, language, UeTime.Style.LINE)
                        },
                        shortDateFormatter = { iso ->
                            val datePart = iso.substringBefore('T').trim()
                            val parsed = runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(datePart) }.getOrNull()
                            if (parsed == null) {
                                datePart
                            } else {
                                val fmt = if (language == AppLanguage.ZH_HANS) {
                                    SimpleDateFormat("M月d日", Locale.SIMPLIFIED_CHINESE)
                                } else {
                                    SimpleDateFormat("MMM d", Locale.US)
                                }
                                fmt.format(parsed)
                            }
                        },
                    )
                }
            },
        ) {}
    }
}

@Composable
private fun SettingsConnectFactRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    position: PocketIonSegmentedPosition,
) {
    val style = LocalPocketIonStyle.current
    PocketIonListRow(
        title = title,
        subtitle = subtitle,
        subtitleMaxLines = 3,
        segmentPosition = position,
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
