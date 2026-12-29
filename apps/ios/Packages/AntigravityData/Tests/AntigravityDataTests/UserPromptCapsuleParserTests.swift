import XCTest
@testable import AntigravityData

final class UserPromptCapsuleParserTests: XCTestCase {

    func testParsesLeadingSlashCommandAndChainedCommands() {
        let single = UserPromptCapsuleParser.parse(
            promptText: "/swarm 发消息后输入框不会自动滚到底",
            attachedMentions: ["/swarm"]
        )
        XCTAssertTrue(single.hasInlineCapsules)
        XCTAssertEqual(
            single.segments,
            [
                .capsule(PromptCapsule(kind: .slashCommand, label: "/swarm", rawToken: "/swarm")),
                .text(" 发消息后输入框不会自动滚到底"),
            ]
        )
        XCTAssertTrue(single.remainingChips.isEmpty)

        let chained = UserPromptCapsuleParser.parse(promptText: "/plan /grill-me 重构认证模块")
        XCTAssertEqual(
            chained.segments,
            [
                .capsule(PromptCapsule(kind: .slashCommand, label: "/plan", rawToken: "/plan")),
                .text(" "),
                .capsule(PromptCapsule(kind: .slashCommand, label: "/grill-me", rawToken: "/grill-me")),
                .text(" 重构认证模块"),
            ]
        )
    }

    func testParsesUpstreamBracketMentionsAndDeduplicatesAttachedChip() {
        let parsed = UserPromptCapsuleParser.parse(
            promptText: "介绍下是啥 @[conversation:\"修复点击展开闪烁问题\"]",
            attachedMentions: ["@修复点击展开闪烁问题"]
        )
        XCTAssertTrue(parsed.hasInlineCapsules)
        XCTAssertEqual(
            parsed.segments,
            [
                .text("介绍下是啥 "),
                .capsule(
                    PromptCapsule(
                        kind: .conversation,
                        label: "修复点击展开闪烁问题",
                        rawToken: "@[conversation:\"修复点击展开闪烁问题\"]"
                    )
                ),
            ]
        )
        XCTAssertTrue(parsed.remainingChips.isEmpty)
        XCTAssertEqual(parsed.copyText, "介绍下是啥 @修复点击展开闪烁问题")
    }

    func testParsesMidSentenceMultipleMentionsAndLeadingSlashTogether() {
        let parsed = UserPromptCapsuleParser.parse(
            promptText: "/plan 对比 @[file:\"docs/AGENTS.md\"] 和 @[conversation:\"修复点击展开闪烁问题\"] 里的规则",
            attachedMentions: ["@AGENTS.md", "@修复点击展开闪烁问题", "@rule:coding-style"]
        )
        XCTAssertEqual(
            parsed.segments,
            [
                .capsule(PromptCapsule(kind: .slashCommand, label: "/plan", rawToken: "/plan")),
                .text(" 对比 "),
                .capsule(PromptCapsule(kind: .file, label: "AGENTS.md", rawToken: "@[file:\"docs/AGENTS.md\"]")),
                .text(" 和 "),
                .capsule(
                    PromptCapsule(
                        kind: .conversation,
                        label: "修复点击展开闪烁问题",
                        rawToken: "@[conversation:\"修复点击展开闪烁问题\"]"
                    )
                ),
                .text(" 里的规则"),
            ]
        )
        XCTAssertEqual(
            parsed.remainingChips,
            [PromptCapsule(kind: .rule, label: "coding-style", rawToken: "@rule:coding-style")]
        )
    }

    func testIgnoresPathsEmailsAndMidSentenceSlashes() {
        XCTAssertFalse(UserPromptCapsuleParser.parse(promptText: "/Users/dev/project/AGENTS.md 是什么").hasInlineCapsules)
        XCTAssertFalse(UserPromptCapsuleParser.parse(promptText: "联系 dev@example.com 确认").hasInlineCapsules)
        XCTAssertFalse(UserPromptCapsuleParser.parse(promptText: "fix apps/ios/App/StepCellViews.swift").hasInlineCapsules)
    }

    func testKeepsComposerOnlyAttachedMentionsAsTypedRemainingChips() {
        let parsed = UserPromptCapsuleParser.parse(
            promptText: "解释下核心规范",
            attachedMentions: ["@AGENTS.md", "@shared/", "Skill · go-testing"]
        )
        XCTAssertFalse(parsed.hasInlineCapsules)
        XCTAssertEqual(
            parsed.remainingChips,
            [
                PromptCapsule(kind: .file, label: "AGENTS.md", rawToken: "@AGENTS.md"),
                PromptCapsule(kind: .folder, label: "shared", rawToken: "@shared/"),
                PromptCapsule(kind: .skill, label: "go-testing", rawToken: "Skill · go-testing"),
            ]
        )
    }

    func testPlainPromptFastPathAndRepeatedCachedParseAreConsistent() {
        let plain = "Just a regular multi-line prompt\nwith no slash command or at mention."
        let fastParsed = UserPromptCapsuleParser.parse(promptText: plain)
        XCTAssertEqual(fastParsed.segments, [.text(plain)])
        XCTAssertTrue(fastParsed.remainingChips.isEmpty)
        XCTAssertFalse(fastParsed.hasInlineCapsules)

        // Repeated calls with capsules hit the bounded parse cache and return identical output.
        let complex = "/plan inspect @file:AGENTS.md and @rule:coding-style"
        let first = UserPromptCapsuleParser.parse(promptText: complex, attachedMentions: ["@AGENTS.md"])
        let second = UserPromptCapsuleParser.parse(promptText: complex, attachedMentions: ["@AGENTS.md"])
        XCTAssertEqual(first, second)
        XCTAssertTrue(first.hasInlineCapsules)
    }

    func testClassifiesAbsoluteUnixPathsAsFolderOrFileNeverSlashCommand() {
        let folderParsed = UserPromptCapsuleParser.parse(
            promptText: "检查一下 @[/Users/dev/Downloads/sample-folder] 里的文件"
        )
        XCTAssertTrue(folderParsed.hasInlineCapsules)
        let capsules = folderParsed.segments.compactMap { seg -> PromptCapsule? in
            if case .capsule(let c) = seg { return c } else { return nil }
        }
        XCTAssertEqual(capsules.count, 1)
        XCTAssertEqual(capsules[0].kind, .folder)
        XCTAssertEqual(capsules[0].label, "sample-folder")

        let fileParsed = UserPromptCapsuleParser.parse(
            promptText: "查看 @[/Users/dev/Downloads/sample-folder/Main.swift]"
        )
        let fileCapsules = fileParsed.segments.compactMap { seg -> PromptCapsule? in
            if case .capsule(let c) = seg { return c } else { return nil }
        }
        XCTAssertEqual(fileCapsules.count, 1)
        XCTAssertEqual(fileCapsules[0].kind, .file)
        XCTAssertEqual(fileCapsules[0].label, "Main.swift")
    }

    func testPreservesExactInlineOrderFromStructuredUserInputItems() {
        let items: [UserInputItem] = [
            .text("Check "),
            .scope(.directory, label: "sample-folder", targetUri: "/Users/dev/Downloads/sample-folder"),
            .text(" and "),
            .scope(.fileLineRange, label: "Main.swift #L10-25", targetUri: "/Users/dev/Main.swift#L10-25"),
            .text(" using "),
            .scope(.skill, label: "go-testing"),
        ]
        let parsed = UserPromptCapsuleParser.parse(
            promptText: "Check @[/Users/dev/Downloads/sample-folder] and Main.swift using go-testing",
            userInputItems: items
        )
        XCTAssertTrue(parsed.hasInlineCapsules)
        XCTAssertEqual(parsed.segments.count, 6)
        let capsules = parsed.segments.compactMap { seg -> PromptCapsule? in
            if case .capsule(let c) = seg { return c } else { return nil }
        }
        XCTAssertEqual(capsules.map(\.kind), [.folder, .file, .skill])
        XCTAssertEqual(capsules.map(\.label), ["sample-folder", "Main.swift #L10-25", "go-testing"])
        XCTAssertEqual(parsed.accessibilityText, "Check sample-folder and Main.swift #L10-25 using go-testing")
        XCTAssertEqual(parsed.copyText, "Check @sample-folder and @Main.swift #L10-25 using /go-testing")
    }

    func testWebLinkCapsulesExposeWebURLAndPreserveURLsInCopyAndPlainText() {
        let prURL = "https://github.com/example/PocketIon/pull/902"
        let docsURL = "https://example.com/docs"
        let items: [UserInputItem] = [
            .scope(.link, label: "PocketIon#902", targetUri: prURL),
            .text("\n"),
            .scope(.browserPage, label: "Docs", targetUri: docsURL),
            .text("\n"),
            .scope(.file, label: "Main.swift", targetUri: "file:///Users/dev/Main.swift"),
            .text("\nFix CI"),
        ]
        let parsed = UserPromptCapsuleParser.parse(
            promptText: "Fix CI",
            userInputItems: items
        )
        XCTAssertTrue(parsed.hasInlineCapsules)
        XCTAssertTrue(parsed.hasWebLinks)
        let capsules = parsed.segments.compactMap { seg -> PromptCapsule? in
            if case .capsule(let c) = seg { return c } else { return nil }
        }
        XCTAssertEqual(capsules.map(\.webURLString), [prURL, docsURL, nil])
        XCTAssertEqual(capsules[0].webURL, URL(string: prURL))
        XCTAssertEqual(capsules[1].webURL, URL(string: docsURL))
        XCTAssertNil(capsules[2].webURL)
        XCTAssertEqual(parsed.accessibilityText, "PocketIon#902\nDocs\nMain.swift\nFix CI")
        XCTAssertEqual(parsed.copyText, "\(prURL)\n\(docsURL)\n@Main.swift\nFix CI")
        XCTAssertEqual(items[0].plainText, prURL)
        XCTAssertEqual(items[2].plainText, docsURL)
        XCTAssertEqual(items[4].plainText, "@Main.swift")

        let noURLLink = UserInputItem.scope(.link, label: "PocketIon#900")
        XCTAssertEqual(noURLLink.plainText, "@PocketIon#900")
        let noURLParsed = UserPromptCapsuleParser.parse(promptText: nil, userInputItems: [noURLLink])
        XCTAssertFalse(noURLParsed.hasWebLinks)
        XCTAssertEqual(noURLParsed.copyText, "@PocketIon#900")
    }
}
