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
            "Read output.txt · step 52"
        )
        XCTAssertEqual(
            StepDisplayPathFormatter.formatAgentStepFileLabel(uri, isChinese: true),
            "读取 output.txt · 第 52 步"
        )

        let parts = StepDisplayPathFormatter.formatReadStepParts(
            uri: uri,
            fallbackFileName: "output.txt",
            workspacePath: "/Users/dev/code/sample-svc",
            isChinese: false
        )
        XCTAssertEqual(parts.verb, "Read")
        XCTAssertEqual(parts.object, "output.txt")
        XCTAssertEqual(parts.metaSuffix, "step 52")
        XCTAssertTrue(parts.isAgentStepFile)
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
            "Read output.txt · step 52"
        )

        let mixed = "Opened file:///Users/dev/code/sample-svc/src/main.swift for inspection"
        XCTAssertEqual(
            StepDisplayPathFormatter.sanitizeDisplayText(mixed, workspacePath: workspace),
            "Opened src/main.swift for inspection"
        )
    }
}
