import XCTest
@testable import AntigravityData

final class OfficePageCountTests: XCTestCase {
    #if canImport(Darwin)
    func testReadsThePagesWordWroteBesideTheText() throws {
        XCTAssertEqual(OfficePageCount.read(try archive(packed)), 4)
    }
    #endif

    func testReadsAnEntryThatIsNotPacked() throws {
        XCTAssertEqual(OfficePageCount.read(try archive(stored)), 4)
    }

    func testReadsASliceOfOtherData() throws {
        let data = Data([1, 2, 3]) + (try archive(stored))
        XCTAssertEqual(OfficePageCount.read(data.dropFirst(3)), 4)
    }

    func testADocumentThatDoesNotSay() throws {
        XCTAssertNil(OfficePageCount.read(try archive(silent)))
    }

    func testDamagedFilesAreOrdinaryFiles() throws {
        let whole = try archive(stored)
        XCTAssertNil(OfficePageCount.read(Data()))
        XCTAssertNil(OfficePageCount.read(Data("not an archive, only a line of text".utf8)))
        // The end is a comment nobody needs.
        let needed = whole.count - "made for a test".utf8.count
        for length in 0..<needed { XCTAssertNil(OfficePageCount.read(whole.prefix(length))) }
        for index in whole.indices {
            var changed = whole
            changed[index] = 0xFF
            _ = OfficePageCount.read(changed)
        }
    }

    private func archive(_ base64: String) throws -> Data {
        try XCTUnwrap(Data(base64Encoded: base64, options: .ignoreUnknownCharacters))
    }

    private let packed = """
        UEsDBBQAAAAIAAAAIVyB1eWbGAAAAAkBAAARAAAAd29yZC9kb2N1bWVudC54bWyzKbdKyU8uzU3NK7GzKbcq0B9JpD6S5wFQSwME
        FAAAAAgAAAAhXHYOiPFPAAAAaAAAABAAAABkb2NQcm9wcy9hcHAueG1ss7GvyM1RKEstKs7Mz7NVMtQzULK3swkoyi9ILSrJTC22
        swnJL0nMCcnMTbUzttFHcGwCEtOB0iY2+hCGTXh+UUqxnaWBgY0+hAmUQRgDAFBLAQIUAxQAAAAIAAAAIVyB1eWbGAAAAAkBAAAR
        AAAAAAAAAAAAAACAAQAAAAB3b3JkL2RvY3VtZW50LnhtbFBLAQIUAxQAAAAIAAAAIVx2DojxTwAAAGgAAAAQAAAAAAAAAAAAAACA
        AUcAAABkb2NQcm9wcy9hcHAueG1sUEsFBgAAAAACAAIAfQAAAMQAAAAAAA==
        """

    private let stored = """
        UEsDBBQAAAAAAAAAIVyB1eWbCQEAAAkBAAARAAAAd29yZC9kb2N1bWVudC54bWw8dzpkb2N1bWVudD48dzpwLz48dzpwLz48dzpw
        Lz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48
        dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpw
        Lz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48
        L3c6ZG9jdW1lbnQ+UEsDBBQAAAAAAAAAIVx2DojxaAAAAGgAAAAQAAAAZG9jUHJvcHMvYXBwLnhtbDw/eG1sIHZlcnNpb249IjEu
        MCI/PjxQcm9wZXJ0aWVzPjxUb3RhbFRpbWU+MzwvVG90YWxUaW1lPjxQYWdlcz40PC9QYWdlcz48V29yZHM+OTAwPC9Xb3Jkcz48
        L1Byb3BlcnRpZXM+UEsBAhQDFAAAAAAAAAAhXIHV5ZsJAQAACQEAABEAAAAAAAAAAAAAAIABAAAAAHdvcmQvZG9jdW1lbnQueG1s
        UEsBAhQDFAAAAAAAAAAhXHYOiPFoAAAAaAAAABAAAAAAAAAAAAAAAIABOAEAAGRvY1Byb3BzL2FwcC54bWxQSwUGAAAAAAIAAgB9
        AAAAzgEAAA8AbWFkZSBmb3IgYSB0ZXN0
        """

    private let silent = """
        UEsDBBQAAAAAAAAAIVyB1eWbCQEAAAkBAAARAAAAd29yZC9kb2N1bWVudC54bWw8dzpkb2N1bWVudD48dzpwLz48dzpwLz48dzpw
        Lz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48
        dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpw
        Lz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48dzpwLz48
        L3c6ZG9jdW1lbnQ+UEsDBBQAAAAAAAAAIVx+EdjxKwAAACsAAAAQAAAAZG9jUHJvcHMvYXBwLnhtbDxQcm9wZXJ0aWVzPjxXb3Jk
        cz45MDA8L1dvcmRzPjwvUHJvcGVydGllcz5QSwECFAMUAAAAAAAAACFcgdXlmwkBAAAJAQAAEQAAAAAAAAAAAAAAgAEAAAAAd29y
        ZC9kb2N1bWVudC54bWxQSwECFAMUAAAAAAAAACFcfhHY8SsAAAArAAAAEAAAAAAAAAAAAAAAgAE4AQAAZG9jUHJvcHMvYXBwLnht
        bFBLBQYAAAAAAgACAH0AAACRAQAAAAA=
        """
}
