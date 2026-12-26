import Foundation

/// What the Branch sheet shows (`v2-ds-branch`). Kotlin has the same rules in `BranchSheet.kt`.
/// The stored rows show at once, a refresh changes them quietly, and New worktree works in every state.
public struct BranchSheet: Sendable, Equatable {
    /// A piece of a branch name and how it is drawn. The pieces together are the name.
    public struct NamePart: Sendable, Equatable {
        public enum Look: Sendable, Equatable {
            case ink
            /// Second colour.
            case quiet
            /// Ink, semibold.
            case match
        }

        public let text: String
        public let look: Look

        public init(_ text: String, _ look: Look) {
            self.text = text
            self.look = look
        }
    }

    /// Every branch that fits the query. Show the first `shown` of them, see `nextShown`.
    public let rows: [RepoBranchInfo]
    /// For "Search 214 branches". `nil` while nobody has counted them: "Search branches".
    public let total: Int?
    public let list: SheetListState

    /// - Parameters:
    ///   - snapshot: what the computer sent last, this time or before.
    ///   - needsNoComputer: a Cloud project, or a verification run: there is nothing to load.
    ///   - shown: how many rows the list shows now.
    ///   - firstLoadEnded: the load that opening the sheet started has ended, well or not. `false` from the first frame on.
    ///   - isRetrying: Retry was tapped and hasn't ended.
    ///   - isAskingForQuery: the computer was asked because of the query and hasn't answered.
    ///   - failure: how the last load ended. Keep it until the next one has ended.
    ///   - isPhoneOffline: signing in is no way out then, so the sheet says "offline" also after a rejected sign-in.
    public static func of(
        project: ProjectWorkspace,
        snapshot: RepoBranchesSnapshot?,
        needsNoComputer: Bool,
        query: String,
        shown: Int,
        firstLoadEnded: Bool,
        isRetrying: Bool,
        isAskingForQuery: Bool,
        isOffline: Bool,
        failure: SheetListFailure?,
        computer: String,
        language: AppLanguage,
        isPhoneOffline: Bool = false
    ) -> BranchSheet {
        let stored = stored(project, snapshot)
        // Without an answer there is always one branch to start on. It isn't a list yet.
        let all = stored.isEmpty ? [RepoBranchInfo(name: project.defaultBranchName, isCurrentBranch: true)] : stored
        let hasRows = !stored.isEmpty || needsNoComputer
            || (firstLoadEnded && !isRetrying && !isOffline && failure == nil)
        func state(hasRows: Bool) -> SheetListState {
            SheetListState.of(
                hasRows: hasRows,
                isLoading: isRetrying || (!firstLoadEnded && !isOffline),
                isOffline: isOffline && !needsNoComputer,
                failure: needsNoComputer ? nil : failure,
                what: language.t("load branches", "加载分支"),
                computer: computer,
                language: language,
                isPhoneOffline: isPhoneOffline && !needsNoComputer
            )
        }
        let base = state(hasRows: hasRows)
        let total = hasRows ? all.count : nil
        if let failed = failed(base.body, total, project, language) { return failed }
        guard base.body == .content else { return BranchSheet(rows: [], total: total, list: base) }

        let rows = matching(all, query)
        let isSearching = !trimmed(query).isEmpty
        if rows.isEmpty, !isRetrying, !(isSearching && isAskingForQuery) {
            // Only what the phone has was searched. The computer may know one that fits, so "no matches" would be a guess.
            let unanswered = base.lastRow == nil ? nil : failed(state(hasRows: false).body, total, project, language)
            return unanswered ?? BranchSheet(rows: rows, total: total, list: SheetListState(body: .empty))
        }
        let lastRow: SheetListState.LastRow? = if rows.isEmpty || (isSearching && isAskingForQuery) {
            .loading
        } else if case .failed = base.lastRow, failure?.kind != .signIn {
            // Before the ring of the next page: that one comes from the phone, whatever this row says.
            .failed(PocketIonWords.couldnt(language.t("load more", "加载更多"), language))
        } else if let last = base.lastRow {
            last
        } else if rows.count > shown {
            .loading
        } else if isSearching || needsNoComputer || all.count < 2 {
            nil
        } else {
            .note(PocketIonWords.allBranches(all.count, language))
        }
        return BranchSheet(rows: rows, total: total, list: SheetListState(body: .content, lastRow: lastRow))
    }

    private static func failed(
        _ body: SheetListState.Body, _ total: Int?, _ project: ProjectWorkspace, _ language: AppLanguage
    ) -> BranchSheet? {
        guard case .failed(let title, let why) = body else { return nil }
        let message = sentence(why, language) + language.t(" ", "")
            + PocketIonWords.startOn(project.defaultBranchName, language)
        return BranchSheet(rows: [], total: total, list: SheetListState(body: .failed(title: title, message: message)))
    }

    /// Whether what was typed is worth a question. The computer sends its whole list, so one that has just come already
    /// has the answer. After a load that failed there is Retry.
    public static func asksForQuery(
        fitsSomething: Bool, fetchedAt: Date?, hasFailed: Bool, now: Date = Date()
    ) -> Bool {
        guard !hasFailed else { return false }
        guard let fetchedAt, fetchedAt.timeIntervalSince1970 > 0 else { return true }
        let fresh = fitsSomething ? RepoBranchesSnapshot.defaultCacheFreshTTL : RepoBranchesSnapshot.noMatchFreshTTL
        return now.timeIntervalSince(fetchedAt) >= fresh
    }

    /// How many rows to show once row `lastVisible` (from 0) is on screen: one page more, ten rows before the end.
    /// The answer counts from what is shown now, so a fast scroll can't ask for a page twice.
    public static func nextShown(shown: Int, total: Int, lastVisible: Int) -> Int {
        guard shown < total, lastVisible >= shown - RepoBranchesSnapshot.clientPrefetchThreshold else { return shown }
        return min(total, shown + RepoBranchesSnapshot.clientPageSize)
    }

    /// Without a query: the prefix is quiet, the name is ink. With one: what was typed stands out, the rest is quiet.
    public static func nameParts(_ name: String, query: String) -> [NamePart] {
        let typed = trimmed(query)
        guard !typed.isEmpty, range(of: typed, in: name) != nil else {
            guard let prefix = RepoBranchInfo(name: name).prefixSegment else { return [NamePart(name, .ink)] }
            return [NamePart(prefix, .quiet), NamePart(String(name.dropFirst(prefix.count)), .ink)]
        }
        var parts: [NamePart] = []
        var rest = name[...]
        while let found = range(of: typed, in: rest) {
            if found.lowerBound > rest.startIndex {
                parts.append(NamePart(String(rest[..<found.lowerBound]), .quiet))
            }
            parts.append(NamePart(String(rest[found]), .match))
            rest = rest[found.upperBound...]
        }
        return rest.isEmpty ? parts : parts + [NamePart(String(rest), .quiet)]
    }

    /// Only to draw it: lets a line end after `/`, `-`, `_` and `.`. Read aloud, copy and test the name itself.
    public static func breakable(_ text: String) -> String {
        guard let last = text.last else { return text }
        return text.dropLast().reduce(into: "") { drawn, letter in
            drawn.append(letter)
            if "/-_.".contains(letter) { drawn.append(zeroWidthSpace) }
        } + String(last)
    }

    /// The time at the right, made from the age the computer sent when it was asked (`fetchedAt`, 1970: unknown).
    /// An age it doesn't know stays as it came. `nil`: the computer sent none.
    public static func time(
        _ branch: RepoBranchInfo,
        fetchedAt: Date,
        now: Date = Date(),
        timeZone: TimeZone = .current,
        style: PocketIonTime.Style = .row,
        _ language: AppLanguage
    ) -> String? {
        let label = trimmed(branch.lastCommitAgeLabel ?? "")
        guard !label.isEmpty else { return nil }
        guard let seconds = ageSeconds(label) else { return label }
        let asked = fetchedAt.timeIntervalSince1970 > 0 ? fetchedAt : now
        return PocketIonTime.ago(
            asked.addingTimeInterval(-TimeInterval(seconds)), now: now, timeZone: timeZone, style: style, language
        )
    }

    /// 12m, 5h, 3d, 2w, 1mo, 1y, now. A month counts 30 days, a year 365.
    private static func ageSeconds(_ label: String) -> Int? {
        if label == "now" || label == "just now" { return 0 }
        guard let match = label.wholeMatch(of: /([0-9]{1,6})\s?(mo|[smhdwy])(?: ago)?/), let count = Int(match.1) else {
            return nil
        }
        let each = switch match.2 {
        case "s": 1
        case "m": 60
        case "h": 3_600
        case "d": 86_400
        case "w": 7 * 86_400
        case "mo": 30 * 86_400
        default: 365 * 86_400
        }
        return count * each
    }

    /// The names a project remembers count as stored; its default branch alone says nothing.
    private static func stored(_ project: ProjectWorkspace, _ snapshot: RepoBranchesSnapshot?) -> [RepoBranchInfo] {
        if let sent = snapshot?.orderedBranches(defaultBranchHint: project.defaultBranchName), !sent.isEmpty {
            return sent
        }
        let names = project.selectableBranchOptions.filter { $0 != ProjectWorkspace.newWorktreeOptionKey }
        guard names.count > 1 else { return [] }
        return names.map { RepoBranchInfo(name: $0, isCurrentBranch: $0 == project.defaultBranchName) }
    }

    private static func matching(_ branches: [RepoBranchInfo], _ query: String) -> [RepoBranchInfo] {
        let typed = trimmed(query)
        guard !typed.isEmpty else { return branches }
        return branches.filter { branch in
            range(of: typed, in: branch.name) != nil
                || branch.displayWorktreePath.map { range(of: typed, in: $0) != nil } == true
        }
    }

    private static func range(of typed: String, in text: some StringProtocol) -> Range<String.Index>? {
        text.range(of: typed, options: [.caseInsensitive, .literal])
    }

    private static func sentence(_ text: String, _ language: AppLanguage) -> String {
        guard let last = text.last, !".!?。！？".contains(last) else { return text }
        return text + language.t(".", "。")
    }

    private static func trimmed(_ text: String) -> String {
        text.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static let zeroWidthSpace: Character = "\u{200B}"
}
