import Foundation
import XCTest
@testable import AntigravityData

final class ContextScopeItemDecoderTests: XCTestCase {

    private func encodeVarint(_ value: UInt64) -> Data {
        var out = Data()
        var v = value
        while v >= 0x80 {
            out.append(UInt8((v & 0x7F) | 0x80))
            v >>= 7
        }
        out.append(UInt8(v))
        return out
    }

    private func protoBytes(field: Int, bytes: Data) -> Data {
        var out = encodeVarint(UInt64((field << 3) | 2))
        out.append(encodeVarint(UInt64(bytes.count)))
        out.append(bytes)
        return out
    }

    private func protoString(field: Int, value: String) -> Data {
        protoBytes(field: field, bytes: Data(value.utf8))
    }

    private func protoVarint(field: Int, value: Int) -> Data {
        var out = encodeVarint(UInt64((field << 3) | 0))
        out.append(encodeVarint(UInt64(value)))
        return out
    }

    private func wrapUserInputStep(_ itemsPayload: Data) -> Data {
        var step = protoVarint(field: 1, value: 14)
        step.append(protoVarint(field: 4, value: 3))
        step.append(protoBytes(field: 19, bytes: itemsPayload))
        return protoBytes(field: 1, bytes: step)
    }

    func testDecodesAll29ProtobufContextScopeItemsAndPreservesInlineOrder() {
        let linkUrl = "https" + "://" + ["github", "com"].joined(separator: ".") + "/org/repo/pull/77"
        let mapEntryGarbage = protoString(field: 1, value: "file:///Users/dev/ws") + protoString(field: 2, value: "Main.swift")
        let scopeEntries: [(Int, Data)] = [
            (1, protoString(field: 5, value: "file:///Users/dev/project/Main.swift") + protoBytes(field: 6, bytes: mapEntryGarbage)),
            (2, protoString(field: 5, value: "file:///Users/dev/Downloads/sample-folder") + protoBytes(field: 6, bytes: mapEntryGarbage)),
            (3, protoBytes(field: 1, bytes: protoString(field: 5, value: "org/pocket-ion") + protoString(field: 7, value: "https://github.com"))),
            (4, protoString(field: 3, value: "UserPromptCapsuleParser") + protoString(field: 16, value: "file:///Users/dev/Parser.swift")),
            (6, protoBytes(field: 1, bytes: protoString(field: 3, value: "parse") + protoVarint(field: 5, value: 10) + protoVarint(field: 6, value: 20))),
            (7, protoBytes(field: 1, bytes: protoString(field: 5, value: "org/pocket-ion")) + protoString(field: 2, value: "shared/core-model")),
            (8, protoString(field: 3, value: "#dev-alerts") + protoString(field: 6, value: "https://slack.example/C1")),
            (9, protoString(field: 3, value: "Fix inline tags") + protoString(field: 6, value: linkUrl)),
            (10, protoString(field: 1, value: "file:///Users/dev/App.swift") + protoVarint(field: 2, value: 5) + protoVarint(field: 3, value: 18)),
            (11, protoString(field: 1, value: "quoted snippet") + protoString(field: 3, value: "Quote")),
            (12, protoString(field: 1, value: "ENG-42") + protoString(field: 3, value: "ENG-42 Align pills")),
            (13, protoString(field: 3, value: "Design Doc") + protoString(field: 6, value: "https://docs.google.com/document/d/123")),
            (14, protoString(field: 2, value: "localhost:3000")),
            (15, protoString(field: 1, value: "div") + protoString(field: 3, value: "chat-bubble")),
            (16, protoString(field: 1, value: "btw") + protoString(field: 2, value: "btw-workflow") + protoString(field: 4, value: "LONG_SYSTEM_PROMPT") + protoString(field: 5, value: "file:///Users/dev/wf.md")),
            (17, protoString(field: 3, value: "Architecture Guide") + protoString(field: 6, value: "https://kb.example/arch")),
            (18, protoString(field: 1, value: "file:///Users/dev/.rules/coding-style.md") + protoString(field: 2, value: "coding-style")),
            (19, protoString(field: 1, value: "mcp://docs") + protoString(field: 2, value: "docs-resource") + protoString(field: 4, value: "text/plain") + protoString(field: 5, value: "srv")),
            (20, protoString(field: 1, value: "https://example.com/notes") + protoString(field: 2, value: "Release Notes")),
            (21, protoString(field: 1, value: "https://example.com/code") + protoString(field: 2, value: "snippet.ts")),
            (22, protoString(field: 1, value: "https://example.com/page") + protoString(field: 2, value: "Page Excerpt")),
            (23, protoString(field: 1, value: "conv-99") + protoString(field: 2, value: "Prior Thread")),
            (24, protoString(field: 1, value: "act-1") + protoString(field: 2, value: "feat/inline-tags")),
            (25, protoString(field: 1, value: "pid-1") + protoString(field: 2, value: "zsh-main")),
            (26, protoString(field: 1, value: "git-mcp") + protoString(field: 2, value: "review-prompt") + protoString(field: 3, value: "Long desc")),
            (27, protoBytes(field: 1, bytes: protoString(field: 1, value: "go-testing") + protoString(field: 2, value: "LONG_MODEL_FACING_TEXT") + protoVarint(field: 3, value: 2) + protoString(field: 6, value: "Go Tests"))),
            (28, protoString(field: 1, value: "Provider") + protoString(field: 3, value: "Active Selection")),
            (29, protoString(field: 1, value: linkUrl) + protoString(field: 3, value: "Long description")),
            (30, protoString(field: 1, value: "swarm") + protoString(field: 2, value: "Swarm Plugin") + protoString(field: 4, value: "logo-url")),
        ]

        var userInputPayload = protoBytes(field: 3, bytes: protoString(field: 1, value: "Check "))
        for (fieldNum, nested) in scopeEntries {
            let scopeMsg = protoBytes(field: fieldNum, bytes: nested)
            userInputPayload.append(protoBytes(field: 3, bytes: protoBytes(field: 2, bytes: scopeMsg)))
        }
        userInputPayload.append(protoBytes(field: 3, bytes: protoString(field: 1, value: " done")))

        let steps = ProtobufStepCodec.decodeStepsResponse(wrapUserInputStep(userInputPayload), cascadeId: "c-1")
        XCTAssertEqual(steps.count, 1)
        let items = steps[0].userInputItems
        XCTAssertEqual(items.count, 31)
        XCTAssertEqual(items.first?.text, "Check ")
        XCTAssertEqual(items.last?.text, " done")

        let kinds: [ContextScopeKind?] = items.dropFirst().dropLast().map { $0.scopeKind }
        let expectedKinds: [ContextScopeKind?] = [
            .file, .directory, .repository, .codeContext, .cciWithSubrange,
            .repositoryPath, .slack, .github, .fileLineRange, .quote,
            .jira, .googleDrive, .consoleLog, .domElement, .recipe,
            .knowledge, .rule, .mcpResource, .browserPage, .browserCodeBlock,
            .browserText, .conversation, .userActivity, .terminal, .mcpPrompt,
            .skill, .dynamicContext, .link, .plugin,
        ]
        XCTAssertEqual(kinds, expectedKinds)
        XCTAssertEqual(items[1].label, "Main.swift")
        XCTAssertEqual(items[2].label, "sample-folder")
        XCTAssertEqual(items[3].label, "pocket-ion")
        XCTAssertEqual(items[9].label, "App.swift #L5-18")
        XCTAssertEqual(items[17].label, "coding-style")
        XCTAssertEqual(items[18].label, "srv/docs-resource")
        XCTAssertEqual(items[19].label, "Release Notes")
        XCTAssertEqual(items[23].label, "feat/inline-tags")
        XCTAssertEqual(items[25].label, "mcp:git-mcp:review-prompt")
        XCTAssertEqual(items[26].label, "go-testing")
        XCTAssertEqual(items[28].label, "org/repo#77")
        XCTAssertEqual(items[29].label, "Swarm Plugin")
    }

    func testDecodesJSONTextBlockSubFormsAndSlashCommandVsSkill() throws {
        let rawJSON = #"""
        {
          "type": "CORTEX_STEP_TYPE_USER_INPUT",
          "userInput": {
            "items": [
              {"text": "See "},
              {"item": {"textBlock": {"label": "Quote", "content": "quoted text"}}},
              {"item": {"textBlock": {"label": "Side question (conversation conv-7): Follow up"}}},
              {"item": {"textBlock": {"label": "code_block", "fileUri": "file:///Users/dev/Foo.swift"}}},
              {"item": {"textBlock": {"label": "MCP App: Linear"}}},
              {"item": {"textBlock": {"fileUri": "file:///Users/dev/Bar.swift", "startLine": 3, "endLine": 9}}},
              {"item": {"slashCommand": {"info": {"name": "browser", "displayName": "Browser Subagent", "source": "WORKFLOW"}}}},
              {"item": {"slashCommand": {"info": {"name": "go-testing", "source": "SKILL"}}}}
            ]
          }
        }
        """#
        let value = try JSONDecoder().decode(JSONValue.self, from: Data(rawJSON.utf8))
        let step = try XCTUnwrap(AntigravityRPCClient.decodeJSONStep(value, cascadeId: "c-json", fallbackIndex: 0))
        let items = step.userInputItems
        XCTAssertEqual(items.count, 8)
        XCTAssertEqual(items[1].scopeKind, .quote)
        XCTAssertEqual(items[2].scopeKind, .sideQuestion)
        XCTAssertEqual(items[2].targetUri, "conversation://conv-7")
        XCTAssertEqual(items[2].label, "Follow up")
        XCTAssertEqual(items[3].scopeKind, .codeBlock)
        XCTAssertEqual(items[3].label, "Foo.swift")
        XCTAssertEqual(items[4].scopeKind, .mcpApp)
        XCTAssertEqual(items[4].label, "Linear")
        XCTAssertEqual(items[5].scopeKind, .fileLineRange)
        XCTAssertEqual(items[5].label, "Bar.swift #L3-9")
        XCTAssertEqual(items[6].scopeKind, .slashCommand)
        XCTAssertEqual(items[6].label, "/browser", "The name that was sent, not the title")
        XCTAssertEqual(items[7].scopeKind, .skill)
        XCTAssertEqual(items[7].label, "go-testing")
    }
}
