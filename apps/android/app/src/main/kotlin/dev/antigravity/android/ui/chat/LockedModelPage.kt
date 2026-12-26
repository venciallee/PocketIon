package dev.antigravity.android.ui.chat

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonInkButton
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSheetPage
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.OfficialGoogleSubscriptionLinks
import dev.antigravity.shared.model.UeWords

/** Why a model can't be picked and what helps, one page behind the list of models. */
@Composable
internal fun LockedModelPage(model: CascadeModelConfig, onRefresh: () -> Unit, onBack: () -> Unit) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    val lang = LocalAppLanguage.current
    val context = LocalContext.current
    PocketIonSheetPage(
        title = model.canonicalDisplayName,
        onBack = onBack,
        modifier = Modifier.testTag("third-party-subscription-sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = spacing.s16, end = spacing.s16, bottom = spacing.s24),
            verticalArrangement = Arrangement.spacedBy(spacing.s12),
        ) {
            Text(
                text = model.resolvedDisabledBadge(lang),
                style = style.typography.eyebrow,
                color = style.colors.inkSecondary,
            )
            Text(
                text = OfficialGoogleSubscriptionLinks.thirdPartyPurchaseNotice(lang),
                style = style.typography.bodyLarge,
                color = style.colors.inkBody,
            )
            PocketIonPrimaryButton(
                text = tr("Get Google App on Google Play", "前往下载 Google"),
                onClick = {
                    openPlayStoreApp(
                        context = context,
                        packageName = OfficialGoogleSubscriptionLinks.ANDROID_GOOGLE_APP_PACKAGE,
                        fallbackUrl = OfficialGoogleSubscriptionLinks.ANDROID_GOOGLE_APP_PLAY_STORE_URL,
                    )
                },
                size = PocketIonButtonSize.REGULAR_48,
                modifier = Modifier.fillMaxWidth().padding(top = spacing.s8).testTag("btn-sheet-google-app"),
            )
            PocketIonInkButton(
                text = UeWords.alreadySubscribed(lang),
                onClick = onRefresh,
                modifier = Modifier.fillMaxWidth().testTag("btn-sheet-refresh-models"),
            )
        }
    }
}

private fun openPlayStoreApp(
    context: Context,
    packageName: String,
    fallbackUrl: String,
) {
    val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val openedMarket = runCatching { context.startActivity(marketIntent) }.isSuccess
    if (!openedMarket) {
        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(webIntent) }
    }
}
