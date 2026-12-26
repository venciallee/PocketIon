import XCTest
@testable import AntigravityData

/// The same cases as `ProjectSheetTest.kt`, and what only the iPhone does.
final class ProjectSheetTests: XCTestCase {
    private static func project(
        _ id: String,
        _ name: String,
        _ path: String,
        host: String = "MacBook Pro",
        runtime: ProjectRuntimeTarget = .macBookPro
    ) -> ProjectWorkspace {
        ProjectWorkspace(id: id, name: name, pathDisplay: path, workspaceUri: "file://\(path)", runtime: runtime, hostName: host)
    }

    private let projects = [
        project("1", "ledger-svc", "/Users/alex/code/ledger-svc"),
        project("2", "payments-gateway", "/Users/alex/code/payments-gateway"),
        project("3", "web-console", "cloud://acme/web-console", runtime: .cloud),
        project("4", "Payments-Gateway ", "~/archive/payments-gateway/"),
        project("no-project", "Recents", "Recents · MacBook Pro"),
    ]

    func testSectionsAndPaths() {
        let sheet = ProjectSheet.of(projects, query: "")
        XCTAssertTrue(sheet.showsNoProject)
        XCTAssertEqual(sheet.total, 4, "No project isn't one")
        XCTAssertEqual(sheet.local.map(\.project.id), ["1", "2", "4"])
        XCTAssertEqual(sheet.local.map(\.path), [nil, "~/code/payments-gateway", "~/archive/payments-gateway"])
        XCTAssertEqual(sheet.cloud.map(\.project.id), ["3"])
        XCTAssertEqual(sheet.cloud.map(\.path), [nil])
    }

    func testTheSameFolderOnTwoComputersNamesTheComputer() {
        let sheet = ProjectSheet.of(
            [
                Self.project("a", "api", "/Users/alex/code/api"),
                Self.project("b", "api", "/home/alex/code/api", host: "build-box.local"),
            ],
            query: ""
        )
        XCTAssertEqual(sheet.local.map(\.path), ["MacBook Pro · ~/code/api", "build-box · ~/code/api"])
    }

    func testWhatSyncsInComesAfterTheRowsThatAreThere() {
        let shown = [projects[1], projects[2]]
        XCTAssertEqual(ProjectSheet.adding(projects, to: shown).map(\.id), ["2", "3", "1", "4", "no-project"])
        XCTAssertEqual(ProjectSheet.adding([projects[0]], to: shown).map(\.id), ["2", "3", "1"], "And none leaves")
        XCTAssertEqual(ProjectSheet.adding(projects, to: []), projects)
        XCTAssertEqual(ProjectSheet.adding(Array(shown.reversed()), to: shown), shown)
    }

    func testAQueryNarrowsWithoutMoving() {
        let sheet = ProjectSheet.of(projects, query: " Gate pay")
        XCTAssertFalse(sheet.showsNoProject)
        XCTAssertEqual(sheet.local.map(\.project.id), ["2", "4"])
        XCTAssertEqual(sheet.local.first?.path, "~/code/payments-gateway")
        XCTAssertEqual(sheet.total, 4)
        XCTAssertFalse(ProjectSheet.of(projects, query: "payroll").hasMatches)
        XCTAssertEqual(ProjectSheet.of(projects, query: "payments").local.first?.path, "~/code/payments-gateway")
        XCTAssertTrue(ProjectSheet.of([], query: "").showsNoProject)
    }
}
