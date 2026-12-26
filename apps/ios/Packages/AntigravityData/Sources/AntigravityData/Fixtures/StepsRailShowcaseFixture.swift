import Foundation

/// Steps v4 showcase modes mirroring the official design boards (`v2-ios-steps-rail-*.png`).
public enum StepsRailShowcaseMode: String, Sendable {
    case running
    case done
    case open
    case waiting
}

extension AntigravitySessionStore {
    /// Deterministic offline Steps v4 showcase fixture (`pocketion://verify/steps-rail-*`) for
    /// side-by-side visual verification against `docs/ue/ios/v2-ios-steps-rail-*.png`.
    public static func makeStepsRailVerificationStore(mode: StepsRailShowcaseMode) -> AntigravitySessionStore {
        let store = makeESDDVerificationStore()
        let cid = "steps-rail-\(mode.rawValue)"
        let now = madeUpNow
        let ws = "file:///Users/dev/code/ledger-svc"
        var steps: [CascadeStep] = []

        switch mode {
        case .running:
            let turnStart = now.addingTimeInterval(-1930) // 32:10
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 0,
                    type: .userInput,
                    status: .done,
                    createdAt: turnStart.addingTimeInterval(-20),
                    userInput: "Add a token-bucket limiter to POST /transfers."
                )
            )
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 1,
                    type: .plannerResponse,
                    status: .done,
                    createdAt: turnStart.addingTimeInterval(-10),
                    plannerResponse: PlannerResponsePayload(
                        response: "Found it: two goroutines refill the same bucket. Fixing the lock order, then I’ll push and open the PR."
                    )
                )
            )
            // 76 earlier steps -> first rail item: ○ 76 earlier steps ›
            for i in 2...77 {
                steps.append(
                    CascadeStep(
                        cascadeId: cid,
                        stepIndex: i,
                        type: .viewFile,
                        status: .done,
                        createdAt: turnStart.addingTimeInterval(Double(i)),
                        viewFile: ViewFilePayload(fileUri: "\(ws)/internal/ratelimit/probe_\(i).go", startLine: 1, endLine: 40)
                    )
                )
            }
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 78,
                    type: .plannerResponse,
                    status: .done,
                    createdAt: now.addingTimeInterval(-36),
                    plannerResponse: PlannerResponsePayload(
                        response: "",
                        thinking: "Checked goroutine refill lock acquisition order across bucket and router."
                    ),
                    completedAt: now.addingTimeInterval(-30)
                )
            )
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 79,
                    type: .runCommand,
                    status: .done,
                    createdAt: now.addingTimeInterval(-28),
                    runCommand: RunCommandPayload(
                        commandId: "cmd-fail-79",
                        commandLine: "go test ./internal/ratelimit",
                        cwd: "/Users/dev/code/ledger-svc",
                        exitCode: 1,
                        outputPreview: "--- FAIL: TestBucketConcurrentRefill (0.04s)\n    bucket_test.go:84: data race detected",
                        durationMs: 1200
                    )
                )
            )
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 80,
                    type: .viewFile,
                    status: .done,
                    createdAt: now.addingTimeInterval(-24),
                    viewFile: ViewFilePayload(fileUri: "file:///tmp/test-output.log", startLine: 1, endLine: 40),
                    toolSummary: "Read the test output"
                )
            )
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 81,
                    type: .codeAction,
                    status: .done,
                    createdAt: now.addingTimeInterval(-20),
                    codeAction: CodeActionPayload(
                        targetFileUri: "\(ws)/internal/ratelimit/bucket.go",
                        description: "Fix lock order",
                        additions: 8,
                        deletions: 2
                    )
                )
            )
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 82,
                    type: .runCommand,
                    status: .done,
                    createdAt: now.addingTimeInterval(-16),
                    runCommand: RunCommandPayload(
                        commandId: "cmd-race-82",
                        commandLine: "go test -race ./...",
                        cwd: "/Users/dev/code/ledger-svc",
                        exitCode: 0,
                        outputPreview: "ok ledger-svc/internal/ratelimit 1.204s\nok ledger-svc/internal/router 0.388s",
                        durationMs: 1600,
                        summary: "the race tests"
                    )
                )
            )
            // Explored 4 files · 1 search (single summary row so all 8 spec rows fit in the newest-8 window)
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 83,
                    type: .generic,
                    status: .done,
                    createdAt: now.addingTimeInterval(-10),
                    toolSummary: "Explored 4 files · 1 search"
                )
            )
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 84,
                    type: .runCommand,
                    status: .done,
                    createdAt: now.addingTimeInterval(-5),
                    runCommand: RunCommandPayload(
                        commandId: "cmd-push-84",
                        commandLine: "git push -u origin feat/rate-limiter",
                        cwd: "/Users/dev/code/ledger-svc",
                        exitCode: 0,
                        outputPreview: "To github.com:demo/ledger-svc.git\n * [new branch] feat/rate-limiter -> feat/rate-limiter",
                        durationMs: 900,
                        summary: "Pushed feat/rate-limiter"
                    )
                )
            )
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 85,
                    type: .viewFile,
                    status: .inProgress,
                    createdAt: now.addingTimeInterval(-1),
                    viewFile: ViewFilePayload(fileUri: "\(ws)/internal/ratelimit/bucket_test.go", startLine: 1, endLine: 120)
                )
            )

        case .done, .open:
            let turnStart = now.addingTimeInterval(-5400) // 1h 30m
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 0,
                    type: .userInput,
                    status: .done,
                    createdAt: turnStart.addingTimeInterval(-10),
                    userInput: "Add a token-bucket limiter to POST /transfers."
                )
            )
            // 78 earlier steps (5 edits + 10 commands + 63 reads) so total = 6 edits, 12 commands
            for i in 1...78 {
                if i <= 5 {
                    steps.append(
                        CascadeStep(
                            cascadeId: cid,
                            stepIndex: i,
                            type: .codeAction,
                            status: .done,
                            createdAt: turnStart.addingTimeInterval(Double(i * 40)),
                            codeAction: CodeActionPayload(
                                targetFileUri: "\(ws)/internal/ratelimit/part_\(i).go",
                                description: "Edit",
                                additions: 6,
                                deletions: 1
                            )
                        )
                    )
                } else if i <= 15 {
                    steps.append(
                        CascadeStep(
                            cascadeId: cid,
                            stepIndex: i,
                            type: .runCommand,
                            status: .done,
                            createdAt: turnStart.addingTimeInterval(Double(i * 40)),
                            runCommand: RunCommandPayload(
                                commandId: "cmd-early-\(i)",
                                commandLine: "go test ./...",
                                cwd: "/Users/dev/code/ledger-svc",
                                exitCode: 0,
                                durationMs: 500
                            )
                        )
                    )
                } else {
                    steps.append(
                        CascadeStep(
                            cascadeId: cid,
                            stepIndex: i,
                            type: .viewFile,
                            status: .done,
                            createdAt: turnStart.addingTimeInterval(Double(i * 40)),
                            viewFile: ViewFilePayload(fileUri: "\(ws)/internal/ratelimit/file_\(i).go", startLine: 1, endLine: 40)
                        )
                    )
                }
            }
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 79,
                    type: .codeAction,
                    status: .done,
                    createdAt: now.addingTimeInterval(-40),
                    codeAction: CodeActionPayload(
                        targetFileUri: "\(ws)/internal/ratelimit/bucket.go",
                        description: "Fix lock order",
                        additions: 8,
                        deletions: 2
                    )
                )
            )
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 80,
                    type: .runCommand,
                    status: .done,
                    createdAt: now.addingTimeInterval(-30),
                    runCommand: RunCommandPayload(
                        commandId: "cmd-race-open-80",
                        commandLine: "go test -race ./...",
                        cwd: "/Users/dev/code/ledger-svc",
                        exitCode: 0,
                        outputPreview: "ok ledger-svc/internal/ratelimit 1.204s\nok ledger-svc/internal/router 0.388s",
                        durationMs: 1600,
                        summary: "the race tests"
                    )
                )
            )
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 81,
                    type: .runCommand,
                    status: .done,
                    createdAt: now.addingTimeInterval(-20),
                    runCommand: RunCommandPayload(
                        commandId: "cmd-pr-81",
                        commandLine: "gh pr create --title 'Add rate limiter'",
                        cwd: "/Users/dev/code/ledger-svc",
                        exitCode: 0,
                        durationMs: 800,
                        summary: "Opened PR #42 on GitHub"
                    )
                )
            )
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 82,
                    type: .generic,
                    status: .done,
                    createdAt: now.addingTimeInterval(-10),
                    completedAt: now,
                    toolSummary: "Watched CI for PR #42 · passed"
                )
            )
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 83,
                    type: .plannerResponse,
                    status: .done,
                    createdAt: now,
                    plannerResponse: PlannerResponsePayload(
                        response: "All checks on PR #42 passed. Merged it into main and synced the local branch."
                    )
                )
            )

        case .waiting:
            let turnStart = now.addingTimeInterval(-180)
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 0,
                    type: .userInput,
                    status: .done,
                    createdAt: turnStart.addingTimeInterval(-10),
                    userInput: "Add a token-bucket limiter and load test staging."
                )
            )
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 1,
                    type: .plannerResponse,
                    status: .done,
                    createdAt: turnStart,
                    plannerResponse: PlannerResponsePayload(
                        response: "Tests pass. Next I’ll load test staging."
                    )
                )
            )
            for i in 2...13 {
                steps.append(
                    CascadeStep(
                        cascadeId: cid,
                        stepIndex: i,
                        type: .viewFile,
                        status: .done,
                        createdAt: turnStart.addingTimeInterval(Double(i * 4)),
                        viewFile: ViewFilePayload(fileUri: "\(ws)/internal/ratelimit/check_\(i).go", startLine: 1, endLine: 40)
                    )
                )
            }
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 14,
                    type: .codeAction,
                    status: .done,
                    createdAt: now.addingTimeInterval(-25),
                    codeAction: CodeActionPayload(
                        targetFileUri: "\(ws)/internal/ratelimit/ratelimit.go",
                        description: "Add limiter",
                        additions: 24,
                        deletions: 3
                    )
                )
            )
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 15,
                    type: .runCommand,
                    status: .done,
                    createdAt: now.addingTimeInterval(-18),
                    runCommand: RunCommandPayload(
                        commandId: "cmd-unit-15",
                        commandLine: "go test ./internal/...",
                        cwd: "/Users/dev/code/ledger-svc",
                        exitCode: 0,
                        durationMs: 1100,
                        summary: "the unit tests"
                    )
                )
            )
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 16,
                    type: .runCommand,
                    status: .cancelled,
                    createdAt: now.addingTimeInterval(-10),
                    runCommand: RunCommandPayload(
                        commandId: "cmd-skip-16",
                        commandLine: "go test -bench=.",
                        cwd: "/Users/dev/code/ledger-svc",
                        summary: "Benchmark the old limiter"
                    )
                )
            )
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 17,
                    type: .runCommand,
                    status: .waiting,
                    createdAt: now.addingTimeInterval(-2),
                    runCommand: RunCommandPayload(
                        commandId: "cmd-load-17",
                        commandLine: "vegeta attack -rate=2000/s",
                        cwd: "/Users/dev/code/ledger-svc"
                    ),
                    requestedInteraction: RequestedInteraction(
                        kind: .runCommand,
                        rawSummary: "Run load test against staging"
                    )
                )
            )
        }

        let summaryStatus: CortexStepStatus = {
            switch mode {
            case .running: return .inProgress
            case .waiting: return .waiting
            case .done, .open: return .done
            }
        }()

        let summary = CascadeSummary(
            cascadeId: cid,
            title: "Add rate limiter",
            projectSlug: "ledger-svc",
            workspaceUri: ws,
            status: summaryStatus,
            stepCount: steps.count,
            currentStepIndex: steps.count,
            totalSteps: steps.count,
            updatedAt: now,
            statusSubtitle: mode == .running ? "Running" : "Done",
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

        if mode == .open {
            store.expandedEvidenceGroupIds.insert("\(cid)-group-1")
            store.expandedTerminalStepIds.insert("\(cid)-80")
        }
        return store
    }
}
