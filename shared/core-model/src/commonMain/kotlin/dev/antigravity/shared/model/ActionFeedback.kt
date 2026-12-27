package dev.antigravity.shared.model

public enum class ActionFeedbackKind {
    PIN,
    UNPIN,
    ARCHIVE,
    UNARCHIVE,
    MARK_READ,
    SYNC,
    COPY_ID,

    /** Says in sentences what went wrong, or what the computer can't do yet. */
    NOTICE,
    GENERAL,
}

public enum class ActionFeedbackTone {
    NEUTRAL,
    PROGRESS,
    SUCCESS,
    ERROR,
}

/** What an act can't do without. While that isn't there it is no try, and its toast only says why it can't work now. */
public enum class ActionFeedbackNeed {
    NOTHING,
    NETWORK,
    COMPUTER,
}

/** How a toast ends its act, as far as you can feel it. */
public enum class ActionFeedbackFeel {
    WORKED,
    FAILED,
}

public data class ActionFeedbackAction(
    public val id: String,
    public val labelEn: String,
    public val labelZh: String,
) {
    public fun localizedLabel(isChinese: Boolean): String = if (isChinese) labelZh else labelEn
}

/** Why a computer could not be removed from the account's Remote Control list. */
public sealed interface HostRemovalFailure {
    public val reasonEn: String
    public val reasonZh: String

    /** Whether the same request can succeed without the user changing anything first. */
    public val canRetry: Boolean get() = false

    public data object HostOnline : HostRemovalFailure {
        override val reasonEn: String = "Turn off Remote Control on it first"
        override val reasonZh: String = "请先在该电脑上关闭 Remote Control"
    }

    public data object HostInUse : HostRemovalFailure {
        override val reasonEn: String = "It’s in use. Sign out & disconnect instead"
        override val reasonZh: String = "正在使用中，请改用“退出登录并断开连接”"
    }

    public data object SignInExpired : HostRemovalFailure {
        override val reasonEn: String = "Google sign-in expired"
        override val reasonZh: String = "Google 登录已过期"
    }

    public data class ServerError(public val statusCode: Int) : HostRemovalFailure {
        override val reasonEn: String get() = "Google had a problem"
        override val reasonZh: String get() = "Google 服务出错"
        override val canRetry: Boolean get() = true
    }

    public data object Unreachable : HostRemovalFailure {
        override val reasonEn: String = "Couldn’t reach Google"
        override val reasonZh: String = "无法连接 Google"
        override val canRetry: Boolean get() = true
    }
}

/**
 * App-level transient result toast payload.
 * One toast is displayed at a time. How long it stays is in [UeSpec.Toast]: longer with an action, so there is time to
 * read the toast and reach its button, and longest for a notice.
 * Progress toasts (`tone == ActionFeedbackTone.PROGRESS`) remain until replaced or dismissed.
 */
public data class ActionFeedback(
    public val id: String,
    public val kind: ActionFeedbackKind,
    public val textEn: String,
    public val textZh: String,
    public val action: ActionFeedbackAction? = null,
    public val tone: ActionFeedbackTone = ActionFeedbackTone.NEUTRAL,
    public val autoDismissMs: Long? = defaultAutoDismissMs(tone = tone, hasAction = action != null),
    public val needs: ActionFeedbackNeed = defaultNeed(kind),
    /** Its act had failed before, and this comes from the Retry on that toast. */
    public val isAgain: Boolean = false,
) {
    public fun localizedText(isChinese: Boolean): String = if (isChinese) textZh else textEn

    /**
     * How long it stays, `null` until it is closed. With TalkBack or VoiceOver nobody reaches a button in three seconds,
     * so a toast that has one waits.
     */
    public fun dismissAfterMs(isScreenReaderOn: Boolean): Long? =
        if (isScreenReaderOn && action != null) null else autoDismissMs

    public companion object {
        /** Quicker than this and only the result is said. */
        public const val PENDING_SPINNER_DELAY_MS: Long = UeSpec.Wait.SHOW

        /** A ring that was seen stays this long before the result takes its place. */
        public const val PENDING_SPINNER_HOLD_MS: Long = UeSpec.Wait.HOLD
        public const val AUTO_DISMISS_NO_ACTION_MS: Long = UeSpec.Toast.PLAIN
        public const val AUTO_DISMISS_WITH_ACTION_MS: Long = UeSpec.Toast.WITH_ACTION
        public const val AUTO_DISMISS_NOTICE_MS: Long = UeSpec.Toast.NOTICE

        /** The reason when nothing better is known. */
        public val TRY_AGAIN: Pair<String, String> = UeWords.retry(AppLanguage.ENGLISH) to UeWords.retry(AppLanguage.ZH_HANS)

        public fun defaultAutoDismissMs(tone: ActionFeedbackTone, hasAction: Boolean): Long? {
            if (tone == ActionFeedbackTone.PROGRESS) return null
            return if (hasAction) AUTO_DISMISS_WITH_ACTION_MS else AUTO_DISMISS_NO_ACTION_MS
        }

        private fun defaultNeed(kind: ActionFeedbackKind): ActionFeedbackNeed = when (kind) {
            ActionFeedbackKind.PIN, ActionFeedbackKind.UNPIN,
            ActionFeedbackKind.ARCHIVE, ActionFeedbackKind.UNARCHIVE,
            ActionFeedbackKind.MARK_READ, ActionFeedbackKind.SYNC,
            ActionFeedbackKind.NOTICE,
            -> ActionFeedbackNeed.COMPUTER
            ActionFeedbackKind.COPY_ID, ActionFeedbackKind.GENERAL -> ActionFeedbackNeed.NOTHING
        }

        public fun resolveFailureReason(
            hostName: String?,
            isHostOffline: Boolean,
            isMethodUnimplemented: Boolean,
            otherwise: Pair<String, String> = TRY_AGAIN,
        ): Pair<String, String> {
            if (isHostOffline) {
                val trimmed = hostName?.trim().orEmpty()
                return if (trimmed.isNotEmpty()) {
                    "$trimmed is offline" to "$trimmed 已离线"
                } else {
                    ComputerWords.isOffline(null, AppLanguage.ENGLISH) to ComputerWords.isOffline(null, AppLanguage.ZH_HANS)
                }
            }
            if (isMethodUnimplemented) {
                return "Needs a newer Antigravity" to "需要更新版 Antigravity"
            }
            return otherwise
        }

        public fun pendingPin(id: String, isPinning: Boolean): ActionFeedback = ActionFeedback(
            id = id,
            kind = if (isPinning) ActionFeedbackKind.PIN else ActionFeedbackKind.UNPIN,
            textEn = if (isPinning) "Pinning\u2026" else "Unpinning\u2026",
            textZh = if (isPinning) "正在置顶\u2026" else "正在取消置顶\u2026",
            tone = ActionFeedbackTone.PROGRESS,
        )

        public fun confirmedPin(
            id: String,
            isPinned: Boolean,
            undoActionId: String = "undo_pin",
        ): ActionFeedback = ActionFeedback(
            id = id,
            kind = if (isPinned) ActionFeedbackKind.PIN else ActionFeedbackKind.UNPIN,
            textEn = if (isPinned) "Pinned to the top" else "Unpinned",
            textZh = if (isPinned) "已置顶" else "已取消置顶",
            action = if (isPinned) undo(undoActionId) else null,
            tone = ActionFeedbackTone.SUCCESS,
        )

        public fun failedPin(
            id: String,
            isPinning: Boolean,
            reasonEn: String,
            reasonZh: String,
            retryActionId: String = "retry_pin",
        ): ActionFeedback = ActionFeedback(
            id = id,
            kind = if (isPinning) ActionFeedbackKind.PIN else ActionFeedbackKind.UNPIN,
            textEn = if (isPinning) "Couldn’t pin \u00B7 $reasonEn" else "Couldn’t unpin \u00B7 $reasonEn",
            textZh = if (isPinning) "无法置顶 \u00B7 $reasonZh" else "无法取消置顶 \u00B7 $reasonZh",
            action = ActionFeedbackAction(
                id = retryActionId,
                labelEn = UeWords.retry(AppLanguage.ENGLISH),
                labelZh = UeWords.retry(AppLanguage.ZH_HANS),
            ),
            tone = ActionFeedbackTone.ERROR,
        )

        public fun pendingArchive(id: String, isArchiving: Boolean): ActionFeedback = ActionFeedback(
            id = id,
            kind = if (isArchiving) ActionFeedbackKind.ARCHIVE else ActionFeedbackKind.UNARCHIVE,
            textEn = if (isArchiving) "Archiving\u2026" else "Unarchiving\u2026",
            textZh = if (isArchiving) "正在归档\u2026" else "正在取消归档\u2026",
            tone = ActionFeedbackTone.PROGRESS,
        )

        public fun confirmedArchive(
            id: String,
            isArchived: Boolean,
            undoActionId: String = "undo_archive",
        ): ActionFeedback = ActionFeedback(
            id = id,
            kind = if (isArchived) ActionFeedbackKind.ARCHIVE else ActionFeedbackKind.UNARCHIVE,
            textEn = if (isArchived) "Archived" else "Moved back to the list",
            textZh = if (isArchived) "已归档" else "已移回列表",
            action = if (isArchived) {
                ActionFeedbackAction(
                    id = undoActionId,
                    labelEn = UeWords.undo(AppLanguage.ENGLISH),
                    labelZh = UeWords.undo(AppLanguage.ZH_HANS),
                )
            } else {
                null
            },
            tone = ActionFeedbackTone.SUCCESS,
        )

        public fun failedArchive(
            id: String,
            isArchiving: Boolean,
            reasonEn: String,
            reasonZh: String,
            retryActionId: String = "retry_archive",
        ): ActionFeedback = ActionFeedback(
            id = id,
            kind = if (isArchiving) ActionFeedbackKind.ARCHIVE else ActionFeedbackKind.UNARCHIVE,
            textEn = if (isArchiving) "Couldn’t archive \u00B7 $reasonEn" else "Couldn’t unarchive \u00B7 $reasonEn",
            textZh = if (isArchiving) "无法归档 \u00B7 $reasonZh" else "无法取消归档 \u00B7 $reasonZh",
            action = ActionFeedbackAction(
                id = retryActionId,
                labelEn = UeWords.retry(AppLanguage.ENGLISH),
                labelZh = UeWords.retry(AppLanguage.ZH_HANS),
            ),
            tone = ActionFeedbackTone.ERROR,
        )

        /** A list that was pulled and got nothing. */
        public fun failedRefresh(
            id: String,
            retryActionId: String = "retry_refresh",
        ): ActionFeedback = ActionFeedback(
            id = id,
            kind = ActionFeedbackKind.SYNC,
            textEn = UeWords.couldntRefresh(AppLanguage.ENGLISH),
            textZh = UeWords.couldntRefresh(AppLanguage.ZH_HANS),
            action = ActionFeedbackAction(
                id = retryActionId,
                labelEn = UeWords.retry(AppLanguage.ENGLISH),
                labelZh = UeWords.retry(AppLanguage.ZH_HANS),
            ),
            tone = ActionFeedbackTone.ERROR,
        )

        /** A reply names an automation, and its computer didn't send the list. */
        public fun failedAutomations(
            id: String,
            retryActionId: String = "retry_automations",
        ): ActionFeedback = ActionFeedback(
            id = id,
            kind = ActionFeedbackKind.SYNC,
            textEn = UeWords.couldnt("load automations", AppLanguage.ENGLISH),
            textZh = UeWords.couldnt("加载自动化", AppLanguage.ZH_HANS),
            action = ActionFeedbackAction(
                id = retryActionId,
                labelEn = UeWords.retry(AppLanguage.ENGLISH),
                labelZh = UeWords.retry(AppLanguage.ZH_HANS),
            ),
            tone = ActionFeedbackTone.ERROR,
        )

        public fun failedHostRemoval(
            id: String,
            hostName: String,
            failure: HostRemovalFailure,
            retryActionId: String = "retry_remove_host",
        ): ActionFeedback = ActionFeedback(
            id = id,
            kind = ActionFeedbackKind.GENERAL,
            textEn = "Couldn’t remove ${hostName.ifBlank { "this computer" }} \u00B7 ${failure.reasonEn}",
            textZh = "${if (hostName.isBlank()) "无法移除这台电脑" else "无法移除 $hostName"} \u00B7 ${failure.reasonZh}",
            action = if (failure.canRetry) {
                ActionFeedbackAction(
                    id = retryActionId,
                    labelEn = UeWords.retry(AppLanguage.ENGLISH),
                    labelZh = UeWords.retry(AppLanguage.ZH_HANS),
                )
            } else {
                null
            },
            tone = ActionFeedbackTone.ERROR,
            needs = ActionFeedbackNeed.NETWORK,
        )

        /** Pictures or files that could not be added to a draft. [count] may include files without a name. */
        public fun failedAttachments(
            id: String,
            names: List<String>,
            count: Int = names.size,
        ): ActionFeedback {
            val onlyName = names.singleOrNull().takeIf { count == 1 }
            return ActionFeedback(
                id = id,
                kind = ActionFeedbackKind.GENERAL,
                textEn = "Couldn’t add ${onlyName ?: if (count == 1) "1 file" else "$count files"} \u00B7 " +
                    "Unreadable or too large (pictures 24 MB, files 8 MB)",
                textZh = "无法添加 ${onlyName ?: "$count 个文件"} \u00B7 打不开或太大（图片上限 24 MB，其他文件 8 MB）",
                tone = ActionFeedbackTone.ERROR,
            )
        }

        public fun idCopied(id: String): ActionFeedback = ActionFeedback(
            id = id,
            kind = ActionFeedbackKind.COPY_ID,
            textEn = "ID copied",
            textZh = "已复制 ID",
            tone = ActionFeedbackTone.SUCCESS,
        )

        public fun feedbackPosted(
            id: String,
            issueNumber: Int,
            openActionId: String = "open_feedback_issue",
        ): ActionFeedback = ActionFeedback(
            id = id,
            kind = ActionFeedbackKind.GENERAL,
            textEn = "Issue #$issueNumber posted",
            textZh = "Issue #$issueNumber 已提交",
            action = ActionFeedbackAction(
                id = openActionId,
                labelEn = "Open",
                labelZh = "查看",
            ),
            tone = ActionFeedbackTone.SUCCESS,
        )

        public fun feedbackBodyCopied(id: String): ActionFeedback = ActionFeedback(
            id = id,
            kind = ActionFeedbackKind.COPY_ID,
            textEn = "Report body copied \u2014 paste on GitHub",
            textZh = "正文已复制，请在 GitHub 粘贴",
            tone = ActionFeedbackTone.SUCCESS,
        )

        public fun markedAllRead(
            id: String,
            count: Int,
            undoActionId: String = "undo_mark_all_read",
        ): ActionFeedback = ActionFeedback(
            id = id,
            kind = ActionFeedbackKind.MARK_READ,
            textEn = "Marked $count as read",
            textZh = "已将 $count 项标为已读",
            action = ActionFeedbackAction(
                id = undoActionId,
                labelEn = UeWords.undo(AppLanguage.ENGLISH),
                labelZh = UeWords.undo(AppLanguage.ZH_HANS),
            ),
            tone = ActionFeedbackTone.SUCCESS,
        )

        public fun markedRead(id: String, undoActionId: String = "undo_mark_read"): ActionFeedback = ActionFeedback(
            id = id,
            kind = ActionFeedbackKind.MARK_READ,
            textEn = "Marked as read",
            textZh = "已标为已读",
            action = undo(undoActionId),
            tone = ActionFeedbackTone.SUCCESS,
        )

        public fun failedUnread(
            id: String,
            isUnread: Boolean,
            reasonEn: String,
            reasonZh: String,
            retryActionId: String = "retry_unread",
        ): ActionFeedback = ActionFeedback(
            id = id,
            kind = ActionFeedbackKind.MARK_READ,
            textEn = if (isUnread) "Couldn’t mark as unread \u00B7 $reasonEn" else "Couldn’t mark as read \u00B7 $reasonEn",
            textZh = if (isUnread) "无法标为未读 \u00B7 $reasonZh" else "无法标为已读 \u00B7 $reasonZh",
            action = ActionFeedbackAction(
                id = retryActionId,
                labelEn = UeWords.retry(AppLanguage.ENGLISH),
                labelZh = UeWords.retry(AppLanguage.ZH_HANS),
            ),
            tone = ActionFeedbackTone.ERROR,
        )

        /** @param filePath only the name of the file is shown, as in the question before it. */
        public fun failedRevertFile(
            id: String,
            filePath: String,
            reasonEn: String,
            reasonZh: String,
            retryActionId: String = "retry_revert_file",
        ): ActionFeedback {
            val name = filePath.trim().trimEnd('/').substringAfterLast('/')
            return ActionFeedback(
                id = id,
                kind = ActionFeedbackKind.GENERAL,
                textEn = UeWords.couldnt("revert ${name.ifEmpty { "this file" }}", AppLanguage.ENGLISH) + " \u00B7 $reasonEn",
                textZh = UeWords.couldnt("还原 ${name.ifEmpty { "这个文件" }}", AppLanguage.ZH_HANS) + " \u00B7 $reasonZh",
                action = ActionFeedbackAction(
                    id = retryActionId,
                    labelEn = UeWords.retry(AppLanguage.ENGLISH),
                    labelZh = UeWords.retry(AppLanguage.ZH_HANS),
                ),
                tone = ActionFeedbackTone.ERROR,
                needs = ActionFeedbackNeed.COMPUTER,
            )
        }

        /** A pairing link that was opened outside the app. No page asked for it, so this is the only place that says it. */
        public fun failedPairingLink(
            id: String,
            textEn: String,
            textZh: String,
            canRetry: Boolean,
            retryActionId: String = "retry_pairing_link",
        ): ActionFeedback = ActionFeedback(
            id = id,
            kind = ActionFeedbackKind.GENERAL,
            textEn = textEn,
            textZh = textZh,
            action = if (canRetry) {
                ActionFeedbackAction(
                    id = retryActionId,
                    labelEn = UeWords.retry(AppLanguage.ENGLISH),
                    labelZh = UeWords.retry(AppLanguage.ZH_HANS),
                )
            } else {
                null
            },
            tone = ActionFeedbackTone.ERROR,
            autoDismissMs = AUTO_DISMISS_NOTICE_MS,
            needs = ActionFeedbackNeed.NETWORK,
        )

        /** [message] is in the app's language already. */
        public fun notice(id: String, message: String): ActionFeedback = ActionFeedback(
            id = id,
            kind = ActionFeedbackKind.NOTICE,
            textEn = message,
            textZh = message,
            tone = ActionFeedbackTone.ERROR,
            autoDismissMs = AUTO_DISMISS_NOTICE_MS,
        )

        private fun undo(actionId: String): ActionFeedbackAction = ActionFeedbackAction(
            id = actionId,
            labelEn = UeWords.undo(AppLanguage.ENGLISH),
            labelZh = UeWords.undo(AppLanguage.ZH_HANS),
        )
    }
}
