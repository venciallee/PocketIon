package dev.antigravity.android.ui.notebooklm

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonInkButton
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.ReplyGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.NotebookLmError
import dev.antigravity.shared.model.NotebookLmSourceKind
import dev.antigravity.shared.model.NotebookLmSourceProgress
import dev.antigravity.shared.model.NotebookLmSourceState
import dev.antigravity.shared.model.UeWords

/**
 * Shared non-red inline alert box used across `401` on Preview, `403`, `404`, `429`, and `nothing`
 * (`v2-ds-notebooklm`: one box, no red surface — tinted glyph + title + explanation).
 */
@Composable
internal fun NotebookLmAlertCard(
    icon: ImageVector,
    tint: Color,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(style.radii.card))
            .background(style.colors.surfacePopover)
            .padding(style.spacing.s16),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.padding(top = 2.dp).size(20.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                style = style.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = style.colors.inkReading,
            )
            Text(
                text = message,
                style = style.typography.bodyMedium,
                color = style.colors.inkSecondary,
            )
        }
    }
}

/**
 * Progress / Done / Partly synced body (`v2-and-notebooklm-progress-done`, `v2-ds-notebooklm`):
 * One sheet page from tap to end — status badge, headline + subline, and per-source rows.
 */
internal fun SheetListScope.notebookLmProgressBody(
    language: AppLanguage,
    job: NotebookLmActiveJob,
    onOpenNoteReading: () -> Unit,
    onRetrySource: (String) -> Unit,
) {
    item(key = "progress-hero") {
        ProgressHeroHeader(language = language, job = job)
    }

    section(key = "progress-sources") {
        items(job.sources, key = { it.id }) { source ->
            val canOpenNote = source.kind == NotebookLmSourceKind.NOTE &&
                source.state == NotebookLmSourceState.READY &&
                job.draftDocument != null
            SourceProgressRow(
                language = language,
                source = source,
                canOpen = canOpenNote,
                onClick = if (canOpenNote) onOpenNoteReading else null,
                onRetry = { onRetrySource(source.id) },
            )
        }
    }
}

@Composable
private fun ProgressHeroHeader(
    language: AppLanguage,
    job: NotebookLmActiveJob,
) {
    val style = LocalPocketIonStyle.current
    val formatForDistilling = if (language == AppLanguage.ZH_HANS) {
        job.format.label(language)
    } else {
        job.format.label(language).lowercase()
    }
    val headline = when (job.phase) {
        NotebookLmJobPhase.WRITING -> UeWords.distilling(formatForDistilling, language)
        NotebookLmJobPhase.SENDING, NotebookLmJobPhase.BUSY -> UeWords.syncingTo(job.notebookTitle, language)
        NotebookLmJobPhase.DONE -> UeWords.syncedTo(job.notebookTitle, language)
        NotebookLmJobPhase.PARTLY_SYNCED -> UeWords.partlySynced(language)
        else -> UeWords.syncingTo(job.notebookTitle, language)
    }
    val subline = when (job.phase) {
        NotebookLmJobPhase.WRITING -> {
            val sep = if (language == AppLanguage.ZH_HANS) "" else " "
            UeWords.aboutAMinute(language) + sep + UeWords.goesOnWithoutYou(language)
        }
        NotebookLmJobPhase.SENDING -> UeWords.goesOnWithoutYou(language)
        NotebookLmJobPhase.BUSY -> {
            val waitStr = if (language == AppLanguage.ZH_HANS) "${job.retryWaitSeconds} 秒" else "${job.retryWaitSeconds}s"
            UeWords.googleBusy(waitStr, language)
        }
        NotebookLmJobPhase.DONE -> UeWords.sourcesReady(job.readyCount.coerceAtLeast(1), language)
        NotebookLmJobPhase.PARTLY_SYNCED -> "${job.notebookTitle} · ${UeWords.sourcesReady(job.readyCount, language)}"
        else -> ""
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 12.dp, start = 16.dp, end = 16.dp)
            .testTag("hero-notebooklm-progress"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (job.phase) {
            NotebookLmJobPhase.DONE -> StatusCircleBadge(
                tint = style.colors.slotEmerald,
                icon = LineGlyphs.Check,
            )
            NotebookLmJobPhase.PARTLY_SYNCED -> StatusCircleBadge(
                tint = style.colors.slotAmber,
                icon = ReplyGlyphs.Warning,
            )
            else -> Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.4.dp,
                    color = style.colors.inkSecondary,
                )
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = headline,
                style = style.typography.titleLarge,
                color = style.colors.inkReading,
                textAlign = TextAlign.Center,
            )
            if (subline.isNotBlank()) {
                Text(
                    text = subline,
                    style = style.typography.bodyMedium,
                    color = style.colors.inkSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun StatusCircleBadge(
    tint: Color,
    icon: ImageVector,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun SourceProgressRow(
    language: AppLanguage,
    source: NotebookLmSourceProgress,
    canOpen: Boolean,
    onClick: (() -> Unit)?,
    onRetry: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val isFailed = source.state == NotebookLmSourceState.FAILED_PAGE || source.state == NotebookLmSourceState.FAILED_FILE
    val statusText = when (source.state) {
        NotebookLmSourceState.WRITING -> UeWords.sourceWriting(language)
        NotebookLmSourceState.QUEUED -> UeWords.queued(language)
        NotebookLmSourceState.SENDING -> UeWords.sourceSending(language)
        NotebookLmSourceState.READING -> UeWords.sourceReading(language)
        NotebookLmSourceState.READY -> UeWords.sourceReady(language)
        NotebookLmSourceState.FAILED_PAGE -> UeWords.sourcePageFailed(language)
        NotebookLmSourceState.FAILED_FILE -> UeWords.sourceFailed(language)
    }

    PocketIonListRow(
        title = source.title,
        subtitleContent = {
            Text(
                text = statusText,
                style = style.typography.bodyMedium,
                color = if (isFailed) style.colors.slotCoral else style.colors.inkSecondary,
            )
        },
        showChevron = canOpen,
        onClick = onClick,
        leadingContent = {
            when (source.kind) {
                NotebookLmSourceKind.NOTE -> Icon(
                    imageVector = ReplyGlyphs.Document,
                    contentDescription = null,
                    tint = style.colors.inkSecondary,
                    modifier = Modifier.size(style.iconSizes.row),
                )
                NotebookLmSourceKind.WEB_LINKS,
                NotebookLmSourceKind.WEB_PAGE,
                -> Icon(
                    imageVector = SolidGlyphs.Globe,
                    contentDescription = null,
                    tint = style.colors.inkSecondary,
                    modifier = Modifier.size(style.iconSizes.row),
                )
                NotebookLmSourceKind.ARTIFACT_HTML,
                NotebookLmSourceKind.ARTIFACT_FILE,
                -> AntigravityFileIcon(
                    path = source.title,
                    modifier = Modifier.size(22.dp),
                )
            }
        },
        trailingContent = when (source.state) {
            NotebookLmSourceState.READY -> {
                {
                    Icon(
                        imageVector = LineGlyphs.Check,
                        contentDescription = null,
                        tint = style.colors.slotEmerald,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            NotebookLmSourceState.FAILED_PAGE,
            NotebookLmSourceState.FAILED_FILE,
            -> {
                {
                    PocketIonSecondaryButton(
                        text = UeWords.retry(language),
                        onClick = onRetry,
                        size = PocketIonButtonSize.SMALL_40,
                        modifier = Modifier.testTag("btn-retry-source-${source.id}"),
                    )
                }
            }
            NotebookLmSourceState.QUEUED -> null
            else -> {
                {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 1.8.dp,
                        color = style.colors.inkSecondary,
                    )
                }
            }
        },
        modifier = Modifier.testTag("row-source-${source.id}"),
    )
}

@Composable
internal fun NotebookLmProgressFooter(
    language: AppLanguage,
    phase: NotebookLmJobPhase,
    onCancelBeforeSend: () -> Unit,
    onOpenInNotebookLm: () -> Unit,
    onDone: () -> Unit,
) {
    when (phase) {
        NotebookLmJobPhase.WRITING -> {
            PocketIonInkButton(
                text = UeWords.cancel(language),
                onClick = onCancelBeforeSend,
                size = PocketIonButtonSize.MEDIUM_56,
                modifier = Modifier.fillMaxWidth().testTag("btn-notebooklm-cancel"),
            )
        }
        NotebookLmJobPhase.DONE,
        NotebookLmJobPhase.PARTLY_SYNCED,
        -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PocketIonInkButton(
                    text = UeWords.openIn(UeWords.notebookApp(language), language),
                    onClick = onOpenInNotebookLm,
                    size = PocketIonButtonSize.MEDIUM_56,
                    modifier = Modifier.fillMaxWidth().testTag("btn-notebooklm-open-external"),
                )
                PocketIonPrimaryButton(
                    text = UeWords.done(language),
                    onClick = onDone,
                    size = PocketIonButtonSize.MEDIUM_56,
                    modifier = Modifier.fillMaxWidth().testTag("btn-notebooklm-done"),
                )
            }
        }
        else -> Unit // Sending / Busy: no cancel button once sending starts ("You can close this, it goes on.")
    }
}

/**
 * Error pages on the same sheet (`v2-ios-notebooklm-errors` / `v2-ds-notebooklm`):
 * - `403` Work/school account (`Use another account` + `Share as PDF instead`)
 * - `404` Account never opened NotebookLM (`Open NotebookLM` + `Retry`)
 * - `429` Notebook full (`Another notebook` + `Open in NotebookLM`)
 * - `nothing` Couldn't sync (`Retry` + `Share as PDF instead`)
 * - `401` Signed out when not on Preview (`Connect again` + `Share as PDF instead`)
 */
internal fun SheetListScope.notebookLmErrorBody(
    language: AppLanguage,
    error: NotebookLmError,
    customClientIdInput: String = "",
    onCustomClientIdChange: (String) -> Unit = {},
) {
    item(key = "error-alert-card") {
        val style = LocalPocketIonStyle.current
        val app = UeWords.notebookApp(language)
        val sep = if (language == AppLanguage.ZH_HANS) "" else " "
        val (icon, title, message) = when (error) {
            is NotebookLmError.WorkspaceAccountNotSupported -> Triple(
                SolidGlyphs.People,
                UeWords.accountNotTaken(language),
                UeWords.accountNotTakenWhy(language),
            )
            NotebookLmError.AccountNotInitialized -> Triple(
                SolidGlyphs.Notebook,
                UeWords.openItOnce(language),
                UeWords.openItOnceWhy(language),
            )
            NotebookLmError.NotebookFull -> Triple(
                SolidGlyphs.Notebook,
                UeWords.notebookFull(language),
                UeWords.notebookFullWhy(language),
            )
            NotebookLmError.SignedOut -> Triple(
                SolidGlyphs.Lock,
                UeWords.googleSignedOut(language),
                UeWords.noteIsKept(language),
            )
            NotebookLmError.ClientNotConfigured -> Triple(
                SolidGlyphs.Lock,
                if (language == AppLanguage.ZH_HANS) "需要配置 Google OAuth Client ID" else "Google OAuth client needed",
                if (language == AppLanguage.ZH_HANS) {
                    "请填入个人 Google Cloud 项目的 OAuth Client ID（需开启 notebook.googleapis.com），或改为分享 PDF 导入。"
                } else {
                    "Paste a personal Google Cloud OAuth Client ID (with notebook.googleapis.com enabled), or share as PDF instead."
                },
            )
            is NotebookLmError.RateLimited -> Triple(
                ReplyGlyphs.Warning,
                UeWords.couldnt(if (language == AppLanguage.ZH_HANS) "同步" else "sync", language),
                UeWords.googleBusy("${error.retryAfterSeconds}s", language),
            )
            is NotebookLmError.NothingSynced -> Triple(
                ReplyGlyphs.Warning,
                UeWords.couldnt(if (language == AppLanguage.ZH_HANS) "同步" else "sync", language),
                UeWords.didntAnswer(app, language) + sep + UeWords.noteKept(language),
            )
        }
        NotebookLmAlertCard(
            icon = icon,
            tint = style.colors.slotCoral,
            title = title,
            message = message,
            modifier = Modifier.testTag("card-notebooklm-error"),
        )
    }

    if (error == NotebookLmError.ClientNotConfigured) {
        section(key = "error-oauth-client-id") {
            item(key = "row-oauth-client-id") {
                val style = LocalPocketIonStyle.current
                androidx.compose.foundation.text.BasicTextField(
                    value = customClientIdInput,
                    onValueChange = onCustomClientIdChange,
                    singleLine = true,
                    textStyle = style.typography.body.copy(color = style.colors.inkReading),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(style.colors.inkReading),
                    decorationBox = { inner ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                        ) {
                            if (customClientIdInput.isEmpty()) {
                                Text(
                                    text = "123456-abc.apps.googleusercontent.com",
                                    style = style.typography.body,
                                    color = style.colors.inkSecondary,
                                )
                            }
                            inner()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("field-notebooklm-client-id"),
                )
            }
        }
    }

    if (error is NotebookLmError.WorkspaceAccountNotSupported && !error.email.isNullOrBlank()) {
        section(key = "error-refused-account") {
            item(key = "row-refused-email") {
                PocketIonListRow(
                    title = error.email.orEmpty(),
                    subtitle = UeWords.notConnected(language),
                )
            }
        }
    }
}

@Composable
internal fun NotebookLmErrorFooter(
    language: AppLanguage,
    error: NotebookLmError,
    canConnectWithCustomClientId: Boolean = false,
    onSaveClientIdAndConnect: () -> Unit = {},
    onUseAnotherAccount: () -> Unit,
    onConnectAgain: () -> Unit,
    onOpenNotebookLmExternal: () -> Unit,
    onChooseAnotherNotebook: () -> Unit,
    onRetry: () -> Unit,
    onSharePdfInstead: () -> Unit,
) {
    val app = UeWords.notebookApp(language)
    val primaryEnabled = error != NotebookLmError.ClientNotConfigured || canConnectWithCustomClientId
    val (primaryText, primaryAction, secondaryText, secondaryAction) = when (error) {
        is NotebookLmError.WorkspaceAccountNotSupported -> Quad(
            UeWords.useAnotherAccount(language), onUseAnotherAccount,
            UeWords.sharePdfInstead(language), onSharePdfInstead,
        )
        NotebookLmError.AccountNotInitialized -> Quad(
            UeWords.openWhat(app, language), onOpenNotebookLmExternal,
            UeWords.retry(language), onRetry,
        )
        NotebookLmError.NotebookFull -> Quad(
            UeWords.anotherNotebook(language), onChooseAnotherNotebook,
            UeWords.openIn(app, language), onOpenNotebookLmExternal,
        )
        NotebookLmError.SignedOut -> Quad(
            UeWords.connectAgain(language), onConnectAgain,
            UeWords.sharePdfInstead(language), onSharePdfInstead,
        )
        NotebookLmError.ClientNotConfigured -> Quad(
            UeWords.connectGoogle(language), onSaveClientIdAndConnect,
            UeWords.sharePdfInstead(language), onSharePdfInstead,
        )
        is NotebookLmError.RateLimited,
        is NotebookLmError.NothingSynced,
        -> Quad(
            UeWords.retry(language), onRetry,
            UeWords.sharePdfInstead(language), onSharePdfInstead,
        )
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PocketIonPrimaryButton(
            text = primaryText,
            onClick = primaryAction,
            enabled = primaryEnabled,
            size = PocketIonButtonSize.MEDIUM_56,
            modifier = Modifier.fillMaxWidth().testTag("btn-notebooklm-error-primary"),
        )
        PocketIonTextActionButton(
            text = secondaryText,
            onClick = secondaryAction,
            size = PocketIonButtonSize.REGULAR_48,
            tint = LocalPocketIonStyle.current.colors.inkSecondary,
            modifier = Modifier.fillMaxWidth().testTag("btn-notebooklm-error-secondary"),
        )
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
