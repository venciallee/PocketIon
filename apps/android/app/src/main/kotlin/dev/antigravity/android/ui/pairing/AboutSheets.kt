package dev.antigravity.android.ui.pairing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.links.LinkOpener
import dev.antigravity.android.ui.links.rememberLinkOpener
import dev.antigravity.shared.model.AppDistributionChannel
import dev.antigravity.shared.model.AppUpdateCheckResult
import dev.antigravity.shared.model.OpenSourceLicenseNotice
import dev.antigravity.shared.model.PocketIonAppMetadata
import dev.antigravity.shared.model.UeWords

/** What is new in the version that can be had, and where to get it. */
@Composable
internal fun UpdateAvailableSheet(result: AppUpdateCheckResult, channel: AppDistributionChannel, onDismiss: () -> Unit) {
    val language = LocalAppLanguage.current
    val context = LocalContext.current
    val links = rememberLinkOpener()
    val isPlay = channel == AppDistributionChannel.ANDROID_GOOGLE_PLAY
    val url = result.downloadUrl ?: result.releasePageUrl ?: PocketIonAppMetadata.GITHUB_RELEASES_URL
    val date = result.releaseDate?.let { " · $it" }.orEmpty()

    fun open() {
        var isOpen = true
        if (isPlay) {
            openPlayStoreListing(context) { listing -> isOpen = links.open(listing, name = "Google Play") }
        } else {
            isOpen = links.open(url, name = "GitHub")
        }
        if (isOpen) onDismiss()
    }

    PocketIonModalSheet(
        kind = SheetKind.List,
        header = SheetHeader.Title(
            title = UeWords.updateAvailable(language),
            subtitle = "v${result.latestVersion.orEmpty()}$date" + language.t(" · Current v${result.currentVersion}", " · 当前 v${result.currentVersion}"),
        ),
        onDismiss = onDismiss,
        modifier = Modifier.testTag("sheet-about-update"),
        lastRow = links.lastRow(language),
        pinned = {
            PocketIonPrimaryButton(
                text = when {
                    isPlay -> tr("Update on Google Play", "前往 Google Play 更新")
                    url.endsWith(".apk", ignoreCase = true) -> tr("Download Signed APK", "下载新版签名 APK")
                    else -> tr("Open Release on GitHub", "前往 GitHub 查看新版")
                },
                onClick = ::open,
                modifier = Modifier.fillMaxWidth().testTag("btn-about-open-update"),
            )
        },
    ) {
        section(title = language.t("Release highlights", "本次更新内容")) {
            items(result.releaseHighlights) { highlight -> SheetParagraph(highlight) }
        }
    }
}

/** One licence, in full: it is in the app, so it can be read without a connection. */
@Composable
internal fun LicenseSheet(notice: OpenSourceLicenseNotice, onDismiss: () -> Unit) {
    val language = LocalAppLanguage.current
    val links = rememberLinkOpener()
    val kind = notice.licenseKind.spdxId
    PocketIonModalSheet(
        kind = SheetKind.List,
        header = SheetHeader.Title(
            title = notice.name,
            subtitle = notice.version?.takeIf { it.isNotBlank() }?.let { "$it · $kind" } ?: kind,
        ),
        onDismiss = onDismiss,
        modifier = Modifier.testTag("sheet-license"),
        lastRow = links.lastRow(language),
        pinned = { HomepageButton(notice, links) },
    ) {
        section(key = "summary") {
            item(key = "summary") {
                val style = LocalPocketIonStyle.current
                Column(
                    modifier = Modifier.fillMaxWidth().padding(style.spacing.s16),
                    verticalArrangement = Arrangement.spacedBy(style.spacing.s8),
                ) {
                    Text(notice.localizedSummary(language), style = style.typography.bodyMedium, color = style.colors.inkReading)
                    Text(notice.copyrightHolder, style = style.typography.bodyMedium, color = style.colors.inkSecondary)
                }
            }
        }
        val bundled = notice.localizedBundledNotices(language)
        if (!bundled.isNullOrBlank()) {
            section(title = language.t("Bundled sub-packages", "内置子依赖声明")) {
                item { SheetParagraph(bundled, color = LocalPocketIonStyle.current.colors.inkSecondary) }
            }
        }
        section(title = language.t("License text", "许可证全文")) {
            item {
                val style = LocalPocketIonStyle.current
                SelectionContainer {
                    SheetParagraph(notice.fullLicenseText(), style.typography.mono12, style.colors.inkSecondary)
                }
            }
        }
    }
}

@Composable
private fun HomepageButton(notice: OpenSourceLicenseNotice, links: LinkOpener) {
    PocketIonSecondaryButton(
        text = tr("Open project website", "访问项目主页"),
        leadingIcon = Icons.Rounded.OpenInNew,
        onClick = { links.open(notice.homepageUrl, name = notice.name) },
        modifier = Modifier.fillMaxWidth().testTag("btn-license-homepage"),
    )
}

@Composable
private fun SheetParagraph(
    text: String,
    textStyle: TextStyle = LocalPocketIonStyle.current.typography.bodyMedium,
    color: Color = LocalPocketIonStyle.current.colors.inkReading,
) {
    Text(text = text, style = textStyle, color = color, modifier = Modifier.fillMaxWidth().padding(LocalPocketIonStyle.current.spacing.s16))
}
