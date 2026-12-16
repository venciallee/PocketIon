import XCTest
@testable import AntigravityData

final class ValueTieredCacheAndMemoryWarningTests: XCTestCase {

    private func makeSteps(cascadeId: String, count: Int, status: CortexStepStatus = .done) -> [CascadeStep] {
        (0..<count).map { idx in
            CascadeStep(
                cascadeId: cascadeId,
                stepIndex: idx,
                type: idx == 0 ? .userInput : .plannerResponse,
                status: idx == count - 1 ? status : .done,
                userInput: idx == 0 ? "Prompt \(cascadeId)" : nil,
                plannerResponse: idx == 0 ? nil : PlannerResponsePayload(response: "Reply \(idx)")
            )
        }
    }

    func testLocalProjectionStoreProtectsHighValueCascadesAndClearsCustomizationsOnSignOut() async throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-cache-tier-test-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let store = LocalProjectionStore(
            storageDirectory: tempDir,
            maxInMemoryStepCascades: 3,
            maxPersistedStepFiles: 4,
            maxPersistedStepsBytes: 10 * 1024 * 1024,
            maxStepCacheAgeSeconds: 7 * 24 * 3600
        )
        await store.updateProtectedCascadeIds(["vip-running"])
        await store.saveProjectedSteps(makeSteps(cascadeId: "vip-running", count: 4, status: .inProgress), for: "vip-running")
        for idx in 1...6 {
            await store.saveProjectedSteps(makeSteps(cascadeId: "read-\(idx)", count: 4), for: "read-\(idx)")
        }

        XCTAssertNotNil(store.peekCachedSteps(cascadeId: "vip-running"))
        let loadedVip = await store.loadProjectedSteps(cascadeId: "vip-running")
        XCTAssertEqual(loadedVip.count, 4)

        // Verify clearCachedProjections also removes customizations_catalog.json and clears RAM cache
        let catalog = CustomizationsCatalog()
        await store.saveCustomizations(catalog)
        let loadedBeforeClear = await store.loadCustomizations()
        XCTAssertNotNil(loadedBeforeClear)
        await store.clearCachedProjections()
        let loadedAfterClear = await store.loadCustomizations()
        XCTAssertNil(loadedAfterClear)
    }

    @MainActor
    func testSessionStoreMemoryWarningPreservesRunningAndUnreadWhileEvictingReadHistory() {
        let store = AntigravitySessionStore.makeLiveStore(kmpEngine: nil)
        var summaries: [CascadeSummary] = [
            CascadeSummary(
                cascadeId: "vip-running",
                title: "Running Task",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .inProgress,
                stepCount: 5,
                updatedAt: Date(timeIntervalSince1970: 1_000)
            ),
            CascadeSummary(
                cascadeId: "vip-unread",
                title: "Completed Unread",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 5,
                updatedAt: Date(timeIntervalSince1970: 1_000),
                isUnread: true
            )
        ]
        store.stepsByCascadeId["vip-running"] = makeSteps(cascadeId: "vip-running", count: 5, status: .inProgress)
        store.stepsByCascadeId["vip-unread"] = makeSteps(cascadeId: "vip-unread", count: 5, status: .done)
        for idx in 1...30 {
            let cid = "read-\(idx)"
            summaries.append(
                CascadeSummary(
                    cascadeId: cid,
                    title: "Read \(idx)",
                    projectSlug: "demo",
                    workspaceUri: "file:///Users/dev/demo",
                    status: .done,
                    stepCount: 5,
                    updatedAt: Date(timeIntervalSince1970: Double(2_000 + idx)),
                    isUnread: false
                )
            )
            store.stepsByCascadeId[cid] = makeSteps(cascadeId: cid, count: 5, status: .done)
        }
        store.summaries = summaries
        store.activeCascadeId = "read-30"

        store.handleMemoryWarning()

        XCTAssertNotNil(store.stepsByCascadeId["vip-running"])
        XCTAssertNotNil(store.stepsByCascadeId["vip-unread"])
        XCTAssertNotNil(store.stepsByCascadeId["read-30"])
        XCTAssertLessThanOrEqual(store.stepsByCascadeId.count, 12)
    }
}
