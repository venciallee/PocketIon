import XCTest
@testable import AntigravityData

final class HostCapabilityPagingAndTraceTests: XCTestCase {

    func testHostCapabilityProfileBackwardsCompatibleDecodingAndPagingSemantics() throws {
        // Legacy persisted JSON without the new P0-1 paging fields must decode cleanly.
        let legacyJSON = """
        {
            "hostKey": "host-1",
            "reportedVersion": "2.38.0",
            "isCompanionBridge": false,
            "bridgeSupportedMethods": [],
            "supportedMethods": ["StreamAgentStateUpdates"],
            "unsupportedMethods": [],
            "strippedFieldsByMethod": {},
            "downgradedEnumsByMethod": {},
            "passiveSignals": [],
            "binaryProtobufStepsUnsupported": false,
            "updatedAt": 0
        }
        """
        let decoded = try JSONDecoder().decode(HostCapabilityProfile.self, from: Data(legacyJSON.utf8))
        XCTAssertEqual(decoded.hostKey, "host-1")
        XCTAssertEqual(decoded.pageUpdateSemantics, .unknown)
        XCTAssertNil(decoded.supportsNegativeStreamStartIndex)
        XCTAssertFalse(decoded.stepOffsetIgnored)

        var profile = decoded
        profile.recordPageUpdateSemantics(.deltaOnly)
        profile.recordNegativeStreamStartSupport(true)
        profile.recordStepOffsetIgnored(true)
        XCTAssertEqual(profile.pageUpdateSemantics, .deltaOnly)
        XCTAssertEqual(profile.supportsNegativeStreamStartIndex, true)
        XCTAssertTrue(profile.stepOffsetIgnored)

        // Version upgrade resets runtime paging probes so newer host capabilities re-verify.
        profile.updateReportedVersion("2.39.0")
        XCTAssertEqual(profile.pageUpdateSemantics, .unknown)
        XCTAssertNil(profile.supportsNegativeStreamStartIndex)
        XCTAssertFalse(profile.stepOffsetIgnored)
    }

    func testClassifyPageUpdateResponseMatchesKmpParity() {
        XCTAssertEqual(
            HostCapabilityProfile.classifyPageUpdateResponse(
                requestedStart: 3601,
                requestedEndExclusive: 3651,
                previousMinIndex: 3651,
                previousMaxIndex: 3700,
                returnedIndices: Array(3601..<3651)
            ),
            .deltaOnly
        )
        XCTAssertEqual(
            HostCapabilityProfile.classifyPageUpdateResponse(
                requestedStart: 3601,
                requestedEndExclusive: 3651,
                previousMinIndex: 3651,
                previousMaxIndex: 3700,
                returnedIndices: Array(3601...3700)
            ),
            .cumulativeSnapshot
        )
    }

    func testMergeProfileCombinesKmpAndSwiftObservations() {
        var swiftProfile = HostCapabilityProfile(hostKey: "host-a", reportedVersion: "2.38.0")
        swiftProfile.recordMethodSupported("GetWorkspaceInfos")

        var kmpProfile = HostCapabilityProfile(hostKey: "host-a", reportedVersion: "2.38.0")
        kmpProfile.recordMethodUnsupported("ForkConversation")
        kmpProfile.recordPageUpdateSemantics(.deltaOnly)
        kmpProfile.recordStepOffsetIgnored(true)

        swiftProfile.merge(from: kmpProfile)
        XCTAssertTrue(swiftProfile.supportedMethods.contains("GetWorkspaceInfos"))
        XCTAssertTrue(swiftProfile.unsupportedMethods.contains("ForkConversation"))
        XCTAssertEqual(swiftProfile.pageUpdateSemantics, .deltaOnly)
        XCTAssertTrue(swiftProfile.stepOffsetIgnored)
    }
}
