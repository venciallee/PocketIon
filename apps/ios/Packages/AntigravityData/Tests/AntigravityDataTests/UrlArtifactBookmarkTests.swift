import Foundation
import Testing
@testable import AntigravityData

@Suite("URL Artifact Bookmark & Timeline Promotion")
struct UrlArtifactBookmarkTests {

    @Test("Parses .url.json payload, falls back to filename, and rejects non-HTTP schemes")
    func parsesUrlJsonAndValidatesSchemes() {
        let raw = """
        {
          "url": "https://github.com/demo/repo/pull/916",
          "title": "Fix header jump",
          "description": "Keeps project subtitle stationary"
        }
        """
        let parsed = UrlArtifactBookmark.parse(
            content: raw,
            artifactPath: "/home/user/.gemini/brain/c1/PR #916.url.json"
        )
        #expect(parsed?.url == "https://github.com/demo/repo/pull/916")
        #expect(parsed?.title == "Fix header jump")
        #expect(parsed?.description == "Keeps project subtitle stationary")
        #expect(parsed?.host == "github.com")

        let direct = UrlArtifactBookmark.parse(
            content: "https://www.example.com/docs/guide",
            artifactPath: "file:///tmp/brain/c1/Guide Doc.url.json"
        )
        #expect(direct?.title == "Guide Doc")
        #expect(direct?.host == "example.com")

        #expect(UrlArtifactBookmark.parse(content: #"{"url":"javascript:alert(1)","title":"Bad"}"#, artifactPath: "/brain/c1/bad.url.json") == nil)
        #expect(UrlArtifactBookmark.parse(content: #"{"url":"file:///etc/passwd","title":"Local"}"#, artifactPath: "/brain/c1/local.url.json") == nil)
        #expect(!UrlArtifactBookmark.isUrlArtifactPath("/brain/c1/scratch/temp.url.json"))
    }

    @Test("Actionable .url.json promotes to standalone card, survives TurnFoldPolicy, and is excluded from edit count")
    func actionableUrlArtifactPromotesAndExcludesFromEdits() {
        let t0 = Date(timeIntervalSince1970: 1_750_000_000)
        let steps: [CascadeStep] = [
            CascadeStep(
                cascadeId: "c1",
                stepIndex: 0,
                type: .userInput,
                status: .done,
                createdAt: t0,
                userInput: "Fix and open PR"
            ),
            CascadeStep(
                cascadeId: "c1",
                stepIndex: 1,
                type: .runCommand,
                status: .done,
                createdAt: t0.addingTimeInterval(5),
                runCommand: RunCommandPayload(
                    commandId: "cmd-1",
                    commandLine: "python3 scripts/ship-pr.py",
                    cwd: "/workspace",
                    exitCode: 0
                )
            ),
            CascadeStep(
                cascadeId: "c1",
                stepIndex: 2,
                type: .codeAction,
                status: .done,
                createdAt: t0.addingTimeInterval(10),
                codeAction: CodeActionPayload(
                    targetFileUri: "/home/user/.gemini/brain/c1/PR #916.url.json",
                    description: "Bookmark PR #916",
                    additions: 5,
                    deletions: 0,
                    isArtifactFile: true,
                    fileContent: #"{"url":"https://github.com/demo/repo/pull/916","title":"PR #916"}"#,
                    isUserFacingArtifact: true
                )
            ),
            CascadeStep(
                cascadeId: "c1",
                stepIndex: 3,
                type: .plannerResponse,
                status: .done,
                createdAt: t0.addingTimeInterval(15),
                plannerResponse: PlannerResponsePayload(response: "Submitted PR #916.")
            )
        ]

        let raw = CascadeDisplayItem.buildDisplayItems(from: steps)
        #expect(raw.count == 4)
        if case .evidenceGroup(_, _, let meta) = raw[1] {
            #expect(meta.filesChangedCount == 0)
            #expect(meta.commandsCount == 1)
        } else {
            Issue.record("Expected evidenceGroup at index 1")
        }
        if case .single(let cardStep) = raw[2] {
            #expect(cardStep.stepIndex == 2)
            #expect(cardStep.isStandaloneUrlArtifactCard)
        } else {
            Issue.record("Expected standalone URL artifact card at index 2")
        }

        let folded = TurnFoldPolicy.fold(raw, isTrailingTurnActive: false)
        #expect(folded.count == 4)
        if case .single(let cardStep) = folded[2] {
            #expect(cardStep.stepIndex == 2)
        } else {
            Issue.record("Expected standalone URL card to remain unfolded")
        }
    }

    @Test("Passive .url.json stays folded and never counts as code edit")
    func passiveUrlArtifactStaysFolded() {
        let t0 = Date(timeIntervalSince1970: 1_750_000_000)
        let steps: [CascadeStep] = [
            CascadeStep(cascadeId: "c1", stepIndex: 0, type: .userInput, status: .done, createdAt: t0, userInput: "Check docs"),
            CascadeStep(
                cascadeId: "c1",
                stepIndex: 1,
                type: .codeAction,
                status: .done,
                createdAt: t0.addingTimeInterval(5),
                codeAction: CodeActionPayload(
                    targetFileUri: "/home/user/.gemini/brain/c1/Ref.url.json",
                    description: "Passive ref",
                    additions: 3,
                    deletions: 0,
                    isArtifactFile: true,
                    fileContent: #"{"url":"https://example.com/ref","title":"Ref"}"#,
                    isUserFacingArtifact: false
                )
            ),
            CascadeStep(
                cascadeId: "c1",
                stepIndex: 2,
                type: .plannerResponse,
                status: .done,
                createdAt: t0.addingTimeInterval(10),
                plannerResponse: PlannerResponsePayload(response: "Done.")
            )
        ]

        let items = CascadeDisplayItem.buildDisplayItems(from: steps)
        #expect(items.count == 3)
        if case .evidenceGroup(_, _, let meta) = items[1] {
            #expect(meta.filesChangedCount == 0)
        } else {
            Issue.record("Expected passive URL artifact to stay in evidence group")
        }
        #expect(!steps[1].isStandaloneUrlArtifactCard)
    }

    @Test("ArtifactSnapshot.synthesizeFromSteps parses URL bookmark fields and honors userFacing")
    func synthesizeFromStepsParsesUrlArtifact() {
        let t0 = Date(timeIntervalSince1970: 1_750_000_000)
        let steps: [CascadeStep] = [
            CascadeStep(
                cascadeId: "c1",
                stepIndex: 1,
                type: .codeAction,
                status: .done,
                createdAt: t0,
                codeAction: CodeActionPayload(
                    targetFileUri: "/home/user/.gemini/brain/c1/PR #916.url.json",
                    description: "Create bookmark",
                    additions: 4,
                    deletions: 0,
                    isArtifactFile: true,
                    fileContent: #"{"url":"https://github.com/demo/repo/pull/916","title":"Fix header jump","description":"PR ready"}"#,
                    isUserFacingArtifact: true
                )
            ),
            CascadeStep(
                cascadeId: "c1",
                stepIndex: 2,
                type: .codeAction,
                status: .done,
                createdAt: t0.addingTimeInterval(5),
                codeAction: CodeActionPayload(
                    targetFileUri: "/home/user/.gemini/brain/c1/Ref.url.json",
                    description: "Passive ref",
                    additions: 3,
                    deletions: 0,
                    isArtifactFile: true,
                    fileContent: #"{"url":"https://example.com/spec","title":"Spec"}"#,
                    isUserFacingArtifact: false
                )
            )
        ]

        let synthesized = ArtifactSnapshot.synthesizeFromSteps(steps)
        #expect(synthesized.count == 2)
        #expect(synthesized[0].kind == .urlBookmark)
        #expect(synthesized[0].title == "Fix header jump")
        #expect(synthesized[0].content == "https://github.com/demo/repo/pull/916")
        #expect(synthesized[0].summary == "PR ready")
        #expect(synthesized[0].userFacing)
        #expect(!synthesized[1].userFacing)

        let visible = ArtifactSnapshot.mergeUserVisible(remote: [], steps: steps)
        #expect(visible.map(\.artifactPath) == ["/home/user/.gemini/brain/c1/PR #916.url.json"])
    }

    @Test("JSON decoder extracts artifactMetadata.userFacing and URL bookmark content")
    func jsonDecoderExtractsUserFacingAndUrlBookmark() throws {
        let jsonStep: JSONValue = .object([
            "stepIndex": .int(4),
            "type": .string("CORTEX_STEP_TYPE_WRITE_TO_FILE"),
            "status": .string("CORTEX_STEP_STATUS_DONE"),
            "writeToFile": .object([
                "targetFile": .string("/home/user/.gemini/brain/c1/PR #916.url.json"),
                "codeContent": .string(#"{"url":"https://github.com/demo/repo/pull/916","title":"Fix subtitle jump","description":"Ready"}"#),
                "artifactMetadata": .object([
                    "userFacing": .bool(true),
                    "summary": .string("PR bookmark")
                ])
            ])
        ])
        let decoded = try #require(
            AntigravityRPCClient.decodeJSONStep(jsonStep, cascadeId: "c1", fallbackIndex: 4)
        )
        #expect(decoded.type == .codeAction)
        #expect(decoded.codeAction?.isArtifactFile == true)
        #expect(decoded.codeAction?.isUserFacingArtifact == true)
        #expect(decoded.isStandaloneUrlArtifactCard)
        #expect(decoded.codeAction?.parsedUrlArtifact?.url == "https://github.com/demo/repo/pull/916")
        #expect(decoded.codeAction?.parsedUrlArtifact?.title == "Fix subtitle jump")
    }

    @Test("Protobuf decoder extracts deep nested .url.json bookmark content")
    func protobufDecoderExtractsDeepUrlArtifactJson() {
        func encodeVarint(_ value: UInt64) -> Data {
            var v = value
            var out = Data()
            while v >= 0x80 {
                out.append(UInt8((v & 0x7F) | 0x80))
                v >>= 7
            }
            out.append(UInt8(v))
            return out
        }
        func encodeLengthField(_ field: UInt64, _ payload: Data) -> Data {
            var out = encodeVarint((field << 3) | 2)
            out.append(encodeVarint(UInt64(payload.count)))
            out.append(payload)
            return out
        }
        func encodeVarintField(_ field: UInt64, _ value: UInt64) -> Data {
            var out = encodeVarint(field << 3)
            out.append(encodeVarint(value))
            return out
        }

        let path = Data("/home/user/.gemini/brain/c1/PR #916.url.json".utf8)
        let jsonBody = Data(#"{"url":"https://github.com/demo/repo/pull/916","title":"PR #916"}"#.utf8)
        var createFileMsg = encodeLengthField(1, encodeLengthField(1, path))
        createFileMsg.append(encodeLengthField(5, jsonBody))
        let actionSpecMsg = encodeLengthField(4, createFileMsg)
        let codeActionMsg = encodeLengthField(1, actionSpecMsg)
        var stepMsg = encodeVarintField(1, 5)
        stepMsg.append(encodeVarintField(4, 3))
        stepMsg.append(encodeLengthField(23, codeActionMsg))
        let responseMsg = encodeLengthField(1, stepMsg)

        let decoded = ProtobufStepCodec.decodeStepsResponse(responseMsg, cascadeId: "c1", startingIndex: 0)
        #expect(decoded.count == 1)
        let step = decoded[0]
        #expect(step.type == .codeAction)
        #expect(step.codeAction?.isArtifactFile == true)
        #expect(step.codeAction?.isUrlArtifact == true)
        #expect(step.isStandaloneUrlArtifactCard)
        #expect(step.codeAction?.parsedUrlArtifact?.url == "https://github.com/demo/repo/pull/916")
        #expect(step.codeAction?.parsedUrlArtifact?.title == "PR #916")
    }
}
