package dev.antigravity.shared.model

/**
 * What the Branch sheet shows (`v2-ds-branch`). Swift has the same rules in `BranchSheet.swift`.
 * The stored rows show at once, a refresh changes them quietly, and New worktree works in every state.
 */
public data class BranchSheet(
    /** Every branch that fits the query. Show the first `shown` of them, see [nextShown]. */
    public val rows: List<RepoBranchInfo>,
    /** For "Search 214 branches". `null` while nobody has counted them: "Search branches". */
    public val total: Int?,
    public val list: SheetListState,
) {
    /** A piece of a branch name and how it is drawn. The pieces together are the name. */
    public data class NamePart(public val text: String, public val look: Look) {
        /** [QUIET]: second colour. [MATCH]: ink, semibold. */
        public enum class Look { INK, QUIET, MATCH }
    }

    public companion object {
        /**
         * @param snapshot what the computer sent last, this time or before.
         * @param needsNoComputer a Cloud project, or a verification run: there is nothing to load.
         * @param shown how many rows the list shows now.
         * @param firstLoadEnded the load that opening the sheet started has ended, well or not. `false` from the first frame on.
         * @param isRetrying Retry was tapped and hasn't ended.
         * @param isAskingForQuery the computer was asked because of the query and hasn't answered.
         * @param failure how the last load ended. Keep it until the next one has ended.
         * @param isPhoneOffline signing in is no way out then, so the sheet says "offline" also after a rejected sign-in.
         */
        public fun of(
            project: ProjectWorkspace,
            snapshot: RepoBranchesSnapshot?,
            needsNoComputer: Boolean,
            query: String,
            shown: Int,
            firstLoadEnded: Boolean,
            isRetrying: Boolean,
            isAskingForQuery: Boolean,
            isOffline: Boolean,
            failure: SheetListFailure?,
            computer: String,
            language: AppLanguage,
            isPhoneOffline: Boolean = false,
        ): BranchSheet {
            val stored = stored(project, snapshot)
            // Without an answer there is always one branch to start on. It isn't a list yet.
            val all = stored.ifEmpty { listOf(RepoBranchInfo(project.defaultBranchName, isCurrentBranch = true)) }
            val rows = matching(all, query)
            val what = language.t("load branches", "加载分支")
            val hasRows = stored.isNotEmpty() || needsNoComputer || (firstLoadEnded && !isRetrying && !isOffline && failure == null)
            fun state(hasRows: Boolean) = SheetListState.of(
                hasRows = hasRows,
                isLoading = isRetrying || (!firstLoadEnded && !isOffline),
                isOffline = isOffline && !needsNoComputer,
                failure = failure.takeUnless { needsNoComputer },
                what = what,
                computer = computer,
                language = language,
                isPhoneOffline = isPhoneOffline && !needsNoComputer,
            )
            val base = state(hasRows)
            val total = all.size.takeIf { hasRows }
            val body = base.body
            if (body is SheetListState.Body.Failed) return failed(body, total, project, language)
            if (body != SheetListState.Body.Content) return BranchSheet(emptyList(), total, base)

            val isSearching = query.isNotBlank()
            val isAsking = isRetrying || (isSearching && isAskingForQuery)
            val last = base.lastRow
            if (rows.isEmpty() && !isAsking) {
                // Only what the phone has was searched. The computer may know one that fits, so "no matches" would be a guess.
                val unanswered = if (last == null) null else state(hasRows = false).body as? SheetListState.Body.Failed
                return unanswered?.let { failed(it, total, project, language) }
                    ?: BranchSheet(rows, total, SheetListState(SheetListState.Body.Empty))
            }
            val lastRow = when {
                rows.isEmpty() || (isSearching && isAskingForQuery) -> SheetListState.LastRow.Loading
                // Before the ring of the next page: that one comes from the phone, whatever this row says.
                last is SheetListState.LastRow.Failed && failure?.kind != SheetListFailure.Kind.SIGN_IN ->
                    SheetListState.LastRow.Failed(UeWords.couldnt(language.t("load more", "加载更多"), language))
                last != null -> last
                rows.size > shown -> SheetListState.LastRow.Loading
                isSearching || needsNoComputer || all.size < 2 -> null
                else -> SheetListState.LastRow.Note(UeWords.allBranches(all.size, language))
            }
            return BranchSheet(rows, total, base.copy(lastRow = lastRow))
        }

        private fun failed(body: SheetListState.Body.Failed, total: Int?, project: ProjectWorkspace, language: AppLanguage): BranchSheet {
            val message = sentence(body.message, language) + language.t(" ", "") + UeWords.startOn(project.defaultBranchName, language)
            return BranchSheet(emptyList(), total, SheetListState(body.copy(message = message)))
        }

        /**
         * Whether what was typed is worth a question. The computer sends its whole list, so one that has just come already
         * has the answer. After a load that failed there is Retry.
         *
         * @param fetchedAtEpochMs when the stored list came, `null` or 0 without one.
         */
        public fun asksForQuery(fitsSomething: Boolean, fetchedAtEpochMs: Long?, hasFailed: Boolean, nowMs: Long): Boolean {
            if (hasFailed) return false
            val fetchedAt = fetchedAtEpochMs?.takeIf { it > 0 } ?: return true
            val fresh = if (fitsSomething) RepoBranchesSnapshot.DEFAULT_CACHE_FRESH_TTL_MS else RepoBranchesSnapshot.NO_MATCH_FRESH_TTL_MS
            return nowMs - fetchedAt >= fresh
        }

        /**
         * How many rows to show once row [lastVisible] (from 0) is on screen: one page more, ten rows before the end.
         * The answer counts from what is shown now, so a fast scroll can't ask for a page twice.
         */
        public fun nextShown(shown: Int, total: Int, lastVisible: Int): Int =
            if (shown < total && lastVisible >= shown - RepoBranchesSnapshot.CLIENT_PREFETCH_THRESHOLD) {
                minOf(total, shown + RepoBranchesSnapshot.CLIENT_PAGE_SIZE)
            } else {
                shown
            }

        /** Without a query: the prefix is quiet, the name is ink. With one: what was typed stands out, the rest is quiet. */
        public fun nameParts(name: String, query: String): List<NamePart> {
            val typed = query.trim()
            if (typed.isNotEmpty() && name.contains(typed, ignoreCase = true)) {
                return buildList {
                    var from = 0
                    while (from < name.length) {
                        val at = name.indexOf(typed, from, ignoreCase = true)
                        if (at != from) add(NamePart(name.substring(from, if (at < 0) name.length else at), NamePart.Look.QUIET))
                        if (at < 0) break
                        from = at + typed.length
                        add(NamePart(name.substring(at, from), NamePart.Look.MATCH))
                    }
                }
            }
            val prefix = RepoBranchInfo(name).prefixSegment ?: return listOf(NamePart(name, NamePart.Look.INK))
            return listOf(NamePart(prefix, NamePart.Look.QUIET), NamePart(name.removePrefix(prefix), NamePart.Look.INK))
        }

        /** Only to draw it: lets a line end after `/`, `-`, `_` and `.`. Read aloud, copy and test the name itself. */
        public fun breakable(text: String): String = text.replace(lineMayEndAfter) { it.value + ZERO_WIDTH_SPACE }

        /**
         * The time at the right, made from the age the computer sent when it was asked ([fetchedAtEpochMs], 0: unknown).
         * An age it doesn't know stays as it came. `null`: the computer sent none.
         */
        public fun time(
            branch: RepoBranchInfo,
            fetchedAtEpochMs: Long,
            nowMs: Long,
            utcOffsetSeconds: Int,
            language: AppLanguage,
            style: UeTime.Style = UeTime.Style.ROW,
        ): String? {
            val label = branch.lastCommitAgeLabel?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val asked = fetchedAtEpochMs.takeIf { it > 0 } ?: nowMs
            val seconds = ageSeconds(label) ?: return label
            return UeTime.ago(asked - seconds * 1_000, nowMs, utcOffsetSeconds, language, style)
        }

        /** 12m, 5h, 3d, 2w, 1mo, 1y, now. A month counts 30 days, a year 365. */
        private fun ageSeconds(label: String): Long? {
            if (label == "now" || label == "just now") return 0
            val (count, unit) = age.matchEntire(label)?.destructured ?: return null
            val each = when (unit) {
                "s" -> 1L
                "m" -> 60L
                "h" -> 3_600L
                "d" -> 86_400L
                "w" -> 7 * 86_400L
                "mo" -> 30 * 86_400L
                else -> 365 * 86_400L
            }
            return count.toLong() * each
        }

        /** The names a project remembers count as stored; its default branch alone says nothing. */
        private fun stored(project: ProjectWorkspace, snapshot: RepoBranchesSnapshot?): List<RepoBranchInfo> {
            snapshot?.orderedBranches(project.defaultBranchName)?.takeIf { it.isNotEmpty() }?.let { return it }
            val names = project.selectableBranchOptions - ProjectWorkspace.NEW_WORKTREE_OPTION
            if (names.size < 2) return emptyList()
            return names.map { RepoBranchInfo(it, isCurrentBranch = it == project.defaultBranchName) }
        }

        private fun matching(branches: List<RepoBranchInfo>, query: String): List<RepoBranchInfo> {
            val typed = query.trim()
            if (typed.isEmpty()) return branches
            return branches.filter {
                it.name.contains(typed, ignoreCase = true) || it.displayWorktreePath?.contains(typed, ignoreCase = true) == true
            }
        }

        private fun sentence(text: String, language: AppLanguage): String =
            if (text.isEmpty() || text.last() in ".!?。！？") text else text + language.t(".", "。")

        private const val ZERO_WIDTH_SPACE = "\u200B"
        private val lineMayEndAfter = Regex("[/_.-](?=.)")
        private val age = Regex("""(\d{1,6})\s?(mo|[smhdwy])(?: ago)?""")
    }
}
