import Foundation

/// Tables as the design boards show them.
public enum TablesShowcaseMode: String, Sendable {
    /// One name for several rows (`v2-ios-table-groups`).
    case groups
    /// Eight columns (`v2-ios-rich-table`, `v2-ios-table-full`).
    case wide
    /// Names that wrap, and names of several rows over a table that moves ("tables" in `v2-ds-chat-render`). What is above
    /// is longer than the screen, so the tables can be scrolled away.
    case names
}

extension AntigravitySessionStore {
    /// Deterministic offline conversation with tables (`pocketion://verify/table-*`), in the phone's language.
    public static func makeTablesVerificationStore(mode: TablesShowcaseMode) -> AntigravitySessionStore {
        let store = makeESDDVerificationStore()
        let cid = "table-\(mode.rawValue)"
        let now = madeUpNow
        let isChinese = Locale.preferredLanguages.first?.hasPrefix("zh") == true
        let turns = TablesShowcaseText.earlier(mode) + [TablesShowcaseText.turn(mode, isChinese: isChinese)]

        let steps = turns.enumerated().flatMap { index, turn in
            let asked = now.addingTimeInterval(Double(index - turns.count) * 60)
            return [
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: index * 2,
                    type: .userInput,
                    status: .done,
                    createdAt: asked,
                    userInput: turn.question
                ),
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: index * 2 + 1,
                    type: .plannerResponse,
                    status: .done,
                    createdAt: asked.addingTimeInterval(20),
                    plannerResponse: PlannerResponsePayload(response: turn.reply)
                ),
            ]
        }
        let summary = CascadeSummary(
            cascadeId: cid,
            title: "Load test",
            projectSlug: "ledger-svc",
            workspaceUri: "file:///Users/dev/code/ledger-svc",
            status: .done,
            stepCount: steps.count,
            currentStepIndex: steps.count,
            totalSteps: steps.count,
            updatedAt: now,
            statusSubtitle: "Done",
            isUnread: false,
            originInstanceUuid: store.activeHost.instanceId,
            originHostName: store.activeHost.hostname,
            hasResolvedTitle: true
        )
        store.summaries.insert(summary, at: 0)
        store.stepsByCascadeId[cid] = steps
        store.confirmedServerStepsByCascadeId[cid] = steps
        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)
        store.currentRoute = .chatAndComposer
        return store
    }
}

private enum TablesShowcaseText {
    typealias Turn = (question: String, reply: String)

    static func earlier(_ mode: TablesShowcaseMode) -> [Turn] {
        guard mode == .names else { return [] }
        let steps = (1...40).map { "\($0). Request \($0) waits for its token and is counted" }
        return [("What does the load test do?", steps.joined(separator: "\n"))]
    }

    static func turn(_ mode: TablesShowcaseMode, isChinese: Bool) -> Turn {
        switch mode {
        case .groups: return isChinese ? groupsChinese : groups
        case .wide: return isChinese ? wideChinese : wide
        case .names: return names
        }
    }

    private static let groups = (
        "How much did the cleanup bring?",
        """
        Smaller or faster in every check:

        | Area | Check | Before | Now | Change |
        |---|---|---:|---:|---:|
        | Build | Image size | 412 MB | 286 MB | −31% |
        | | Cold start, first request | 1.9 s | 0.9 s | −53% |
        | Load | p99 at `2000/s` | 4.8 ms | 3.1 ms | −35% |
        | | Refused (`429`) | 212 | 18 | −92% |
        | Code | Lines (`code_lines`) | 48,210 | 41,960 | −13% |
        | | Never called (`deadcode`) | 37 | 4 | −89% |

        Shall I write it up for the PR?
        """
    )

    private static let groupsChinese = (
        "这次清理带来了多少提升？",
        """
        每一项都更小或更快：

        | 区域 | 检查项 | 之前 | 现在 | 变化 |
        |---|---|---:|---:|---:|
        | 构建 | 镜像大小 | 412 MB | 286 MB | −31% |
        | | 冷启动，第一个请求 | 1.9 s | 0.9 s | −53% |
        | 负载 | `2000/s` 时的 p99 | 4.8 ms | 3.1 ms | −35% |
        | | 被拒绝（`429`） | 212 | 18 | −92% |
        | 代码 | 行数（`code_lines`） | 48,210 | 41,960 | −13% |
        | | 从未调用（`deadcode`） | 37 | 4 | −89% |

        要我写进 PR 吗？
        """
    )

    private static let wideRows = """
        | acme | 2,000/s | 400 | 1.2 ms | 2.6 ms | 3.1 ms | 0.4% | 0 |
        | globex | 500/s | 100 | 1.0 ms | 1.9 ms | 2.4 ms | 0.1% | 0 |
        | initech | 200/s | 50 | 0.9 ms | 1.7 ms | 2.2 ms | 0% | 2 |
        | umbrella | 200/s | 50 | 0.9 ms | 1.6 ms | 2.1 ms | 0% | 0 |
        """

    private static let wide = (
        "Compare all tenants.",
        """
        Everyone stays under 5 ms. acme is the closest to the limit.

        | Tenant | Rate | Burst | p50 | p95 | p99 | 429s | Errors |
        |---|---:|---:|---:|---:|---:|---:|---:|
        \(wideRows)

        initech has two errors, both from the same client.
        """
    )

    private static let wideChinese = (
        "对比所有租户。",
        """
        全部低于 5 ms，acme 最接近上限。

        | 租户 | 速率 | 突发 | p50 | p95 | p99 | 429 | 错误 |
        |---|---:|---:|---:|---:|---:|---:|---:|
        \(wideRows)

        initech 有两个错误，来自同一个客户端。
        """
    )

    private static let names = (
        "And the start times?",
        """
        | Case | v0.3 | v0.4 | v0.5 | v0.6 | Goal |
        |---|---|---|---|---|---|
        | Cold start, one request | 412 ms | 388 ms | 301 ms | 244 ms | 250 ms |
        | `limiter_test.go` with `-race` and `-count=20` | 1.9 s | 1.7 s | 1.2 s | 0.9 s | 1.0 s |

        | Tenant | Day | Rate | Burst | p50 | p95 | p99 | Errors |
        |---|---|---:|---:|---:|---:|---:|---:|
        | acme | Monday | 2,000/s | 400 | 1.2 ms | 2.6 ms | 3.1 ms | 0 |
        | | Tuesday | 1,800/s | 400 | 1.1 ms | 2.4 ms | 2.9 ms | 0 |
        | globex | Monday | 500/s | 100 | 1.0 ms | 1.9 ms | 2.4 ms | 0 |
        | | Tuesday | 450/s | 100 | 0.9 ms | 1.8 ms | 2.2 ms | 2 |
        """
    )
}
