package dev.antigravity.android.ui.chat

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonDestructiveButton
import dev.antigravity.android.core.ui.components.PocketIonSheetPage
import dev.antigravity.android.core.ui.components.SheetContentState
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.components.SheetRowLineText
import dev.antigravity.android.core.ui.components.SheetTags
import dev.antigravity.android.core.ui.components.spokenAs
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.time.LocalPageNow
import dev.antigravity.android.ui.time.rememberPageSeconds
import dev.antigravity.shared.model.ActivityTaskKind
import dev.antigravity.shared.model.ActivityTaskMark
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ApprovalDisplayFormatter
import dev.antigravity.shared.model.ConversationActivityTask
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.SheetRowLine
import dev.antigravity.shared.model.UeConversationState
import dev.antigravity.shared.model.UeTime
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.mark
import dev.antigravity.shared.model.rowLine
import dev.antigravity.shared.model.timeText

/** The pages of the activity sheet are found by the name their Back always had. */
internal val activityPageTags = SheetTags(back = "btn-activity-back")

/** One task, inside the sheet of all of them: how it stands, what it runs and what came out. */
@Composable
internal fun ActivityTaskPage(
    task: ConversationActivityTask,
    isOffline: Boolean,
    copied: CopiedMark,
    onBack: () -> Unit,
    onStop: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val haptics = rememberAntigravityHaptics()
    PocketIonSheetPage(
        header = SheetHeader.Title(task.detailNavigationTitle(language), onBack = onBack),
        modifier = Modifier.testTag("sheet-activity-task-detail"),
        tags = activityPageTags,
    ) {
        item(key = "heading") { SheetPageHeading(task.title) { ActivityTaskStanding(task, isOffline) } }
        taskFacts(task, language)
        task.waitingApprovalTitle?.takeIf { task.isWaiting && it.isNotBlank() }?.let { question ->
            section(title = language.t("Asks for", "请求确认"), key = "asks") { item(key = "question") { SheetWords(question) } }
        }
        task.commandText?.takeIf { it.isNotBlank() }?.let { command ->
            codeBlock(
                title = if (task.kind == ActivityTaskKind.WORKFLOW) language.t("Script", "编排脚本") else language.t("Command", "命令"),
                text = command,
                copied = copied,
                copyTag = "btn-copy-cmd-${task.id}",
                isCommand = task.kind == ActivityTaskKind.SHELL || task.kind == ActivityTaskKind.BACKGROUND,
            )
        }
        codeBlock(
            title = language.t("Output", "输出"),
            text = task.outputText ?: if (task.isRunning) {
                language.t("Running… output will update as the command progresses.", "运行中… 输出将在执行过程中同步更新。")
            } else {
                UeWords.noOutput(language)
            },
            copied = copied,
            copyTag = "btn-copy-out-${task.id}",
            isPlaceholder = task.outputText == null,
        )
        if (task.canStop) {
            item(key = "stop") {
                PocketIonDestructiveButton(
                    text = tr("Stop task", "停止任务"),
                    onClick = {
                        haptics.sent()
                        onStop()
                    },
                    leadingIcon = Icons.Rounded.Stop,
                    size = PocketIonButtonSize.REGULAR_48,
                    modifier = Modifier.fillMaxWidth().testTag("btn-activity-stop-task"),
                )
            }
        }
    }
}

/** What was open is gone: the list moved on while its page was read. */
@Composable
internal fun ActivityGonePage(message: String, tag: String, onBack: () -> Unit) {
    PocketIonSheetPage(
        header = SheetHeader.Title(tr("Details", "详情"), onBack = onBack),
        modifier = Modifier.testTag(tag),
        state = SheetContentState.Empty(title = message),
        tags = activityPageTags,
    ) {}
}

private fun SheetListScope.taskFacts(task: ConversationActivityTask, language: AppLanguage) {
    val folder = task.cwd?.takeIf { it.isNotBlank() }?.let(ApprovalDisplayFormatter::abbreviateHomePath)
    val model = task.modelLabel?.takeIf { it.isNotBlank() }
    // How long it took, or how many of its agents are through. While it runs, the heading counts.
    val duration = task.durationText(language)
        ?.takeIf { !it.equals("running", ignoreCase = true) && (task.kind == ActivityTaskKind.WORKFLOW || task.isFinished) }
    section(key = "facts") {
        if (folder != null) item(key = "folder") { SheetFolderRow(tr("Folder", "文件夹"), folder) }
        if (model != null) item(key = "model") { SheetFactRow(tr("Model", "模型"), model) }
        if (duration != null) {
            item(key = "duration") {
                SheetFactRow(
                    title = if (task.kind == ActivityTaskKind.WORKFLOW) tr("Agents done", "已完成的 Agent") else tr("Took", "用时"),
                    value = duration,
                )
            }
        }
    }
}

/** How it stands, and since when. */
@Composable
private fun ActivityTaskStanding(task: ConversationActivityTask, isOffline: Boolean) {
    val language = LocalAppLanguage.current
    val now = LocalPageNow.current
    val seconds = rememberPageSeconds()
    val counts = task.mark(isOffline) == ActivityTaskMark.RUNNING && now.isKnown(task.startedAtEpochMs)
    if (counts) seconds.CountWhileShown()
    // The same second as in the row: whole seconds since the one it began in.
    val nowMs = if (counts) seconds.now * MS + task.startedAtEpochMs.mod(MS) else now.nowMs
    val state = task.standing(isOffline, language)
    fun line(style: UeTime.Style) = SheetRowLine(
        listOfNotNull(
            state,
            task.timeText(isOffline, nowMs, now.utcOffsetSeconds, language, style)?.let { SheetRowLine.Part(it) },
        ),
    )
    val shown = line(UeTime.Style.LINE)
    SheetRowLineText(
        line = shown,
        modifier = Modifier.testTag("activity-task-standing").spokenAs(shown.text, line(UeTime.Style.VOICE).text),
    )
}

private const val MS = 1_000L

private fun ConversationActivityTask.standing(isOffline: Boolean, language: AppLanguage): SheetRowLine.Part =
    when (mark(isOffline)) {
        ActivityTaskMark.NEEDS_YOU ->
            SheetRowLine.Part(UeConversationState.NEEDS_YOU.word(language).orEmpty(), SheetRowLine.Tone.NEEDS_YOU)
        ActivityTaskMark.NOT_LIVE -> SheetRowLine.Part(UeConversationState.NOT_CONNECTED.word(language).orEmpty())
        ActivityTaskMark.RUNNING -> SheetRowLine.Part(UeConversationState.RUNNING.voice(language).orEmpty())
        ActivityTaskMark.FAILED -> SheetRowLine.Part(
            rowLine(isOffline, language)?.text ?: UeConversationState.FAILED.voice(language).orEmpty(),
            SheetRowLine.Tone.FAILED,
        )
        ActivityTaskMark.DONE -> SheetRowLine.Part(
            if (status == CortexStepStatus.CANCELLED) language.t("Stopped", "已停止") else language.t("Finished", "已完成"),
        )
    }
