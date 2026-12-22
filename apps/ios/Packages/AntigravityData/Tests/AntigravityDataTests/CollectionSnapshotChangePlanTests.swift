import Testing
@testable import AntigravityData

struct CollectionSnapshotChangePlanTests {
    private enum StubReuseKind: Equatable {
        case userPrompt
        case assistantMarkdown
        case assistantRichEmbed
        case interactiveOrSpecial
        case chrome
    }

    @Test
    func streamingMarkdownToRichEmbedRoutesToReloadNotReconfigure() {
        let plan = CollectionSnapshotChangePlan.plan(
            newIds: ["slot-top", "step-1-user", "step-2-planner"],
            previousReuseKindById: [
                "slot-top": StubReuseKind.chrome,
                "step-1-user": .userPrompt,
                "step-2-planner": .assistantMarkdown,
            ],
            newReuseKindById: [
                "slot-top": StubReuseKind.chrome,
                "step-1-user": .userPrompt,
                "step-2-planner": .assistantRichEmbed,
            ],
            hasPayloadChanged: { $0 == "step-2-planner" }
        )

        #expect(plan.reloadIds == ["step-2-planner"])
        #expect(plan.reconfigureIds.isEmpty)
        #expect(!plan.isEmpty)
    }

    @Test
    func waitingInteractionResolutionRoutesToReloadWhileSiblingStaysReconfigure() {
        let plan = CollectionSnapshotChangePlan.plan(
            newIds: ["step-10-notify", "step-11-planner", "live-line", "step-12-new"],
            previousReuseKindById: [
                "step-10-notify": StubReuseKind.interactiveOrSpecial,
                "step-11-planner": .assistantMarkdown,
                "live-line": .chrome,
                "step-9-removed": .assistantMarkdown,
            ],
            newReuseKindById: [
                "step-10-notify": StubReuseKind.assistantMarkdown,
                "step-11-planner": .assistantMarkdown,
                "live-line": .chrome,
                "step-12-new": .assistantMarkdown,
            ],
            hasPayloadChanged: { id in
                id == "step-10-notify" || id == "live-line"
            }
        )

        #expect(plan.reloadIds == ["step-10-notify"])
        #expect(plan.reconfigureIds == ["live-line"])
        #expect(Set(plan.reloadIds).isDisjoint(with: plan.reconfigureIds))
    }

    @Test
    func reuseKindChangeForcesReloadEvenWhenPayloadComparatorReturnsFalse() {
        let plan = CollectionSnapshotChangePlan.plan(
            newIds: ["step-5"],
            previousReuseKindById: ["step-5": StubReuseKind.assistantMarkdown],
            newReuseKindById: ["step-5": StubReuseKind.interactiveOrSpecial],
            hasPayloadChanged: { _ in false }
        )

        #expect(plan.reloadIds == ["step-5"])
        #expect(plan.reconfigureIds.isEmpty)
    }

    @Test
    func sameKindPayloadChangeUsesInPlaceReconfigureOnly() {
        let plan = CollectionSnapshotChangePlan.plan(
            newIds: ["slot-top", "step-1", "step-2"],
            previousReuseKindById: [
                "slot-top": StubReuseKind.chrome,
                "step-1": .userPrompt,
                "step-2": .assistantMarkdown,
            ],
            newReuseKindById: [
                "slot-top": StubReuseKind.chrome,
                "step-1": .userPrompt,
                "step-2": .assistantMarkdown,
            ],
            hasPayloadChanged: { $0 == "step-2" }
        )

        #expect(plan.reloadIds.isEmpty)
        #expect(plan.reconfigureIds == ["step-2"])
    }

    @Test
    func duplicateIncomingIdsAreDeduplicatedBeforeClassification() {
        let plan = CollectionSnapshotChangePlan.plan(
            newIds: ["step-1", "step-1", "step-2", "step-2"],
            previousReuseKindById: [
                "step-1": StubReuseKind.assistantMarkdown,
                "step-2": .assistantMarkdown,
            ],
            newReuseKindById: [
                "step-1": StubReuseKind.assistantRichEmbed,
                "step-2": .assistantMarkdown,
            ],
            hasPayloadChanged: { _ in true }
        )

        #expect(plan.reloadIds == ["step-1"])
        #expect(plan.reconfigureIds == ["step-2"])
    }

    @Test
    func missingNewReuseKindForSurvivingItemFallsBackToSafeReload() {
        let plan = CollectionSnapshotChangePlan.plan(
            newIds: ["step-1"],
            previousReuseKindById: ["step-1": StubReuseKind.assistantMarkdown],
            newReuseKindById: [:],
            hasPayloadChanged: { _ in true }
        )

        #expect(plan.reloadIds == ["step-1"])
        #expect(plan.reconfigureIds.isEmpty)
    }

    @Test
    func unchangedSnapshotProducesEmptyPlan() {
        let plan = CollectionSnapshotChangePlan.plan(
            newIds: ["step-1", "step-2"],
            previousReuseKindById: [
                "step-1": StubReuseKind.userPrompt,
                "step-2": .assistantMarkdown,
            ],
            newReuseKindById: [
                "step-1": StubReuseKind.userPrompt,
                "step-2": .assistantMarkdown,
            ],
            hasPayloadChanged: { _ in false }
        )

        #expect(plan.isEmpty)
        #expect(plan.reloadIds.isEmpty)
        #expect(plan.reconfigureIds.isEmpty)
    }
}
