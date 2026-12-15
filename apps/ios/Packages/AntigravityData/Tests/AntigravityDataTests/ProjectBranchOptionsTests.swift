import XCTest
@testable import AntigravityData

final class ProjectBranchOptionsTests: XCTestCase {

    func testDefaultBranchAndSelectableOptionsExcludeRepoDefault() {
        let mainRepo = ProjectWorkspace(
            id: "demo-main",
            name: "demo-main",
            pathDisplay: "~/code/demo-main",
            workspaceUri: "file:///Users/dev/code/demo-main",
            activeBranch: "main"
        )
        XCTAssertEqual(mainRepo.defaultBranchName, "main")
        XCTAssertEqual(mainRepo.worktrees, ["main"])
        XCTAssertEqual(mainRepo.selectableBranchOptions, ["main", ProjectWorkspace.newWorktreeOptionKey])

        let developRepo = ProjectWorkspace(
            id: "demo-develop",
            name: "demo-develop",
            pathDisplay: "~/code/demo-develop",
            workspaceUri: "file:///Users/dev/code/demo-develop",
            activeBranch: "develop"
        )
        XCTAssertEqual(developRepo.defaultBranchName, "develop")
        XCTAssertEqual(developRepo.worktrees, ["develop"])
        XCTAssertEqual(developRepo.selectableBranchOptions, ["develop", ProjectWorkspace.newWorktreeOptionKey])

        let multiWorktreeRepo = ProjectWorkspace(
            id: "demo-wt",
            name: "demo-wt",
            pathDisplay: "~/code/demo-wt",
            workspaceUri: "file:///Users/dev/code/demo-wt",
            activeBranch: "main",
            worktrees: ["Repo default", "main", "feat/sync", "feat/sync"]
        )
        XCTAssertEqual(
            multiWorktreeRepo.selectableBranchOptions,
            ["main", "feat/sync", ProjectWorkspace.newWorktreeOptionKey]
        )

        let emptyBranchFallback = ProjectWorkspace(
            id: "demo-empty",
            name: "demo-empty",
            pathDisplay: "~/code/demo-empty",
            workspaceUri: "file:///Users/dev/code/demo-empty",
            activeBranch: "  ",
            worktrees: ["master"]
        )
        XCTAssertEqual(emptyBranchFallback.defaultBranchName, "master")
        XCTAssertEqual(emptyBranchFallback.selectableBranchOptions, ["master", ProjectWorkspace.newWorktreeOptionKey])

        let wsInfo = WorkspaceInfo(
            workspaceUri: "file:///Users/dev/code/demo-develop",
            displayName: "demo-develop",
            activeBranch: "develop"
        )
        XCTAssertEqual(wsInfo.worktrees, ["develop"])
    }
}
