package dev.antigravity.shared.model

public enum class ConversationMenuSurface {
    CHAT,
    LIST,
}

public enum class ConversationMenuGroupId {
    NOW,
    LOOK,
    CHANGE,
    PUT_AWAY,
}

public enum class ConversationMenuItemId {
    STOP,
    OVERVIEW,
    PIN_TOGGLE,
    UNREAD_TOGGLE,
    RENAME,
    FORK,
    BACKGROUND_TASKS,
    SYNC_TO_NOTEBOOK_LM,
    COPY_ID,
    ARCHIVE_TOGGLE,
    DELETE,
}

public enum class ConversationMenuIconKey {
    STOP,
    OVERVIEW,
    PIN,
    UNPIN,
    UNREAD,
    READ,
    RENAME,
    FORK,
    BACKGROUND_TASKS,
    NOTEBOOK,
    COPY_ID,
    ARCHIVE,
    UNARCHIVE,
    DELETE,
    FORK_CURRENT_FOLDER,
    FORK_NEW_WORKTREE,
}

public data class ConversationMenuSubmenuItem(
    public val id: String,
    public val labelEn: String,
    public val labelZh: String,
    public val iconKey: ConversationMenuIconKey,
    public val forkTarget: ForkConversationTarget? = null,
    public val enabled: Boolean = true,
) {
    public fun localizedLabel(isChinese: Boolean): String = if (isChinese) labelZh else labelEn
}

public data class ConversationMenuItem(
    public val id: ConversationMenuItemId,
    public val labelEn: String,
    public val labelZh: String,
    public val iconKey: ConversationMenuIconKey,
    public val subtitle: String? = null,
    public val isDestructive: Boolean = false,
    public val needsConfirm: Boolean = false,
    public val submenu: List<ConversationMenuSubmenuItem> = emptyList(),
    public val enabled: Boolean = true,
) {
    public fun localizedLabel(isChinese: Boolean): String = if (isChinese) labelZh else labelEn
}

public data class ConversationMenuGroup(
    public val id: ConversationMenuGroupId,
    public val items: List<ConversationMenuItem>,
)

/**
 * Snapshot of conversation state used by [ConversationMenuModel.build].
 */
public data class ConversationMenuConversationState(
    public val cascadeId: String,
    public val isRunning: Boolean = false,
    public val isPinned: Boolean = false,
    public val isUnread: Boolean = false,
    public val isArchived: Boolean = false,
    public val additions: Int = 0,
    public val deletions: Int = 0,
    public val hasForkableStep: Boolean = false,
    public val forkTargets: List<ForkConversationTarget> = DEFAULT_FORK_TARGETS,
    public val isPersisted: Boolean = cascadeId.isNotBlank(),
    public val showOverview: Boolean = true,
    public val notebookSyncSubtitle: String? = null,
) {
    public companion object {
        public val DEFAULT_FORK_TARGETS: List<ForkConversationTarget> = listOf(
            ForkConversationTarget.CURRENT_WORKSPACE,
            ForkConversationTarget.NEW_WORKTREE,
        )

        public fun fromSummary(
            summary: CascadeSummary?,
            isRunningOverride: Boolean? = null,
            additionsOverride: Int? = null,
            deletionsOverride: Int? = null,
            hasForkableStep: Boolean = false,
            forkTargets: List<ForkConversationTarget> = DEFAULT_FORK_TARGETS,
            isPersistedOverride: Boolean? = null,
            showOverview: Boolean = true,
            notebookSyncSubtitle: String? = null,
        ): ConversationMenuConversationState {
            val cascadeId = summary?.cascadeId.orEmpty()
            val running = isRunningOverride
                ?: (summary?.status == CortexStepStatus.IN_PROGRESS)
            return ConversationMenuConversationState(
                cascadeId = cascadeId,
                isRunning = running,
                isPinned = summary?.isPinned == true,
                isUnread = summary?.isUnread == true,
                isArchived = summary?.isArchived == true,
                additions = additionsOverride ?: (summary?.totalAdditions ?: 0),
                deletions = deletionsOverride ?: (summary?.totalDeletions ?: 0),
                hasForkableStep = hasForkableStep,
                forkTargets = forkTargets,
                isPersisted = isPersistedOverride ?: cascadeId.isNotBlank(),
                showOverview = showOverview,
                notebookSyncSubtitle = notebookSyncSubtitle,
            )
        }
    }
}

/**
 * Single cross-platform source of truth for conversation menus (Chat header overflow and Home list long-press).
 *
 * Fixed group order (empty groups are always pruned). Three groups in chat, the same order on Home's rows:
 * 1. Now: Stop (LIST only, only while running)
 * 2. Look at: Artifacts (CHAT only; subtitle "+A −D" when changes > 0); Background tasks (CHAT only);
 *    Sync to NotebookLM (CHAT only, persisted conversations; subtitle = live progress while syncing)
 * 3. Change: Pin / Unpin; Mark as unread / Mark as read (LIST only); Rename;
 *    Fork › (CHAT only, only when a forkable step exists); Copy ID
 * 4. Put away: Archive / Unarchive; Delete (destructive + confirm, always last)
 */
public object ConversationMenuModel {

    public fun formatDiffSubtitle(additions: Int, deletions: Int): String? {
        val safeAdditions = additions.coerceAtLeast(0)
        val safeDeletions = deletions.coerceAtLeast(0)
        if (safeAdditions == 0 && safeDeletions == 0) return null
        return buildString {
            if (safeAdditions > 0) {
                append("+")
                append(safeAdditions)
            }
            if (safeDeletions > 0) {
                if (isNotEmpty()) append(" ")
                append("\u2212")
                append(safeDeletions)
            }
        }
    }

    public fun build(
        surface: ConversationMenuSurface,
        conversation: CascadeSummary?,
        host: RemoteHostInstance? = null,
        isRunningOverride: Boolean? = null,
        additionsOverride: Int? = null,
        deletionsOverride: Int? = null,
        hasForkableStep: Boolean = false,
        forkTargets: List<ForkConversationTarget> = ConversationMenuConversationState.DEFAULT_FORK_TARGETS,
        isPersistedOverride: Boolean? = null,
        showOverview: Boolean = true,
        notebookSyncSubtitle: String? = null,
    ): List<ConversationMenuGroup> = build(
        surface = surface,
        conversation = ConversationMenuConversationState.fromSummary(
            summary = conversation,
            isRunningOverride = isRunningOverride,
            additionsOverride = additionsOverride,
            deletionsOverride = deletionsOverride,
            hasForkableStep = hasForkableStep,
            forkTargets = forkTargets,
            isPersistedOverride = isPersistedOverride,
            showOverview = showOverview,
            notebookSyncSubtitle = notebookSyncSubtitle,
        ),
        host = host,
    )

    public fun build(
        surface: ConversationMenuSurface,
        conversation: ConversationMenuConversationState,
        @Suppress("UNUSED_PARAMETER") host: RemoteHostInstance? = null,
    ): List<ConversationMenuGroup> {
        val groups = mutableListOf<ConversationMenuGroup>()
        val isChat = surface == ConversationMenuSurface.CHAT
        val isList = surface == ConversationMenuSurface.LIST
        val isPersisted = conversation.isPersisted

        // 1. Now
        val nowItems = buildList {
            if (isList && conversation.isRunning && isPersisted) {
                add(
                    ConversationMenuItem(
                        id = ConversationMenuItemId.STOP,
                        labelEn = UeWords.stop(AppLanguage.ENGLISH),
                        labelZh = UeWords.stop(AppLanguage.ZH_HANS),
                        iconKey = ConversationMenuIconKey.STOP,
                    ),
                )
            }
        }
        if (nowItems.isNotEmpty()) {
            groups += ConversationMenuGroup(ConversationMenuGroupId.NOW, nowItems)
        }

        // 2. Look at
        val lookItems = buildList {
            if (isChat && conversation.showOverview) {
                add(
                    ConversationMenuItem(
                        id = ConversationMenuItemId.OVERVIEW,
                        labelEn = "Artifacts",
                        labelZh = "产物",
                        iconKey = ConversationMenuIconKey.OVERVIEW,
                        subtitle = formatDiffSubtitle(conversation.additions, conversation.deletions),
                    ),
                )
            }
            if (isChat) {
                add(
                    ConversationMenuItem(
                        id = ConversationMenuItemId.BACKGROUND_TASKS,
                        labelEn = "Background tasks",
                        labelZh = "后台任务",
                        iconKey = ConversationMenuIconKey.BACKGROUND_TASKS,
                    ),
                )
            }
            if (isChat && isPersisted) {
                val app = UeWords.notebookApp(AppLanguage.ENGLISH)
                add(
                    ConversationMenuItem(
                        id = ConversationMenuItemId.SYNC_TO_NOTEBOOK_LM,
                        labelEn = UeWords.syncTo(app, AppLanguage.ENGLISH),
                        labelZh = UeWords.syncTo(app, AppLanguage.ZH_HANS),
                        iconKey = ConversationMenuIconKey.NOTEBOOK,
                        subtitle = conversation.notebookSyncSubtitle?.takeIf { it.isNotBlank() },
                    ),
                )
            }
        }
        if (lookItems.isNotEmpty()) {
            groups += ConversationMenuGroup(ConversationMenuGroupId.LOOK, lookItems)
        }

        // 3. Change
        val changeItems = if (isPersisted) buildChangeItems(conversation, isChat = isChat) else emptyList()
        if (changeItems.isNotEmpty()) {
            groups += ConversationMenuGroup(ConversationMenuGroupId.CHANGE, changeItems)
        }

        // 4. Put away
        val putAwayItems = buildList {
            if (isPersisted) {
                add(
                    ConversationMenuItem(
                        id = ConversationMenuItemId.ARCHIVE_TOGGLE,
                        labelEn = if (conversation.isArchived) "Unarchive" else "Archive",
                        labelZh = if (conversation.isArchived) "取消归档" else "归档",
                        iconKey = if (conversation.isArchived) {
                            ConversationMenuIconKey.UNARCHIVE
                        } else {
                            ConversationMenuIconKey.ARCHIVE
                        },
                    ),
                )
                add(
                    ConversationMenuItem(
                        id = ConversationMenuItemId.DELETE,
                        labelEn = UeWords.delete(AppLanguage.ENGLISH),
                        labelZh = UeWords.delete(AppLanguage.ZH_HANS),
                        iconKey = ConversationMenuIconKey.DELETE,
                        isDestructive = true,
                        needsConfirm = true,
                    ),
                )
            }
        }
        if (putAwayItems.isNotEmpty()) {
            groups += ConversationMenuGroup(ConversationMenuGroupId.PUT_AWAY, putAwayItems)
        }

        return groups
    }

    private fun buildChangeItems(
        conversation: ConversationMenuConversationState,
        isChat: Boolean,
    ): List<ConversationMenuItem> = buildList {
        add(
            ConversationMenuItem(
                id = ConversationMenuItemId.PIN_TOGGLE,
                labelEn = if (conversation.isPinned) "Unpin" else "Pin",
                labelZh = if (conversation.isPinned) "取消置顶" else "置顶",
                iconKey = if (conversation.isPinned) ConversationMenuIconKey.UNPIN else ConversationMenuIconKey.PIN,
            ),
        )
        if (!isChat) {
            add(
                ConversationMenuItem(
                    id = ConversationMenuItemId.UNREAD_TOGGLE,
                    labelEn = if (conversation.isUnread) "Mark as read" else "Mark as unread",
                    labelZh = if (conversation.isUnread) "标为已读" else "标为未读",
                    iconKey = if (conversation.isUnread) ConversationMenuIconKey.READ else ConversationMenuIconKey.UNREAD,
                ),
            )
        }
        add(
            ConversationMenuItem(
                id = ConversationMenuItemId.RENAME,
                labelEn = "Rename",
                labelZh = "重命名",
                iconKey = ConversationMenuIconKey.RENAME,
            ),
        )
        if (isChat && conversation.hasForkableStep) {
            add(
                ConversationMenuItem(
                    id = ConversationMenuItemId.FORK,
                    labelEn = "Fork",
                    labelZh = "分叉对话",
                    iconKey = ConversationMenuIconKey.FORK,
                    submenu = buildForkSubmenu(conversation.forkTargets),
                ),
            )
        }
        add(
            ConversationMenuItem(
                id = ConversationMenuItemId.COPY_ID,
                labelEn = "Copy ID",
                labelZh = "复制 ID",
                iconKey = ConversationMenuIconKey.COPY_ID,
            ),
        )
    }

    private fun buildForkSubmenu(targets: List<ForkConversationTarget>): List<ConversationMenuSubmenuItem> {
        val supported = targets.filter {
            it == ForkConversationTarget.CURRENT_WORKSPACE || it == ForkConversationTarget.NEW_WORKTREE
        }.distinct()
        val effective = if (supported.isEmpty()) {
            ConversationMenuConversationState.DEFAULT_FORK_TARGETS
        } else {
            supported
        }
        return effective.map { target ->
            when (target) {
                ForkConversationTarget.NEW_WORKTREE -> ConversationMenuSubmenuItem(
                    id = "fork_new_worktree",
                    labelEn = "New Git worktree",
                    labelZh = "新建 Git worktree",
                    iconKey = ConversationMenuIconKey.FORK_NEW_WORKTREE,
                    forkTarget = ForkConversationTarget.NEW_WORKTREE,
                )
                else -> ConversationMenuSubmenuItem(
                    id = "fork_current_folder",
                    labelEn = "Current folder",
                    labelZh = "当前文件夹",
                    iconKey = ConversationMenuIconKey.FORK_CURRENT_FOLDER,
                    forkTarget = ForkConversationTarget.CURRENT_WORKSPACE,
                )
            }
        }
    }
}
