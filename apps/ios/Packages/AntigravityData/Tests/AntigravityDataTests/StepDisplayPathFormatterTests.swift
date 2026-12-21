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
            "Read ~/.gemini/antigravity/brain/abc-123/implementation_plan.md"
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
        XCTAssertEqual(editStep.stepSentence(workspacePath: workspace).text, "Edited internal/router.go")
        XCTAssertEqual(editStep.stepSentence(workspacePath: workspace, isChinese: true).text, "编辑 internal/router.go")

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
        XCTAssertEqual(listDirStep.stepSentence(workspacePath: workspace).text, "Explored internal")
        XCTAssertEqual(listDirStep.stepSentence(workspacePath: workspace, isChinese: true).text, "浏览 internal")

        let searchStep = CascadeStep(
            cascadeId: "cas-1",
            stepIndex: 6,
            type: .search,
            status: .done,
            search: SearchPayload(query: "TestRetry", scopeDirectory: workspace, matchCount: 3)
        )
        XCTAssertEqual(searchStep.stepSentence(workspacePath: workspace).text, "Searched TestRetry")
        XCTAssertEqual(searchStep.stepSentence(workspacePath: workspace, isChinese: true).text, "搜索 TestRetry")

        let thoughtStep = CascadeStep(
            cascadeId: "cas-1",
            stepIndex: 7,
            type: .plannerResponse,
            status: .done,
            plannerResponse: PlannerResponsePayload(response: "", thinking: "Checking retry loop", thinkingDurationSeconds: 12)
        )
        XCTAssertEqual(thoughtStep.stepSentence(workspacePath: workspace).text, "Thought for 12s")
        XCTAssertEqual(thoughtStep.stepSentence(workspacePath: workspace, isChinese: true).text, "思考 12s")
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
}
