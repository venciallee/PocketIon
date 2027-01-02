import XCTest
@testable import AntigravityData

final class DrawerStickyHeaderResolverTests: XCTestCase {
    func testNoStickyHeadersAtInitialRestPosition() {
        let snapshot = DrawerStickyHeaderResolver.resolve(
            sectionOrder: [.pinned, .projects, .recents],
            sectionBounds: [
                .pinned: DrawerStickyBounds(minY: 140, maxY: 460),
                .projects: DrawerStickyBounds(minY: 472, maxY: 1400),
                .recents: DrawerStickyBounds(minY: 1412, maxY: 1800)
            ],
            sectionHeaderHeights: [.pinned: 30, .projects: 42, .recents: 42],
            projects: [
                DrawerStickyProjectMetrics(
                    id: "demo-app",
                    section: .projects,
                    bounds: DrawerStickyBounds(minY: 514, maxY: 960),
                    headerHeight: 42,
                    isStickyEligible: true
                )
            ]
        )

        XCTAssertEqual(snapshot, .none)
        XCTAssertFalse(snapshot.isVisible)
    }

    func testPinnedSectionSticksAloneWhileScrollingPinnedConversations() {
        let snapshot = DrawerStickyHeaderResolver.resolve(
            sectionOrder: [.pinned, .projects],
            sectionBounds: [
                .pinned: DrawerStickyBounds(minY: -120, maxY: 360),
                .projects: DrawerStickyBounds(minY: 372, maxY: 1200)
            ],
            sectionHeaderHeights: [.pinned: 30, .projects: 42],
            projects: [
                DrawerStickyProjectMetrics(
                    id: "pinned-lib",
                    section: .pinned,
                    bounds: DrawerStickyBounds(minY: 180, maxY: 360),
                    headerHeight: 42,
                    isStickyEligible: true
                )
            ]
        )

        XCTAssertEqual(snapshot.activeSection, .pinned)
        XCTAssertEqual(snapshot.tier1Height, 30)
        XCTAssertEqual(snapshot.tier1OffsetY, 0)
        XCTAssertNil(snapshot.activeProjectId)
    }

    func testPinnedSectionAndPinnedProjectStickTogetherAsTwoTiers() {
        let snapshot = DrawerStickyHeaderResolver.resolve(
            sectionOrder: [.pinned, .projects],
            sectionBounds: [
                .pinned: DrawerStickyBounds(minY: -340, maxY: 280),
                .projects: DrawerStickyBounds(minY: 292, maxY: 1200)
            ],
            sectionHeaderHeights: [.pinned: 30, .projects: 42],
            projects: [
                DrawerStickyProjectMetrics(
                    id: "pinned-lib",
                    section: .pinned,
                    bounds: DrawerStickyBounds(minY: -20, maxY: 280),
                    headerHeight: 42,
                    isStickyEligible: true
                )
            ]
        )

        XCTAssertEqual(snapshot.activeSection, .pinned)
        XCTAssertEqual(snapshot.tier1OffsetY, 0)
        XCTAssertEqual(snapshot.activeProjectId, "pinned-lib")
        XCTAssertEqual(snapshot.tier2Height, 42)
        XCTAssertEqual(snapshot.tier2OffsetY, 0)
    }

    func testProjectsAndActiveProjectStickAndPushOutSmoothlyOnTransition() {
        // Deep inside demo-app -> both Projects (Tier 1) and demo-app (Tier 2) are pinned cleanly.
        let insideFirst = DrawerStickyHeaderResolver.resolve(
            sectionOrder: [.pinned, .projects, .recents],
            sectionBounds: [
                .pinned: DrawerStickyBounds(minY: -900, maxY: -400),
                .projects: DrawerStickyBounds(minY: -220, maxY: 1100),
                .recents: DrawerStickyBounds(minY: 1112, maxY: 1500)
            ],
            sectionHeaderHeights: [.pinned: 30, .projects: 42, .recents: 42],
            projects: [
                DrawerStickyProjectMetrics(
                    id: "demo-app",
                    section: .projects,
                    bounds: DrawerStickyBounds(minY: -178, maxY: 420),
                    headerHeight: 42,
                    isStickyEligible: true
                ),
                DrawerStickyProjectMetrics(
                    id: "sample-svc",
                    section: .projects,
                    bounds: DrawerStickyBounds(minY: 422, maxY: 1100),
                    headerHeight: 42,
                    isStickyEligible: true
                )
            ]
        )
        XCTAssertEqual(insideFirst.activeSection, .projects)
        XCTAssertEqual(insideFirst.tier1OffsetY, 0)
        XCTAssertEqual(insideFirst.activeProjectId, "demo-app")
        XCTAssertEqual(insideFirst.tier2OffsetY, 0)

        // Near bottom of demo-app (maxY = 64 < 42 + 42 = 84) -> Tier 2 pushes up by -20pt while Tier 1 stays pinned.
        let pushingOut = DrawerStickyHeaderResolver.resolve(
            sectionOrder: [.projects, .recents],
            sectionBounds: [
                .projects: DrawerStickyBounds(minY: -576, maxY: 744),
                .recents: DrawerStickyBounds(minY: 756, maxY: 1150)
            ],
            sectionHeaderHeights: [.projects: 42, .recents: 42],
            projects: [
                DrawerStickyProjectMetrics(
                    id: "demo-app",
                    section: .projects,
                    bounds: DrawerStickyBounds(minY: -534, maxY: 64),
                    headerHeight: 42,
                    isStickyEligible: true
                ),
                DrawerStickyProjectMetrics(
                    id: "sample-svc",
                    section: .projects,
                    bounds: DrawerStickyBounds(minY: 66, maxY: 744),
                    headerHeight: 42,
                    isStickyEligible: true
                )
            ]
        )
        XCTAssertEqual(pushingOut.activeSection, .projects)
        XCTAssertEqual(pushingOut.tier1OffsetY, 0)
        XCTAssertEqual(pushingOut.activeProjectId, "demo-app")
        XCTAssertEqual(pushingOut.tier2OffsetY, -20)

        // Collapsed project is skipped for Tier 2 while Projects remains sticky at Tier 1.
        let collapsedSkipped = DrawerStickyHeaderResolver.resolve(
            sectionOrder: [.projects],
            sectionBounds: [.projects: DrawerStickyBounds(minY: -120, maxY: 400)],
            sectionHeaderHeights: [.projects: 42],
            projects: [
                DrawerStickyProjectMetrics(
                    id: "collapsed-repo",
                    section: .projects,
                    bounds: DrawerStickyBounds(minY: 10, maxY: 52),
                    headerHeight: 42,
                    isStickyEligible: false
                )
            ]
        )
        XCTAssertEqual(collapsedSkipped.activeSection, .projects)
        XCTAssertNil(collapsedSkipped.activeProjectId)
    }

    func testRecentsPushesOutProjectsAndSticksAtTier1() {
        let projectsEnding = DrawerStickyHeaderResolver.resolve(
            sectionOrder: [.projects, .recents],
            sectionBounds: [
                .projects: DrawerStickyBounds(minY: -980, maxY: 20),
                .recents: DrawerStickyBounds(minY: 28, maxY: 420)
            ],
            sectionHeaderHeights: [.projects: 42, .recents: 42],
            projects: []
        )
        XCTAssertEqual(projectsEnding.activeSection, .projects)
        XCTAssertEqual(projectsEnding.tier1OffsetY, -22)

        let insideRecents = DrawerStickyHeaderResolver.resolve(
            sectionOrder: [.projects, .recents],
            sectionBounds: [
                .projects: DrawerStickyBounds(minY: -1120, maxY: -120),
                .recents: DrawerStickyBounds(minY: -112, maxY: 280)
            ],
            sectionHeaderHeights: [.projects: 42, .recents: 42],
            projects: []
        )
        XCTAssertEqual(insideRecents.activeSection, .recents)
        XCTAssertEqual(insideRecents.tier1OffsetY, 0)
        XCTAssertNil(insideRecents.activeProjectId)
    }

    // MARK: - Flat list (single LazyVStack) index-range resolution

    /// Pinned header 0, pinned rows 1...9, spacer 10 | Projects header 11, project header 12, rows 13...20.
    private func flatIndexMap() -> DrawerStickyIndexMap {
        var ids = ["section-pinned"]
        ids += (1...9).map { "pinned-conv-\($0)" }
        ids += ["spacer-before-projects", "section-projects", "proj-header-demo-app"]
        ids += (13...20).map { "proj-conv-demo-app-\($0)" }
        return DrawerStickyIndexMap(
            entryIds: ids,
            sections: [
                DrawerStickySectionRange(kind: .pinned, headerIndex: 0, endIndexInclusive: 10),
                DrawerStickySectionRange(kind: .projects, headerIndex: 11, endIndexInclusive: 20)
            ],
            projects: [
                DrawerStickyProjectRange(projectId: "demo-app", section: .projects, headerIndex: 12, endIndexInclusive: 20)
            ]
        )
    }

    func testFlatListHasNoStickyHeaderAtRestPosition() {
        let snapshot = DrawerStickyHeaderResolver.resolveFlatList(
            indexMap: flatIndexMap(),
            framesByIndex: [
                0: DrawerStickyBounds(minY: 140, maxY: 174),
                1: DrawerStickyBounds(minY: 176, maxY: 220),
                2: DrawerStickyBounds(minY: 222, maxY: 266)
            ],
            sectionHeaderHeights: [.pinned: 34, .projects: 42],
            projectHeaderHeights: ["demo-app": 38]
        )

        XCTAssertEqual(snapshot, .none)
    }

    func testFlatListPinsSectionWhoseHeaderScrolledOutOfTheRenderedWindow() {
        var frames: [Int: DrawerStickyBounds] = [4: DrawerStickyBounds(minY: -30, maxY: 14)]
        for index in 5...9 {
            let top = 16 + Double(index - 5) * 46
            frames[index] = DrawerStickyBounds(minY: top, maxY: top + 44)
        }
        frames[10] = DrawerStickyBounds(minY: 244, maxY: 262)
        frames[11] = DrawerStickyBounds(minY: 262, maxY: 304)

        let snapshot = DrawerStickyHeaderResolver.resolveFlatList(
            indexMap: flatIndexMap(),
            framesByIndex: frames,
            sectionHeaderHeights: [.pinned: 34, .projects: 42],
            projectHeaderHeights: [:]
        )

        XCTAssertEqual(snapshot.activeSection, .pinned)
        XCTAssertEqual(snapshot.tier1Height, 34)
        XCTAssertEqual(snapshot.tier1OffsetY, 0)
        XCTAssertNil(snapshot.activeProjectId)
    }

    func testFlatListNextSectionHeaderPushesStickyHeaderOut() {
        let snapshot = DrawerStickyHeaderResolver.resolveFlatList(
            indexMap: flatIndexMap(),
            framesByIndex: [
                8: DrawerStickyBounds(minY: -70, maxY: -26),
                9: DrawerStickyBounds(minY: -24, maxY: 2),
                10: DrawerStickyBounds(minY: 2, maxY: 20),
                11: DrawerStickyBounds(minY: 20, maxY: 62),
                12: DrawerStickyBounds(minY: 64, maxY: 102)
            ],
            sectionHeaderHeights: [.pinned: 34, .projects: 42],
            projectHeaderHeights: [:]
        )

        XCTAssertEqual(snapshot.activeSection, .pinned)
        XCTAssertEqual(snapshot.tier1OffsetY, -14)
    }

    func testFlatListPinsProjectAsSecondTierWhenBothEdgesAreOutsideTheRenderedWindow() {
        var frames: [Int: DrawerStickyBounds] = [:]
        for index in 13...18 {
            let top = -20 + Double(index - 13) * 46
            frames[index] = DrawerStickyBounds(minY: top, maxY: top + 44)
        }

        let snapshot = DrawerStickyHeaderResolver.resolveFlatList(
            indexMap: flatIndexMap(),
            framesByIndex: frames,
            sectionHeaderHeights: [.pinned: 34, .projects: 42],
            projectHeaderHeights: ["demo-app": 38]
        )

        XCTAssertEqual(snapshot.activeSection, .projects)
        XCTAssertEqual(snapshot.tier1Height, 42)
        XCTAssertEqual(snapshot.tier1OffsetY, 0)
        XCTAssertEqual(snapshot.activeProjectId, "demo-app")
        XCTAssertEqual(snapshot.tier2Height, 38)
        XCTAssertEqual(snapshot.tier2OffsetY, 0)
    }

    // MARK: - Content-space boundary frames + single scroll offset resolution

    func testBoundaryEntryIdsOnlyTracksSectionAndProjectEdges() {
        let indexMap = flatIndexMap()
        let boundaries = indexMap.boundaryEntryIds
        XCTAssertEqual(
            boundaries,
            Set([
                "section-pinned",
                "spacer-before-projects",
                "section-projects",
                "proj-header-demo-app",
                "proj-conv-demo-app-20"
            ])
        )
        // Middle conversation rows do not need per-row geometry observation
        XCTAssertFalse(boundaries.contains("pinned-conv-4"))
        XCTAssertFalse(boundaries.contains("proj-conv-demo-app-15"))
    }

    func testContentFramesResolveZeroWorkAtRestPinnedAndTier2PushOut() {
        let indexMap = flatIndexMap()
        // Static content-space bounds of ONLY the 5 boundary rows
        let contentFrames: [Int: DrawerStickyBounds] = [
            0: DrawerStickyBounds(minY: 140, maxY: 174),   // Pinned header (34pt)
            10: DrawerStickyBounds(minY: 588, maxY: 606),  // Pinned trailing spacer
            11: DrawerStickyBounds(minY: 606, maxY: 648),  // Projects header (42pt)
            12: DrawerStickyBounds(minY: 650, maxY: 688),  // demo-app header (38pt)
            20: DrawerStickyBounds(minY: 1056, maxY: 1100) // demo-app last row
        ]

        // 1. At rest (scrollOffsetY = 0) -> no sticky header
        let atRest = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: contentFrames,
            scrollOffsetY: 0,
            sectionHeaderHeights: [.pinned: 34, .projects: 42],
            projectHeaderHeights: ["demo-app": 38]
        )
        XCTAssertEqual(atRest, .none)

        // 2. Scrolled into Pinned (scrollOffsetY = 260) -> Pinned sticks at 0
        let inPinned = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: contentFrames,
            scrollOffsetY: 260,
            sectionHeaderHeights: [.pinned: 34, .projects: 42],
            projectHeaderHeights: ["demo-app": 38]
        )
        XCTAssertEqual(inPinned.activeSection, .pinned)
        XCTAssertEqual(inPinned.tier1OffsetY, 0)
        XCTAssertNil(inPinned.activeProjectId)

        // 3. Approaching Projects section (scrollOffsetY = 586 -> Pinned maxY = 20 < 34) -> pushes up by -14pt
        let pushingProjects = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: contentFrames,
            scrollOffsetY: 586,
            sectionHeaderHeights: [.pinned: 34, .projects: 42],
            projectHeaderHeights: ["demo-app": 38]
        )
        XCTAssertEqual(pushingProjects.activeSection, .pinned)
        XCTAssertEqual(pushingProjects.tier1OffsetY, -14)

        // 4. Deep inside demo-app (scrollOffsetY = 760) -> Projects (Tier 1) + demo-app (Tier 2) pinned
        let inProject = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: contentFrames,
            scrollOffsetY: 760,
            sectionHeaderHeights: [.pinned: 34, .projects: 42],
            projectHeaderHeights: ["demo-app": 38]
        )
        XCTAssertEqual(inProject.activeSection, .projects)
        XCTAssertEqual(inProject.tier1OffsetY, 0)
        XCTAssertEqual(inProject.activeProjectId, "demo-app")
        XCTAssertEqual(inProject.tier2OffsetY, 0)

        // 5. Near end of demo-app (scrollOffsetY = 1040 -> maxY = 60 < 42 + 38 = 80) -> Tier 2 pushes up -20pt
        let pushingTier2 = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: contentFrames,
            scrollOffsetY: 1040,
            sectionHeaderHeights: [.pinned: 34, .projects: 42],
            projectHeaderHeights: ["demo-app": 38]
        )
        XCTAssertEqual(pushingTier2.activeSection, .projects)
        XCTAssertEqual(pushingTier2.tier1OffsetY, 0)
        XCTAssertEqual(pushingTier2.activeProjectId, "demo-app")
        XCTAssertEqual(pushingTier2.tier2OffsetY, -20)
    }

    func testResolveFromContentFramesDerivesEndFromNextHeaderOrSentinelWithoutConversationFrames() {
        let indexMap = flatIndexMap()
        // Provide ONLY header/spacer/list-end-sentinel frames (zero conversation rows measured!).
        // Index 0: section-pinned, 10: spacer-before-projects, 11: section-projects,
        // 12: proj-header-demo-app, 21 (entryIds.count): list-end sentinel.
        let headerAndSentinelFrames: [Int: DrawerStickyBounds] = [
            0: DrawerStickyBounds(minY: 140, maxY: 174),
            10: DrawerStickyBounds(minY: 588, maxY: 606),
            11: DrawerStickyBounds(minY: 606, maxY: 648),
            12: DrawerStickyBounds(minY: 650, maxY: 688),
            indexMap.entryIds.count: DrawerStickyBounds(minY: 1100, maxY: 1100)
        ]

        XCTAssertTrue(indexMap.structuralBoundaryEntryIds.contains(DrawerStickyIndexMap.listEndSentinelId))

        let pushingProjects = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: headerAndSentinelFrames,
            scrollOffsetY: 586,
            sectionHeaderHeights: [:],
            projectHeaderHeights: [:]
        )
        XCTAssertEqual(pushingProjects.activeSection, .pinned)
        XCTAssertEqual(pushingProjects.tier1Height, 34)
        XCTAssertEqual(pushingProjects.tier1OffsetY, -14)

        let inProject = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: headerAndSentinelFrames,
            scrollOffsetY: 760,
            sectionHeaderHeights: [:],
            projectHeaderHeights: [:]
        )
        XCTAssertEqual(inProject.activeSection, .projects)
        XCTAssertEqual(inProject.activeProjectId, "demo-app")
        XCTAssertEqual(inProject.tier2Height, 38)
        XCTAssertEqual(inProject.tier2OffsetY, 0)

        let pushingTier2AtSentinel = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: headerAndSentinelFrames,
            scrollOffsetY: 1040,
            sectionHeaderHeights: [:],
            projectHeaderHeights: [:]
        )
        XCTAssertEqual(pushingTier2AtSentinel.activeSection, .projects)
        XCTAssertEqual(pushingTier2AtSentinel.activeProjectId, "demo-app")
        XCTAssertEqual(pushingTier2AtSentinel.tier2OffsetY, -20)
    }

    func testUnmaterializedRecentsWithMeasuredListEndSentinelNeverSticksAtTopOrPullToRefreshOrProjects() {
        // Layout mimicking real drawer with collapsed Pinned + Projects(demo-app) + unrendered Recents at bottom:
        // 0: spacer-before-pinned, 1: pinned-header, 2: spacer-before-projects,
        // 3: section-projects, 4: proj-header-demo-app, 5...14: demo-app rows,
        // 15: spacer-before-recents, 16: section-recents, 17...20: recents rows,
        // 21 (entryIds.count): listEndSentinelId
        var entryIds: [String] = [
            "spacer-before-pinned",
            "section-pinned",
            "spacer-before-projects",
            "section-projects",
            "proj-header-demo-app"
        ]
        for i in 5...14 { entryIds.append("proj-conv-demo-app-\(i)") }
        entryIds.append("spacer-before-recents")
        entryIds.append("section-recents")
        for i in 17...20 { entryIds.append("recents-conv-\(i)") }

        let indexMap = DrawerStickyIndexMap(
            entryIds: entryIds,
            sections: [
                DrawerStickySectionRange(kind: .projects, headerIndex: 3, endIndexInclusive: 15),
                DrawerStickySectionRange(kind: .recents, headerIndex: 16, endIndexInclusive: 20)
            ],
            projects: [
                DrawerStickyProjectRange(
                    projectId: "demo-app",
                    section: .projects,
                    headerIndex: 4,
                    endIndexInclusive: 14
                )
            ]
        )

        // LazyVStack materialized top headers and eager trailing sentinel, while Recents (15, 16) is offscreen below.
        let initialContentFrames: [Int: DrawerStickyBounds] = [
            0: DrawerStickyBounds(minY: 0, maxY: 12),
            1: DrawerStickyBounds(minY: 12, maxY: 54),
            2: DrawerStickyBounds(minY: 54, maxY: 72),
            3: DrawerStickyBounds(minY: 72, maxY: 114),
            4: DrawerStickyBounds(minY: 114, maxY: 156),
            entryIds.count: DrawerStickyBounds(minY: 2200, maxY: 2200)
        ]

        // 1. At rest (scrollOffsetY = 0): no sticky header should cover Pinned.
        let atRest = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: initialContentFrames,
            scrollOffsetY: 0,
            sectionHeaderHeights: [.projects: 42],
            projectHeaderHeights: ["demo-app": 42]
        )
        XCTAssertEqual(atRest, .none)

        // 2. Pulling down to refresh (scrollOffsetY = -80): no sticky header should clip the refresh orb.
        let pullingDown = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: initialContentFrames,
            scrollOffsetY: -80,
            sectionHeaderHeights: [.projects: 42],
            projectHeaderHeights: ["demo-app": 42]
        )
        XCTAssertEqual(pullingDown, .none)

        // 3. Scrolled into Projects -> demo-app (scrollOffsetY = 200): Projects + demo-app stick; Recents must NOT hijack.
        let inProjects = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: initialContentFrames,
            scrollOffsetY: 200,
            sectionHeaderHeights: [.projects: 42],
            projectHeaderHeights: ["demo-app": 42]
        )
        XCTAssertEqual(inProjects.activeSection, .projects)
        XCTAssertEqual(inProjects.activeProjectId, "demo-app")
        XCTAssertEqual(inProjects.tier1OffsetY, 0)
        XCTAssertEqual(inProjects.tier2OffsetY, 0)

        // 4. Once Recents header is materialized and scrolled past (scrollOffsetY = 1260), Recents sticks normally.
        var scrolledFrames = initialContentFrames
        scrolledFrames[15] = DrawerStickyBounds(minY: 1180, maxY: 1200)
        scrolledFrames[16] = DrawerStickyBounds(minY: 1200, maxY: 1242)
        let inRecents = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: scrolledFrames,
            scrollOffsetY: 1260,
            sectionHeaderHeights: [.projects: 42, .recents: 42],
            projectHeaderHeights: ["demo-app": 42]
        )
        XCTAssertEqual(inRecents.activeSection, .recents)
        XCTAssertNil(inRecents.activeProjectId)
        XCTAssertEqual(inRecents.tier1OffsetY, 0)

        // 5. Even if the list-end sentinel temporarily reports a stale height smaller than Recents header maxY,
        // Recents stays pinned instead of disappearing prematurely.
        var staleSentinelFrames = scrolledFrames
        staleSentinelFrames[entryIds.count] = DrawerStickyBounds(minY: 900, maxY: 900)
        let inRecentsStaleSentinel = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: staleSentinelFrames,
            scrollOffsetY: 1260,
            sectionHeaderHeights: [.projects: 42, .recents: 42],
            projectHeaderHeights: ["demo-app": 42]
        )
        XCTAssertEqual(inRecentsStaleSentinel.activeSection, .recents)
        XCTAssertEqual(inRecentsStaleSentinel.tier1OffsetY, 0)
    }

    func testUnmaterializedLastProjectWithMeasuredSentinelDoesNotHijackTier2() {
        var entryIds: [String] = [
            "section-projects",
            "runtime-local",
            "proj-header-first"
        ]
        for i in 3...8 { entryIds.append("proj-conv-first-\(i)") }
        entryIds.append("proj-header-last")
        for i in 10...14 { entryIds.append("proj-conv-last-\(i)") }

        let indexMap = DrawerStickyIndexMap(
            entryIds: entryIds,
            sections: [
                DrawerStickySectionRange(kind: .projects, headerIndex: 0, endIndexInclusive: 14)
            ],
            projects: [
                DrawerStickyProjectRange(projectId: "first", section: .projects, headerIndex: 2, endIndexInclusive: 8),
                DrawerStickyProjectRange(projectId: "last", section: .projects, headerIndex: 9, endIndexInclusive: 14)
            ]
        )

        // Scrolled just past Projects header (0..42), while `first` (80..120) has not yet reached Tier 1 bottom (42),
        // and `last` (index 9) is offscreen below with only listEndSentinelId measured.
        let contentFrames: [Int: DrawerStickyBounds] = [
            0: DrawerStickyBounds(minY: 0, maxY: 42),
            1: DrawerStickyBounds(minY: 42, maxY: 80),
            2: DrawerStickyBounds(minY: 80, maxY: 120),
            entryIds.count: DrawerStickyBounds(minY: 1600, maxY: 1600)
        ]

        let snapshot = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: contentFrames,
            scrollOffsetY: 20,
            sectionHeaderHeights: [.projects: 42],
            projectHeaderHeights: ["first": 40]
        )
        XCTAssertEqual(snapshot.activeSection, .projects)
        XCTAssertNil(snapshot.activeProjectId)
    }

    func testSidebarTaskStatusHelperCountsOnlyActiveRunningConversations() {
        let summaries = [
            CascadeSummary(
                cascadeId: "cas-running",
                title: "Active task",
                projectSlug: "demo-svc",
                workspaceUri: "file:///Users/dev/code/demo-svc",
                branchName: "main",
                status: .inProgress,
                stepCount: 4
            ),
            CascadeSummary(
                cascadeId: "cas-pending",
                title: "Queued task",
                projectSlug: "demo-svc",
                workspaceUri: "file:///Users/dev/code/demo-svc",
                branchName: "main",
                status: .pending,
                stepCount: 1
            ),
            CascadeSummary(
                cascadeId: "cas-waiting-approval",
                title: "Needs approval",
                projectSlug: "demo-svc",
                workspaceUri: "file:///Users/dev/code/demo-svc",
                branchName: "main",
                status: .inProgress,
                stepCount: 6,
                pendingInteractionTitle: "Approve: git push"
            ),
            CascadeSummary(
                cascadeId: "cas-failed-send",
                title: "Failed send",
                projectSlug: "demo-svc",
                workspaceUri: "file:///Users/dev/code/demo-svc",
                branchName: "main",
                status: .inProgress,
                stepCount: 2
            ),
            CascadeSummary(
                cascadeId: "cas-retrying-send",
                title: "Retrying send",
                projectSlug: "demo-svc",
                workspaceUri: "file:///Users/dev/code/demo-svc",
                branchName: "main",
                status: .pending,
                stepCount: 2
            ),
            CascadeSummary(
                cascadeId: "cas-done-read",
                title: "Finished read task",
                projectSlug: "demo-svc",
                workspaceUri: "file:///Users/dev/code/demo-svc",
                branchName: "main",
                status: .done,
                stepCount: 8,
                isUnread: false
            ),
            CascadeSummary(
                cascadeId: "cas-done-unread",
                title: "Newly completed task",
                projectSlug: "demo-svc",
                workspaceUri: "file:///Users/dev/code/demo-svc",
                branchName: "main",
                status: .done,
                stepCount: 5,
                isUnread: true
            ),
            CascadeSummary(
                cascadeId: "cas-waiting",
                title: "Waiting task",
                projectSlug: "demo-svc",
                workspaceUri: "file:///Users/dev/code/demo-svc",
                branchName: "main",
                status: .waiting,
                stepCount: 3,
                isUnread: true
            )
        ]

        XCTAssertEqual(SidebarTaskStatusHelper.classifyConversation(status: .inProgress), .running)
        XCTAssertEqual(SidebarTaskStatusHelper.classifyConversation(status: .pending), .running)
        XCTAssertEqual(
            SidebarTaskStatusHelper.classifyConversation(status: .inProgress, pendingInteractionTitle: "Approve"),
            .waiting
        )
        XCTAssertEqual(
            SidebarTaskStatusHelper.classifyConversation(status: .waiting, isUnread: true),
            .waiting
        )
        XCTAssertEqual(
            SidebarTaskStatusHelper.classifyConversation(status: .done, isUnread: true),
            .unreadDone
        )
        XCTAssertNil(SidebarTaskStatusHelper.classifyConversation(status: .done, isUnread: false))
        XCTAssertEqual(SidebarTaskStatusHelper.classifyConversation(status: .inProgress, hasFailedSend: true), .failed)
        XCTAssertNil(SidebarTaskStatusHelper.classifyConversation(status: .pending, isRetryingSend: true))

        let counts = SidebarTaskStatusHelper.countStatuses(
            summaries,
            failedCascadeIds: ["cas-failed-send"],
            retryingCascadeIds: ["cas-retrying-send"]
        )
        XCTAssertEqual(counts, SidebarTaskStatusCounts(runningCount: 2, waitingCount: 2, unreadDoneCount: 1, failedCount: 1))
        XCTAssertTrue(counts.hasAny)
        XCTAssertEqual(counts.count(for: .failed), 1)
        XCTAssertEqual(counts.count(for: .running), 2)
        XCTAssertEqual(counts.count(for: .waiting), 2)
        XCTAssertEqual(counts.count(for: .unreadDone), 1)
        XCTAssertEqual(
            SidebarTaskStatusHelper.countRunningConversations(
                summaries,
                failedCascadeIds: ["cas-failed-send"],
                retryingCascadeIds: ["cas-retrying-send"]
            ),
            2
        )
    }

    func testPinnedHeaderAtTopOriginRetainsFrameAcrossCollapseAndReexpand() {
        let expandedEntryIds: [String] = [
            "section-pinned",
            "pinned-conv-1",
            "pinned-conv-2",
            "pinned-conv-3",
            "spacer-before-projects",
            "section-projects",
            "proj-header-demo-app",
            "proj-conv-demo-app-1"
        ]
        let expandedMap = DrawerStickyIndexMap(
            entryIds: expandedEntryIds,
            sections: [
                DrawerStickySectionRange(kind: .pinned, headerIndex: 0, endIndexInclusive: 4),
                DrawerStickySectionRange(kind: .projects, headerIndex: 5, endIndexInclusive: 7)
            ],
            projects: [
                DrawerStickyProjectRange(projectId: "demo-app", section: .projects, headerIndex: 6, endIndexInclusive: 7)
            ]
        )

        let collapsedEntryIds: [String] = [
            "section-pinned",
            "spacer-before-projects",
            "section-projects",
            "proj-header-demo-app",
            "proj-conv-demo-app-1"
        ]
        let collapsedMap = DrawerStickyIndexMap(
            entryIds: collapsedEntryIds,
            sections: [
                DrawerStickySectionRange(kind: .projects, headerIndex: 2, endIndexInclusive: 4)
            ],
            projects: [
                DrawerStickyProjectRange(projectId: "demo-app", section: .projects, headerIndex: 3, endIndexInclusive: 4)
            ]
        )

        // Initial measured structural frames with Pinned at index 0 (minY = 0, height = 46pt).
        var cachedFramesById: [String: DrawerStickyBounds] = [
            "section-pinned": DrawerStickyBounds(minY: 0, maxY: 46),
            "spacer-before-projects": DrawerStickyBounds(minY: 178, maxY: 196),
            "section-projects": DrawerStickyBounds(minY: 196, maxY: 238),
            "proj-header-demo-app": DrawerStickyBounds(minY: 238, maxY: 280),
            DrawerStickyIndexMap.listEndSentinelId: DrawerStickyBounds(minY: 600, maxY: 600)
        ]

        // Collapsing Pinned removes it from active sticky boundaries, but `retainedFrameEntryIds`
        // must keep `"section-pinned"` because its header stays mounted at (0, 46) and won't re-fire geometry.
        XCTAssertFalse(collapsedMap.structuralBoundaryEntryIds.contains("section-pinned"))
        XCTAssertTrue(collapsedMap.retainedFrameEntryIds.contains("section-pinned"))

        cachedFramesById = cachedFramesById.filter { collapsedMap.retainedFrameEntryIds.contains($0.key) }
        XCTAssertEqual(cachedFramesById["section-pinned"], DrawerStickyBounds(minY: 0, maxY: 46))

        // Re-expanding Pinned maps the retained `"section-pinned"` frame back to index 0 without re-measuring it.
        var expandedFramesByIndex: [Int: DrawerStickyBounds] = [:]
        for (idx, id) in expandedMap.entryIds.enumerated() {
            if let frame = cachedFramesById[id] {
                expandedFramesByIndex[idx] = frame
            }
        }
        expandedFramesByIndex[expandedMap.entryIds.count] = cachedFramesById[DrawerStickyIndexMap.listEndSentinelId]

        // At rest (scrollOffsetY = 0): no sticky overlay covers Pinned.
        let atRest = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: expandedMap,
            contentFramesByIndex: expandedFramesByIndex,
            scrollOffsetY: 0,
            sectionHeaderHeights: [.pinned: 46, .projects: 42],
            projectHeaderHeights: ["demo-app": 42]
        )
        XCTAssertEqual(atRest, .none)

        // Scrolling down inside Pinned after collapse->reexpand still activates sticky Pinned at y = 0, height = 46.
        let scrolled = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: expandedMap,
            contentFramesByIndex: expandedFramesByIndex,
            scrollOffsetY: 24,
            sectionHeaderHeights: [.pinned: 46, .projects: 42],
            projectHeaderHeights: ["demo-app": 42]
        )
        XCTAssertEqual(scrolled.activeSection, .pinned)
        XCTAssertEqual(scrolled.tier1Height, 46)
        XCTAssertEqual(scrolled.tier1OffsetY, 0)
    }

    func testScrollResetKeyChangesAcrossScopeAndSearchMutations() {
        let baseKey = DrawerStickyHeaderResolver.scrollResetKey(
            archivedOnly: false,
            filterScopeLabel: "All conversations",
            groupByRawValue: "project",
            hostScopeId: "all-hosts",
            searchQuery: ""
        )
        let archivedKey = DrawerStickyHeaderResolver.scrollResetKey(
            archivedOnly: true,
            filterScopeLabel: "All conversations",
            groupByRawValue: "project",
            hostScopeId: "all-hosts",
            searchQuery: ""
        )
        let groupByKey = DrawerStickyHeaderResolver.scrollResetKey(
            archivedOnly: false,
            filterScopeLabel: "All conversations",
            groupByRawValue: "host",
            hostScopeId: "all-hosts",
            searchQuery: ""
        )
        let cloudScopeKey = DrawerStickyHeaderResolver.scrollResetKey(
            archivedOnly: false,
            filterScopeLabel: "All conversations",
            groupByRawValue: "project",
            hostScopeId: "antigravity-cloud",
            searchQuery: ""
        )
        let searchKey = DrawerStickyHeaderResolver.scrollResetKey(
            archivedOnly: false,
            filterScopeLabel: "All conversations",
            groupByRawValue: "project",
            hostScopeId: "all-hosts",
            searchQuery: "  Rate Limiter  "
        )
        let sameSearchKey = DrawerStickyHeaderResolver.scrollResetKey(
            archivedOnly: false,
            filterScopeLabel: "All conversations",
            groupByRawValue: "project",
            hostScopeId: "all-hosts",
            searchQuery: "rate limiter"
        )

        XCTAssertNotEqual(baseKey, archivedKey)
        XCTAssertNotEqual(baseKey, groupByKey)
        XCTAssertNotEqual(baseKey, cloudScopeKey)
        XCTAssertNotEqual(baseKey, searchKey)
        XCTAssertEqual(searchKey, sameSearchKey)
    }

    func testShrunkenListResetsStickyOverlayAtTop() {
        let entries = [
            "spacer-before-projects",
            "section-projects",
            "proj-header-demo-app",
            "proj-conv-demo-app-run-1"
        ]
        let filteredMap = DrawerStickyIndexMap(
            entryIds: entries,
            sections: [
                DrawerStickySectionRange(kind: .projects, headerIndex: 1, endIndexInclusive: 3)
            ],
            projects: [
                DrawerStickyProjectRange(projectId: "demo-app", section: .projects, headerIndex: 2, endIndexInclusive: 3)
            ]
        )
        let freshFrames: [Int: DrawerStickyBounds] = [
            0: DrawerStickyBounds(minY: 0, maxY: 12),
            1: DrawerStickyBounds(minY: 12, maxY: 54),
            2: DrawerStickyBounds(minY: 54, maxY: 96),
            4: DrawerStickyBounds(minY: 140, maxY: 140)
        ]

        // After scroll reset to y = 0, no sticky overlay should cover the Projects header.
        let atTop = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: filteredMap,
            contentFramesByIndex: freshFrames,
            scrollOffsetY: 0,
            sectionHeaderHeights: [.projects: 42],
            projectHeaderHeights: ["demo-app": 42]
        )
        XCTAssertEqual(atTop, .none)
    }

    func testStickyTitleSwitchesToActiveComputerWhileProjectStaysPinned() {
        let entries = [
            "section-projects",
            "runtime-header-host-mac",
            "proj-header-ledger-svc",
            "proj-conv-ledger-svc-1",
            "proj-conv-ledger-svc-2",
            "spacer-after-computer-host-mac",
            "runtime-header-cloud",
            "proj-header-docs-site",
            "proj-conv-docs-site-1",
        ]
        let map = DrawerStickyIndexMap(
            entryIds: entries,
            sections: [
                DrawerStickySectionRange(kind: .projects, headerIndex: 0, endIndexInclusive: 8)
            ],
            projects: [
                DrawerStickyProjectRange(projectId: "ledger-svc", section: .projects, headerIndex: 2, endIndexInclusive: 4),
                DrawerStickyProjectRange(projectId: "docs-site", section: .projects, headerIndex: 7, endIndexInclusive: 8),
            ],
            computers: [
                DrawerStickyComputerRange(computerId: "computer:host-mac", title: "MacBook Pro", headerIndex: 1, endIndexInclusive: 4),
                DrawerStickyComputerRange(computerId: "computer:cloud", title: "Cloud", headerIndex: 6, endIndexInclusive: 8),
            ]
        )

        // Scrolled into MacBook Pro -> Tier 1 says "MacBook Pro", Tier 2 stays "ledger-svc".
        let insideMac = DrawerStickyHeaderResolver.resolveFlatList(
            indexMap: map,
            framesByIndex: [
                3: DrawerStickyBounds(minY: -10, maxY: 34),
                4: DrawerStickyBounds(minY: 34, maxY: 78),
                5: DrawerStickyBounds(minY: 78, maxY: 90),
                6: DrawerStickyBounds(minY: 90, maxY: 142),
            ],
            sectionHeaderHeights: [.projects: 36],
            projectHeaderHeights: ["ledger-svc": 44, "docs-site": 44]
        )
        XCTAssertEqual(insideMac.activeSection, .projects)
        XCTAssertEqual(insideMac.activeComputerTitle, "MacBook Pro")
        XCTAssertEqual(insideMac.activeProjectId, "ledger-svc")

        // Scrolled into Cloud -> Tier 1 switches to "Cloud", Tier 2 switches to "docs-site".
        let insideCloud = DrawerStickyHeaderResolver.resolveFlatList(
            indexMap: map,
            framesByIndex: [
                8: DrawerStickyBounds(minY: 10, maxY: 54),
            ],
            sectionHeaderHeights: [.projects: 36],
            projectHeaderHeights: ["ledger-svc": 44, "docs-site": 44]
        )
        XCTAssertEqual(insideCloud.activeSection, .projects)
        XCTAssertEqual(insideCloud.activeComputerTitle, "Cloud")
        XCTAssertEqual(insideCloud.activeProjectId, "docs-site")
    }

    func testComputerAndProjectVoiceLabelsKeepStateSeparateAndStatusLast() {
        let counts = SidebarTaskStatusCounts(runningCount: 1, waitingCount: 0, unreadDoneCount: 2, failedCount: 0)
        let macOpen = DeviceGroupingHelper.computerRowVoice(
            title: "MacBook Pro",
            projectCount: 2,
            isCollapsed: false,
            statusCounts: counts,
            hostStatusWord: nil,
            language: .english
        )
        XCTAssertEqual(macOpen, "MacBook Pro, 2 projects")

        let macFoldedOffline = DeviceGroupingHelper.computerRowVoice(
            title: "Mac mini",
            projectCount: 1,
            isCollapsed: true,
            statusCounts: counts,
            hostStatusWord: "Offline",
            language: .english
        )
        XCTAssertEqual(macFoldedOffline, "Mac mini, 1 project, 1 running, 2 unread, Offline")

        let projectFolded = DeviceGroupingHelper.projectRowVoice(
            title: "mobile-app",
            conversationCount: 6,
            isCollapsed: true,
            statusCounts: SidebarTaskStatusCounts(runningCount: 1, waitingCount: 0, unreadDoneCount: 0, failedCount: 0),
            isCloudInline: false,
            language: .english
        )
        XCTAssertEqual(projectFolded, "mobile-app, 6 conversations, 1 running")
        XCTAssertFalse(projectFolded.contains("collapsed"))
        XCTAssertFalse(projectFolded.contains("expanded"))
        XCTAssertEqual(DeviceGroupingHelper.computerCollapseId(isCloud: true, hostKey: "cloud"), "computer:cloud")
        XCTAssertEqual(DeviceGroupingHelper.computerCollapseId(isCloud: false, hostKey: "Mac-1"), "computer:mac-1")
    }
}
