import XCTest
@testable import AntigravityData

final class StepDisplayPathFormatterTests: XCTestCase {

    func testCleanDisplayPathMakesWorkspaceFilesRelative() {
        let workspace = "file:///Users/dev/code/sample-svc"
        let result = StepDisplayPathFormatter.cleanDisplayPath(
            "file:///Users/dev/code/sample-svc/internal/middleware/ratelimit.go",
            workspacePath: workspace
        )
        XCTAssertEqual(result, "internal/middleware/ratelimit.go")
        XCTAssertFalse(result.contains("file://"))
        XCTAssertFalse(result.contains("/Users/dev"))
    }

    func testCleanDisplayPathCollapsesHomeOutsideWorkspace() {
        let workspace = "/Users/dev/code/sample-svc"
        let result = StepDisplayPathFormatter.cleanDisplayPath(
            "file:///Users/dev/.instruments-mcp/traces/profile-1797.trace",
            workspacePath: workspace
        )
        XCTAssertEqual(result, "~/.instruments-mcp/traces/profile-1797.trace")
        XCTAssertFalse(result.contains("file://"))
        XCTAssertFalse(result.contains("/Users/dev"))
    }

    func testCleanDisplayPathHandlesLinuxHomeAndPercentEncoding() {
        let result = StepDisplayPathFormatter.cleanDisplayPath(
            "file:///home/alex/My%20Projects/notes.md",
            workspacePath: nil
        )
        XCTAssertEqual(result, "~/My Projects/notes.md")
    }

    func testParsesAndFormatsAgentBrainStepFiles() {
        let uri = "file:///Users/dev/.gemini/antigravity/brain/3c61a2a6-9d89-4e11-a001-000000000001/.system_generated/steps/52/output.txt"
        let parsed = StepDisplayPathFormatter.parseAgentStepFile(uri)
        XCTAssertEqual(parsed, AgentStepFileReference(fileName: "output.txt", stepNumber: 52))

        XCTAssertEqual(
            StepDisplayPathFormatter.formatAgentStepFileLabel(uri, isChinese: false),
            "Read an earlier command’s output"
        )
        XCTAssertEqual(
            StepDisplayPathFormatter.formatAgentStepFileLabel(uri, isChinese: true),
            "读取之前命令的输出"
        )

        let parts = StepDisplayPathFormatter.formatReadStepParts(
            uri: uri,
            fallbackFileName: "output.txt",
            workspacePath: "/Users/dev/code/sample-svc",
            isChinese: false
        )
        XCTAssertEqual(parts.verb, "Read")
        XCTAssertEqual(parts.object, "an earlier command’s output")
        XCTAssertNil(parts.metaSuffix)
        XCTAssertTrue(parts.isAgentStepFile)
    }

    func testParseAgentStepFileDoesNotCrashOnShortPathsNearBrainDirectory() {
        let nonStepBrainPaths = [
            "file:///Users/dev/.gemini/antigravity/brain",
            "file:///Users/dev/.gemini/antigravity/brain/abc-123",
            "file:///Users/dev/.gemini/antigravity/brain/abc-123/implementation_plan.md",
            "file:///Users/dev/.gemini/antigravity/brain/abc-123/steps/52",
            "file:///Users/dev/code/sample-svc/brain/index.swift",
        ]
        for path in nonStepBrainPaths {
            XCTAssertNil(StepDisplayPathFormatter.parseAgentStepFile(path), "Expected nil for \(path)")
            XCTAssertNil(StepDisplayPathFormatter.formatAgentStepFileLabel(path))
        }

        let planUri = "file:///Users/dev/.gemini/antigravity/brain/abc-123/implementation_plan.md"
        XCTAssertEqual(
            StepDisplayPathFormatter.sanitizeDisplayText(planUri, workspacePath: "/Users/dev/code/sample-svc"),
            "~/.gemini/antigravity/brain/abc-123/implementation_plan.md"
        )

        let planReadStep = CascadeStep(
            cascadeId: "cas-brain-plan",
            stepIndex: 1,
            type: .viewFile,
            status: .inProgress,
            viewFile: ViewFilePayload(fileUri: planUri)
        )
        XCTAssertEqual(
            planReadStep.stepSentence(workspacePath: "/Users/dev/code/sample-svc").text,
            "Reading implementation_plan.md"
        )

        XCTAssertEqual(
            StepDisplayPathFormatter.parseAgentStepFile("brain/abc-123/steps/52/output.txt"),
            AgentStepFileReference(fileName: "output.txt", stepNumber: 52)
        )
    }

    func testSanitizeDisplayTextRemovesRawFileUrlsAndHomePathsFromCommandsAndOutput() {
        let workspace = "/Users/dev/code/sample-svc"
        let cmd = "ls -la /Users/dev/.instruments-mcp/traces/profile-1797.trace"
        XCTAssertEqual(
            StepDisplayPathFormatter.sanitizeDisplayText(cmd, workspacePath: workspace),
            "ls -la ~/.instruments-mcp/traces/profile-1797.trace"
        )

        let rawUriSummary = "file:///Users/dev/.gemini/antigravity/brain/abc-123/steps/52/output.txt"
        XCTAssertEqual(
            StepDisplayPathFormatter.sanitizeDisplayText(rawUriSummary, workspacePath: workspace),
            "Read an earlier command’s output"
        )

        let mixed = "Opened file:///Users/dev/code/sample-svc/src/main.swift for inspection"
        XCTAssertEqual(
            StepDisplayPathFormatter.sanitizeDisplayText(mixed, workspacePath: workspace),
            "Opened src/main.swift for inspection"
        )
    }

    func testStepSentenceVerbsAndMonoFallback() {
        let workspace = "/Users/dev/code/sample-svc"

        let cmdWithSummary = CascadeStep(
            cascadeId: "cas-1",
            stepIndex: 1,
            type: .runCommand,
            status: .done,
            runCommand: RunCommandPayload(
                commandId: "cmd-1",
                commandLine: "go test -race ./...",
                cwd: workspace,
                summary: "the race tests for middleware"
            )
        )
        let cmdSentence = cmdWithSummary.stepSentence(workspacePath: workspace, isChinese: false)
        XCTAssertEqual(cmdSentence.text, "Ran the race tests for middleware")
        XCTAssertNil(cmdSentence.monoCommandFallback)
        XCTAssertEqual(
            cmdWithSummary.stepSentence(workspacePath: workspace, isChinese: true).text,
            "运行 the race tests for middleware"
        )

        let cmdNoSummary = CascadeStep(
            cascadeId: "cas-1",
            stepIndex: 2,
            type: .runCommand,
            status: .done,
            runCommand: RunCommandPayload(
                commandId: "cmd-2",
                commandLine: "ls -la /Users/dev/.traces/out.log",
                cwd: workspace
            )
        )
        let fallbackSentence = cmdNoSummary.stepSentence(workspacePath: workspace, isChinese: false)
        XCTAssertEqual(fallbackSentence.text, "Ran ls -la ~/.traces/out.log")
        XCTAssertEqual(fallbackSentence.monoCommandFallback, "ls -la ~/.traces/out.log")

        let editStep = CascadeStep(
            cascadeId: "cas-1",
            stepIndex: 3,
            type: .codeAction,
            status: .done,
            codeAction: CodeActionPayload(
                targetFileUri: "file:///Users/dev/code/sample-svc/internal/router.go",
                description: "Update router",
                additions: 12,
                deletions: 2
            )
        )
        XCTAssertEqual(editStep.stepSentence(workspacePath: workspace).text, "Edited router.go")
        XCTAssertEqual(editStep.stepSentence(workspacePath: workspace).verb, "Edited")
        XCTAssertEqual(editStep.stepSentence(workspacePath: workspace).objectText, "router.go")
        XCTAssertEqual(editStep.stepSentence(workspacePath: workspace, isChinese: true).text, "编辑 router.go")

        let brainReadStep = CascadeStep(
            cascadeId: "cas-1",
            stepIndex: 4,
            type: .viewFile,
            status: .done,
            viewFile: ViewFilePayload(
                fileUri: "file:///Users/dev/.gemini/antigravity/brain/abc-123/.system_generated/steps/52/output.txt"
            )
        )
        XCTAssertEqual(brainReadStep.stepSentence(workspacePath: workspace).text, "Read an earlier command’s output")
        XCTAssertEqual(brainReadStep.stepSentence(workspacePath: workspace, isChinese: true).text, "读取之前命令的输出")

        let listDirStep = CascadeStep(
            cascadeId: "cas-1",
            stepIndex: 5,
            type: .listDirectory,
            status: .done,
            viewFile: ViewFilePayload(fileUri: "file:///Users/dev/code/sample-svc/internal")
        )
        XCTAssertEqual(listDirStep.stepSentence(workspacePath: workspace).text, "Explored internal/")
        XCTAssertEqual(listDirStep.stepSentence(workspacePath: workspace, isChinese: true).text, "浏览 internal/")

        let searchStep = CascadeStep(
            cascadeId: "cas-1",
            stepIndex: 6,
            type: .search,
            status: .done,
            search: SearchPayload(query: "TestRetry", scopeDirectory: workspace, matchCount: 3)
        )
        XCTAssertEqual(searchStep.stepSentence(workspacePath: workspace).text, "Searched for “TestRetry”")
        XCTAssertEqual(searchStep.stepSentence(workspacePath: workspace, isChinese: true).text, "搜索 “TestRetry”")

        let tmpReadRunning = CascadeStep(
            cascadeId: "cas-1",
            stepIndex: 8,
            type: .viewFile,
            status: .inProgress,
            viewFile: ViewFilePayload(fileUri: "/tmp/ledger-fix-lock-order/internal/ratelimit/testdata/bucket_refill_test.go")
        )
        let tmpSentence = tmpReadRunning.stepSentence(workspacePath: workspace)
        XCTAssertEqual(tmpSentence.text, "Reading bucket_refill_test.go")
        XCTAssertEqual(tmpSentence.verb, "Reading")
        XCTAssertEqual(tmpSentence.objectText, "bucket_refill_test.go")

        let urlReadStep = CascadeStep(
            cascadeId: "cas-1",
            stepIndex: 9,
            type: .readUrlContent,
            status: .done,
            plannerResponse: PlannerResponsePayload(response: "https://docs.github.com/en/rest/issues")
        )
        XCTAssertEqual(urlReadStep.stepSentence(workspacePath: workspace).text, "Read docs.github.com")
        XCTAssertEqual(urlReadStep.stepSentence(workspacePath: workspace).objectText, "docs.github.com")

        let thoughtStep = CascadeStep(
            cascadeId: "cas-1",
            stepIndex: 7,
            type: .plannerResponse,
            status: .done,
            plannerResponse: PlannerResponsePayload(response: "", thinking: "Checking retry loop", thinkingDurationSeconds: 12)
        )
        XCTAssertEqual(thoughtStep.stepSentence(workspacePath: workspace).text, "Thought for 12s")
        XCTAssertEqual(thoughtStep.stepSentence(workspacePath: workspace, isChinese: true).text, "思考了 12 秒")
    }

    func testTurnStepPlanCarriesAcrossInterimAssistantMessageAndResetsOnUserInput() {
        let plan = StepPlanPayload(steps: [
            StepPlanItem(title: "Inspect trace", status: .done),
            StepPlanItem(title: "Apply fix", status: .inProgress),
        ])
        let steps: [CascadeStep] = [
            CascadeStep(cascadeId: "cas-plan", stepIndex: 0, type: .userInput, status: .done, userInput: "Fix hitch"),
            CascadeStep(cascadeId: "cas-plan", stepIndex: 1, type: .ephemeralMessage, status: .done, stepPlan: plan),
            CascadeStep(
                cascadeId: "cas-plan",
                stepIndex: 2,
                type: .viewFile,
                status: .done,
                viewFile: ViewFilePayload(fileUri: "file:///Users/dev/code/sample-svc/App.swift")
            ),
            // Interim assistant message splits the turn into two evidence groups
            CascadeStep(
                cascadeId: "cas-plan",
                stepIndex: 3,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Found the cause; applying the fix next.")
            ),
            // Group 2 in the SAME turn has no fresh update_steps -> must inherit turnStepPlan & strip from group 1
            CascadeStep(
                cascadeId: "cas-plan",
                stepIndex: 4,
                type: .runCommand,
                status: .inProgress,
                runCommand: RunCommandPayload(commandId: "cmd-4", commandLine: "swift test", cwd: "/Users/dev/code/sample-svc")
            ),
            // Next turn has NO update_steps -> turnStepPlan must reset on userInput
            CascadeStep(cascadeId: "cas-plan", stepIndex: 5, type: .userInput, status: .done, userInput: "Now check docs"),
            CascadeStep(
                cascadeId: "cas-plan",
                stepIndex: 6,
                type: .viewFile,
                status: .done,
                viewFile: ViewFilePayload(fileUri: "file:///Users/dev/code/sample-svc/README.md")
            ),
        ]

        let items = CascadeDisplayItem.buildDisplayItems(from: steps)
        let groups = items.compactMap { item -> (String, CascadeEvidenceGroupMetadata)? in
            if case .evidenceGroup(let id, _, let meta) = item { return (id, meta) }
            return nil
        }
        XCTAssertEqual(groups.count, 3)
        XCTAssertNil(groups[0].1.stepPlan, "Earlier group in turn 1 must be stripped of plan")
        XCTAssertEqual(groups[1].1.stepPlan, plan, "Newest group in turn 1 must carry turnStepPlan across interim message")
        XCTAssertNil(groups[2].1.stepPlan, "Turn 2 without update_steps must have no plan")
    }

    func testStepsV4FoldSummaryRunningRailWaitingAndParallelSubagents() {
        let meta = CascadeEvidenceGroupMetadata(
            cachedWorkedDurationSeconds: 5400,
            filesChangedCount: 6,
            failedCommandCount: 1,
            commandsCount: 12,
            filesReadCount: 20,
            searchesCount: 5,
            subagentsCount: 0,
            failedStepsCount: 1,
            outcome: .completed
        )
        XCTAssertEqual(
            meta.formatFoldTitle(durationSeconds: 5400, isChinese: false),
            "Worked for 1h 30m · 6 edits, 12 commands"
        )
        XCTAssertEqual(
            meta.formatFoldTitle(durationSeconds: 5400, isChinese: true),
            "工作了 1 小时 30 分钟 · 编辑 6 个文件，运行 12 条命令"
        )
        XCTAssertEqual(meta.formatFoldFailedSuffix(isChinese: false), " · 1 failed")
        XCTAssertEqual(meta.formatFoldFailedSuffix(isChinese: true), " · 1 项失败")

        let runningSteps: [CascadeStep] = (1...12).map { idx in
            CascadeStep(
                cascadeId: "cas-rail",
                stepIndex: idx,
                type: idx == 12 ? .viewFile : .runCommand,
                status: idx == 12 ? .inProgress : .done,
                runCommand: idx == 12 ? nil : RunCommandPayload(commandId: "c-\(idx)", commandLine: "go test ./...", cwd: "/tmp/wt"),
                viewFile: idx == 12 ? ViewFilePayload(fileUri: "/tmp/wt/bucket_test.go") : nil
            )
        }
        let items = CascadeDisplayItem.buildDisplayItems(from: runningSteps)
        let rows = CascadeTimelineRow.flatten(
            items: items,
            expandedEvidenceGroupIds: [],
            initialExpandedStepLimit: CascadeTimelineRow.defaultInitialExpandedStepLimit,
            autoExpandTrailingRunning: true
        )
        // Header + ShowMore(9) + 3 steps; rail positions start with .first on ShowMore and end with .last + isLiveTail on step 12.
        guard case .evidenceShowMoreRow(_, let remaining, let showMorePos) = rows[1] else {
            return XCTFail("Expected show-more row as first rail item")
        }
        XCTAssertEqual(remaining, 9)
        XCTAssertEqual(showMorePos, .first)
        guard case .evidenceStepRow(_, let tailStep, let tailPos, let isLiveTail) = rows.last else {
            return XCTFail("Expected live tail step row at end of running rail")
        }
        XCTAssertEqual(tailStep.stepIndex, 12)
        XCTAssertEqual(tailPos, .last)
        XCTAssertTrue(isLiveTail)

        // Collapsing a running rail hides its rows until the user expands it again
        let collapsedRunning = CascadeTimelineRow.flatten(
            items: items,
            expandedEvidenceGroupIds: [],
            initialExpandedStepLimit: CascadeTimelineRow.defaultInitialExpandedStepLimit,
            autoExpandTrailingRunning: true,
            collapsedLiveEvidenceGroupIds: [items[0].id]
        )
        XCTAssertEqual(collapsedRunning.count, 1)
        if case .evidenceGroupHeader(_, _, _, _, _, let expanded, _) = collapsedRunning[0] {
            XCTAssertFalse(expanded)
        } else {
            XCTFail("Expected collapsed running group header")
        }

        // Waiting tail attaches onto the trailing rail
        let waitingStep = CascadeStep(
            cascadeId: "cas-rail",
            stepIndex: 13,
            type: .runCommand,
            status: .waiting,
            runCommand: RunCommandPayload(commandId: "c-13", commandLine: "vegeta attack -rate=2000/s", cwd: "/tmp/wt"),
            requestedInteraction: RequestedInteraction(kind: .runCommand)
        )
        // Default collapsed waiting turn keeps rail collapsed and shows standalone waiting row
        let collapsedWaitingRows = CascadeTimelineRow.flatten(
            items: items,
            expandedEvidenceGroupIds: [],
            initialExpandedStepLimit: CascadeTimelineRow.defaultInitialExpandedStepLimit,
            autoExpandTrailingRunning: false,
            trailingWaitingStep: waitingStep
        )
        guard case .evidenceWaitingRow(_, let standaloneWait, let standaloneWaitPos) = collapsedWaitingRows.last else {
            return XCTFail("Expected standalone waiting row when group is collapsed")
        }
        XCTAssertEqual(standaloneWait.stepIndex, 13)
        XCTAssertEqual(standaloneWaitPos, .only)

        // Expanded waiting turn attaches waiting row at end of rail
        let waitingRows = CascadeTimelineRow.flatten(
            items: items,
            expandedEvidenceGroupIds: [items[0].id],
            initialExpandedStepLimit: CascadeTimelineRow.defaultInitialExpandedStepLimit,
            autoExpandTrailingRunning: false,
            trailingWaitingStep: waitingStep
        )
        guard case .evidenceWaitingRow(_, let attachedWait, let waitPos) = waitingRows.last else {
            return XCTFail("Expected waiting row at end of rail")
        }
        XCTAssertEqual(attachedWait.stepIndex, 13)
        XCTAssertEqual(waitPos, .last)
        XCTAssertEqual(StepDisplayPathFormatter.waitingAskTitle(for: waitingStep, isChinese: false), "Run a command")

        // Parallel subagents collapse into one rail row ("Ran 3 subagents")
        let subSteps: [CascadeStep] = (1...3).map { idx in
            CascadeStep(
                cascadeId: "cas-sub",
                stepIndex: idx,
                type: .subagentInvocation,
                status: .done,
                subagent: SubagentPayload(subagentId: "s-\(idx)", role: "Worker \(idx)", typeName: "research", status: .done)
            )
        }
        let subItems = CascadeDisplayItem.buildDisplayItems(from: subSteps)
        let subRows = CascadeTimelineRow.flatten(items: subItems, expandedEvidenceGroupIds: [subItems[0].id])
        guard case .toolGroup(_, let subSummary, false, let subPos) = subRows[1] else {
            return XCTFail("Expected collapsed parallel subagents toolGroup row")
        }
        XCTAssertEqual(subSummary.subagents, 3)
        XCTAssertEqual(subSummary.formatTitle(isChinese: false), "Ran 3 subagents")
        XCTAssertEqual(subSummary.formatTitle(isChinese: true), "运行了 3 个子 Agent")
        XCTAssertEqual(subPos, .only)

        // Complete capitalized command summaries stay plain sentences without prepending "Ran "
        let pushedStep = CascadeStep(
            cascadeId: "cas-rail",
            stepIndex: 14,
            type: .runCommand,
            status: .done,
            runCommand: RunCommandPayload(commandId: "c-14", commandLine: "git push", cwd: ".", summary: "Pushed feat/rate-limiter")
        )
        XCTAssertEqual(pushedStep.stepSentence(isChinese: false).text, "Pushed feat/rate-limiter")
        let nounSummaryStep = CascadeStep(
            cascadeId: "cas-rail",
            stepIndex: 15,
            type: .runCommand,
            status: .done,
            runCommand: RunCommandPayload(commandId: "c-15", commandLine: "go test -race ./...", cwd: ".", summary: "the race tests")
        )
        XCTAssertEqual(nounSummaryStep.stepSentence(isChinese: false).text, "Ran the race tests")
    }

    func testAToolCallAndAReadPageAreLinesOfTheWorkAndNotCards() {
        let url = "https://docs.example.dev/rate-limiting"
        func tool(_ index: Int, summary: String? = nil, isError: Bool = false, status: CortexStepStatus = .done) -> CascadeStep {
            var step = CascadeStep(cascadeId: "cas-tool", stepIndex: index, type: .mcpToolCall, status: status, toolSummary: summary)
            step.mcpToolCall = McpToolCallPayload(serverName: "metrics", toolName: "query_p99", isError: isError)
            return step
        }
        let page = CascadeStep(
            cascadeId: "cas-tool", stepIndex: 2, type: .readUrlContent, status: .done,
            plannerResponse: PlannerResponsePayload(response: url)
        )
        let command = CascadeStep(
            cascadeId: "cas-tool", stepIndex: 1, type: .runCommand, status: .done,
            runCommand: RunCommandPayload(commandId: "c-1", commandLine: "go test", cwd: ".")
        )

        let items = CascadeDisplayItem.buildDisplayItems(from: [command, page, tool(3)])
        XCTAssertEqual(items.count, 1, "One piece of work, not a card between two")
        guard case .evidenceGroup(_, let steps, _)? = items.first else { return XCTFail("Expected one piece of work") }
        XCTAssertEqual(steps.map(\.stepIndex), [1, 2, 3])

        XCTAssertEqual(tool(3).stepSentence(isChinese: false).text, "Ran query_p99 · metrics")
        XCTAssertEqual(tool(3, status: .inProgress).stepSentence(isChinese: false).text, "Running query_p99 · metrics")
        XCTAssertEqual(
            tool(3, summary: "Queried p99 latency").stepSentence(isChinese: false).text, "Queried p99 latency · metrics"
        )
        XCTAssertTrue(tool(3, isError: true).isRailFailed, "A tool that answers with an error didn't do its work")
        XCTAssertFalse(tool(3).isRailFailed)
    }

    func testTheNameInTheAgentsOwnSentenceStandsOut() {
        for (summary, verb, name, rest) in [
            ("Opened PR #42 on GitHub", "Opened", "PR #42", " on GitHub"),
            ("Pushed feat/rate-limiter to origin", "Pushed", "feat/rate-limiter", " to origin"),
            ("Pushed feat/rate-limiter", "Pushed", "feat/rate-limiter", nil),
        ] as [(String, String, String, String?)] {
            let sentence = StepSentence.fromSummary(summary)
            XCTAssertEqual(sentence.text, summary, "The words stay")
            XCTAssertEqual(sentence.verb, verb)
            XCTAssertEqual(sentence.objectText, name)
            XCTAssertEqual(sentence.metaSuffix, rest)
        }
        for plain in ["Checked the race tests", "PR #42 is open", "Looked at everything that has to do with the new limiter in bucket.go"] {
            XCTAssertNil(StepSentence.fromSummary(plain).objectText, plain)
            XCTAssertEqual(StepSentence.fromSummary(plain).text, plain)
        }
    }

    /// The line above and the panel under it name the same thing.
    func testTheWaitingLineNamesWhatThePermissionIsFor() {
        func title(of request: RequestedInteraction, isChinese: Bool = false) -> String {
            let step = CascadeStep(
                cascadeId: "c",
                stepIndex: 1,
                type: .runCommand,
                status: .waiting,
                requestedInteraction: request
            )
            return StepDisplayPathFormatter.waitingAskTitle(for: step, isChinese: isChinese)
        }
        func title(_ action: String, isChinese: Bool = false) -> String {
            let permission = PermissionInteractionSpec(action: action, target: "make deploy")
            return title(of: RequestedInteraction(kind: .permission, permission: permission), isChinese: isChinese)
        }
        XCTAssertEqual(title(of: RequestedInteraction(kind: .readUrlContent)), "Open a URL")
        XCTAssertEqual(title(of: RequestedInteraction(kind: .openBrowserUrl)), "Open a URL")
        XCTAssertEqual(title("command"), "Run a command")
        XCTAssertEqual(title("unsandboxed"), "Run a command")
        XCTAssertEqual(title("write_file"), "Write a file")
        XCTAssertEqual(title("read_file"), "Read a file")
        XCTAssertEqual(title("execute_url"), "Open a URL")
        XCTAssertEqual(title("execute_url", isChinese: true), "打开网页")
        XCTAssertEqual(title("mcp_tool_call"), "Run an MCP tool")
        XCTAssertEqual(title("something_new"), "Grant permission")
    }
}
