package dev.antigravity.android.ui.automations

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.antigravity.android.core.ui.components.PocketIonBannerTone
import dev.antigravity.android.core.ui.components.PocketIonStatusBanner
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.shared.model.AutomationSetupIssue

/** Says what a new automation is still missing. It stays until that is settled or the user closes it. */
@Composable
internal fun AutomationSetupNotice(issue: AutomationSetupIssue, onDismiss: () -> Unit) {
    PocketIonStatusBanner(
        title = automationSetupMessage(issue, LocalAppLanguage.current::t),
        tone = PocketIonBannerTone.WARNING,
        onDismiss = onDismiss,
        dismissTestTag = "btn-automation-setup-issue-dismiss",
        modifier = Modifier.testTag("banner-automation-setup-issue"),
    )
}

/** What is missing and how to get it, then the computer's own words. */
internal fun automationSetupMessage(issue: AutomationSetupIssue, t: (String, String) -> String): String {
    val title = issue.title
    val project = issue.missingProject?.let { if (AutomationProjectSlug.isAll(it)) t("all projects", "所有项目") else it }
    val message = when {
        project != null && issue.isNotEnabled -> t(
            "“$title” was created, but your computer couldn't link it to $project or turn it on. " +
                "Edit it to pick the project again, then tap Resume.",
            "“$title”已创建，但你的电脑没能把它关联到“$project”，也没能启用它。请编辑它、重新选择项目，再点“恢复”。",
        )
        project != null -> t(
            "“$title” was created, but your computer couldn't link it to $project. Edit it to pick the project again.",
            "“$title”已创建，但你的电脑没能把它关联到“$project”。请编辑它，重新选择项目。",
        )
        else -> t(
            "“$title” was created, but your computer couldn't turn it on, so it won't run yet. Tap Resume to try again.",
            "“$title”已创建，但你的电脑没能启用它，所以它还不会运行。点“恢复”再试一次。",
        )
    }
    return listOf(message, issue.detail).filter { it.isNotBlank() }.joinToString("\n")
}
