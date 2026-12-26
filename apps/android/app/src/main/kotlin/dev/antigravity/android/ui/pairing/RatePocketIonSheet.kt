package dev.antigravity.android.ui.pairing

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.links.rememberLinkOpener
import dev.antigravity.shared.model.PocketIonAppMetadata
import dev.antigravity.shared.model.UeWords

/** For an app that didn't come from Google Play, whose own rating can't be asked for. Stays open when a link doesn't open. */
@Composable
internal fun RatePocketIonSheet(onDismiss: () -> Unit) {
    val language = LocalAppLanguage.current
    val context = LocalContext.current
    val links = rememberLinkOpener()
    PocketIonModalSheet(
        kind = SheetKind.Short,
        header = SheetHeader.Title(UeWords.enjoying(language)),
        onDismiss = onDismiss,
        modifier = Modifier.testTag("sheet-rate-pocketion"),
        lastRow = links.lastRow(language),
    ) {
        item(key = "words") {
            val style = LocalPocketIonStyle.current
            Text(
                text = tr(
                    "Installed outside Google Play. Star PocketIon on GitHub or open the Play listing.",
                    "当前安装包来自开源渠道（非 Google Play）。欢迎前往 GitHub 点亮 Star，或打开 Google Play 页面。",
                ),
                style = style.typography.bodyMedium,
                color = style.colors.inkSecondary,
            )
        }
        item(key = "github") {
            PocketIonPrimaryButton(
                text = tr("Star PocketIon on GitHub", "前往 GitHub 点亮 Star"),
                leadingIcon = SolidGlyphs.Star,
                onClick = { if (links.open(PocketIonAppMetadata.GITHUB_REPO_URL, name = "GitHub")) onDismiss() },
                modifier = Modifier.fillMaxWidth().testTag("btn-about-rate-github"),
            )
        }
        item(key = "play", belongsAbove = true) {
            PocketIonSecondaryButton(
                text = tr("Open Google Play Listing", "打开 Google Play 商店"),
                onClick = {
                    var isOpen = true
                    openPlayStoreListing(context) { url -> isOpen = links.open(url, name = "Google Play") }
                    if (isOpen) onDismiss()
                },
                modifier = Modifier.fillMaxWidth().testTag("btn-about-rate-play"),
            )
        }
    }
}
