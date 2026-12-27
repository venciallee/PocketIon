package dev.antigravity.android.ui.automations

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.antigravity.android.core.ui.components.PocketIonBannerTone
import dev.antigravity.android.core.ui.components.PocketIonStatusBanner
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AutomationSetupIssue
import dev.antigravity.shared.model.ComputerWords

/** Says what a new automation is still missing. It stays until that is settled or the user closes it. */
@Composable
internal fun AutomationSetupNotice(issue: AutomationSetupIssue, computerName: String?, onDismiss: () -> Unit) {
    PocketIonStatusBanner(
        title = automationSetupMessage(issue, computerName, LocalAppLanguage.current),
        tone = PocketIonBannerTone.WARNING,
        onDismiss = onDismiss,
        dismissTestTag = "btn-automation-setup-issue-dismiss",
        modifier = Modifier.testTag("banner-automation-setup-issue"),
    )
}

/** What is missing and how to get it, then why. Parity with `AutomationSetupIssue.message` on iPhone. */
internal fun automationSetupMessage(issue: AutomationSetupIssue, computerName: String?, lang: AppLanguage): String {
    val project = issue.missingProject?.let { if (AutomationProjectSlug.isAll(it)) lang.t("all projects", "所有项目") else it }
    val summary = when {
        project != null && issue.isNotEnabled -> lang.t(
            "“{title}” was created, but {name} couldn’t link it to {project} or turn it on. " +
                "Edit it to pick the project again, then tap Resume.",
            "“{title}”已创建，但 {name} 无法把它关联到“{project}”，也无法启用它。请编辑它、重新选择项目，再点“恢复”。",
        )
        project != null -> lang.t(
            "“{title}” was created, but {name} couldn’t link it to {project}. Edit it to pick the project again.",
            "“{title}”已创建，但 {name} 无法把它关联到“{project}”。请编辑它，重新选择项目。",
        )
        else -> lang.t(
            "“{title}” was created, but {name} couldn’t turn it on, so it won’t run yet. Tap Resume to retry.",
            "“{title}”已创建，但 {name} 无法启用它，所以它还不会运行。点“恢复”重试。",
        )
    }
    // The computer first: a title may say "{name}" too.
    val said = ComputerWords.fill(summary, computerName, lang)
        .replace("{project}", project.orEmpty())
        .replace("{title}", issue.title)
    val why = ComputerWords.fill(lang.t(issue.detail, issue.detailZh), computerName, lang)
    return listOf(said, why).filter { it.isNotBlank() }.joinToString("\n")
}
