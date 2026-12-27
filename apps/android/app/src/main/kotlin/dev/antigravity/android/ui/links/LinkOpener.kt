package dev.antigravity.android.ui.links

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import dev.antigravity.android.core.ui.components.SheetLastRow
import dev.antigravity.android.core.ui.haptics.AntigravityHaptics
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.UeWords

/** Opens links from a sheet, and keeps the one that no app on this phone could open, so that the sheet can say so. */
@Stable
internal class LinkOpener(private val handler: UriHandler, private val haptics: AntigravityHaptics) {
    private var failed by mutableStateOf<Link?>(null)

    /**
     * @param name for "Couldn’t open …".
     * @param retry what Retry does, where opening the link again isn't all of it.
     * @return whether an app took it.
     */
    fun open(url: String, name: String, retry: (() -> Unit)? = null): Boolean {
        val isOpen = handler.tryOpen(url)
        // When the line comes, not at every try.
        if (!isOpen && failed?.url != url) haptics.failed()
        failed = if (isOpen) null else Link(url, name, retry)
        return isOpen
    }

    /** "Couldn’t open pull request #418", with Retry. */
    fun lastRow(language: AppLanguage): SheetLastRow? = failed?.let { link ->
        SheetLastRow.Failed(couldntOpen(link.name, language)) { link.retry?.invoke() ?: open(link.url, link.name) }
    }

    private class Link(val url: String, val name: String, val retry: (() -> Unit)?)
}

@Composable
internal fun rememberLinkOpener(): LinkOpener {
    val handler = LocalUriHandler.current
    val haptics = rememberAntigravityHaptics()
    return remember(handler, haptics) { LinkOpener(handler, haptics) }
}

/** Where there is no sheet to say it: a toast tells that no app on this phone could open the link. */
internal fun UriHandler.openOrTell(url: String, name: String, coordinator: AntigravityCoreCoordinator) {
    if (tryOpen(url)) return
    coordinator.postActionFeedback(
        ActionFeedback(
            id = "link-failed",
            kind = ActionFeedbackKind.GENERAL,
            textEn = couldntOpen(name, AppLanguage.ENGLISH),
            textZh = couldntOpen(name, AppLanguage.ZH_HANS),
            tone = ActionFeedbackTone.ERROR,
        ),
    )
}

private fun UriHandler.tryOpen(url: String): Boolean = try {
    openUri(url)
    true
} catch (error: Exception) {
    Log.w("LinkOpener", "No app opened the link", error)
    false
}

private fun couldntOpen(name: String, language: AppLanguage): String =
    UeWords.couldnt(language.t("open $name", "打开 $name"), language)
