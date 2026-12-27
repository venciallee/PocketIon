package dev.antigravity.android.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.ui.links.rememberLinkOpener
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.UeConversationState
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.stepSentence

/** What a tool call was given and gave back, or which page was read. The iPhone's `ToolDetailsSheetView` shows the same. */
internal data class ToolDetails(
    val tool: String,
    /** A page the agent read. */
    val address: String?,
    val input: String,
    val output: String,
    /** Only what the step says about its failure. The answer of a failed call says it itself. */
    val failure: String,
) {
    companion object {
        fun of(step: CascadeStep): ToolDetails {
            val mcp = step.mcpToolCall
            val answer = step.plannerResponse?.response?.trim().orEmpty()
            val address = answer.takeIf { mcp == null && it.isWebAddress() }
            val output = if (mcp != null) mcp.resultPreview?.trim().orEmpty() else answer.takeIf { address == null }.orEmpty()
            val said = if (step.showsStepError) step.resolveErrorPresentation() else null
            return ToolDetails(
                tool = listOfNotNull(mcp?.pluginName, mcp?.serverName, mcp?.toolName)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString(" · "),
                address = address,
                input = mcp?.argumentsPreview?.trim()?.takeUnless { it == "{}" }.orEmpty(),
                output = output,
                failure = listOfNotNull(said?.headline, said?.detail)
                    .filter { it.isNotBlank() && it != output && it != answer }
                    .joinToString("\n"),
            )
        }

        private fun String.isWebAddress(): Boolean =
            (startsWith("https://") || startsWith("http://")) && none { it.isWhitespace() }
    }
}

/** One line of the work, with [ToolDetailsBottomSheet] behind it. */
internal val CascadeStep.isToolOrPage: Boolean
    get() = mcpToolCall != null || type == CortexStepType.READ_URL_CONTENT || type == CortexStepType.BROWSER_SUBAGENT

@Composable
internal fun ToolDetailsBottomSheet(step: CascadeStep, workspacePath: String?, onDismiss: () -> Unit) {
    val language = LocalAppLanguage.current
    val details = remember(step) { ToolDetails.of(step) }
    val links = rememberLinkOpener()
    val copied = rememberCopiedMark()
    val webPage = language.t("Web page", "网页")
    PocketIonModalSheet(
        kind = SheetKind.Form,
        header = SheetHeader.Title(
            title = step.stepSentence(workspacePath = workspacePath, isChinese = language.isChinese).text,
            subtitle = step.howItStands(language),
        ),
        onDismiss = onDismiss,
        modifier = Modifier.testTag("sheet-tool-details"),
        lastRow = links.lastRow(language),
    ) {
        if (details.tool.isNotEmpty()) codeBlock(language.t("Tool", "工具"), details.tool, copied, "btn-tool-copy-name")
        details.address?.let { address ->
            section(title = webPage) {
                item(key = "address") {
                    PocketIonListRow(
                        title = address,
                        titleLines = Int.MAX_VALUE,
                        showChevron = true,
                        onClick = { links.open(address, webPage) },
                        modifier = Modifier.testTag("btn-tool-details-open"),
                    )
                }
            }
        }
        if (details.input.isNotEmpty()) codeBlock(language.t("Input", "输入"), details.input, copied, "btn-tool-copy-input")
        if (details.failure.isNotEmpty()) codeBlock(language.t("Error", "错误"), details.failure, copied, "btn-tool-copy-error")
        if (details.output.isNotEmpty()) codeBlock(language.t("Output", "输出"), details.output, copied, "btn-tool-copy-output")
    }
}

private fun CascadeStep.howItStands(language: AppLanguage): String = when {
    isRailFailed -> UeConversationState.FAILED.word(language).orEmpty()
    isSkippedStep -> language.t("Skipped", "已跳过")
    status == CortexStepStatus.IN_PROGRESS || status == CortexStepStatus.PENDING -> UeConversationState.RUNNING.voice(language).orEmpty()
    else -> UeWords.finished(language)
}
