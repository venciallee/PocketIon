import XCTest
@testable import AntigravityData

/// The same cases as `ArtifactRowTest.kt`.
final class ArtifactRowTests: XCTestCase {
    private func artifact(
        _ kind: ArtifactKind,
        summary: String = "",
        requestFeedback: Bool = false
    ) -> ArtifactSnapshot {
        ArtifactSnapshot(
            artifactPath: "/Users/dev/ledger-svc/plan.md",
            title: "Rate limiter design",
            summary: summary,
            kind: kind,
            content: "",
            requestFeedback: requestFeedback,
            version: 2
        )
    }

    func testNeedsReviewIsAnAmberWordInTheSecondLine() {
        let line = artifact(.implementationPlan, summary: "Token bucket", requestFeedback: true)
            .rowLine(commentCount: 2, .english)
        XCTAssertEqual(line.parts, [.init("Draft"), .init("Needs review", tone: .needsYou)])
        XCTAssertEqual(
            artifact(.walkthrough, requestFeedback: true).rowLine(commentCount: 0, .zhHans).text,
            "草稿 · 待审查"
        )
    }

    func testAPlanSaysItsVersionItsCommentsAndWhatItIsAbout() {
        let plan = artifact(.implementationPlan)
        XCTAssertEqual(plan.rowLine(commentCount: 0, .english).text, "v2")
        XCTAssertEqual(plan.rowLine(commentCount: 1, .english).text, "v2 · 1 comment")
        XCTAssertEqual(plan.rowLine(commentCount: 2, .english).text, "v2 · 2 comments")
        XCTAssertEqual(plan.rowLine(commentCount: 2, .zhHans).text, "v2 · 2 条评论")
        XCTAssertEqual(
            artifact(.implementationPlan, summary: "\nToken bucket\nwith Redis").rowLine(commentCount: 2, .english).text,
            "v2 · 2 comments · Token bucket"
        )
    }

    func testAnythingElseSaysWhatItIsAboutOrWhereItIs() {
        XCTAssertEqual(
            artifact(.videoAsset, summary: "Browser recording").rowLine(commentCount: 0, .english).text,
            "Browser recording"
        )
        XCTAssertEqual(
            artifact(.taskList).rowLine(commentCount: 0, .english).text,
            FilePatchDiff.cleanDisplayFilePath("/Users/dev/ledger-svc/plan.md")
        )
    }

    func testTabsLoseTheirNumbersFirst() {
        func labels(_ showsCount: Bool, _ language: AppLanguage) -> [String] {
            ArtifactTab.allCases.map { $0.label(8, showsCount: showsCount, language) }
        }
        XCTAssertEqual(labels(true, .english), ["All 8", "Docs 8", "Code 8", "Media 8", "PRs 8"])
        XCTAssertEqual(labels(false, .english), ["All", "Docs", "Code", "Media", "PRs"])
        XCTAssertEqual(labels(true, .zhHans), ["全部 8", "文档 8", "代码 8", "媒体 8", "PR 8"])
    }

    func testCodeChanges() {
        XCTAssertEqual(ArtifactCodeChanges.title(1, .english), "Code changes · 1 file")
        XCTAssertEqual(ArtifactCodeChanges.title(4, .english), "Code changes · 4 files")
        XCTAssertEqual(ArtifactCodeChanges.title(4, .zhHans), "代码变更 · 4 个文件")
        XCTAssertEqual(ArtifactCodeChanges.lines(additions: 128, deletions: 14), "+128 −14")
        XCTAssertEqual(ArtifactCodeChanges.lines(additions: 128, deletions: 0), "+128")
        XCTAssertEqual(ArtifactCodeChanges.lines(additions: 0, deletions: 14), "−14")
        XCTAssertNil(ArtifactCodeChanges.lines(additions: 0, deletions: 0))
    }
}
