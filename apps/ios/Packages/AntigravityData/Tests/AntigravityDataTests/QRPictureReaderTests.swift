#if canImport(CoreImage) && canImport(Vision)
import CoreImage
import CoreImage.CIFilterBuiltins
import Foundation
import Testing
@testable import AntigravityData

struct QRPictureReaderTests {
    private let ours = "https://antigravity.google.com/r/11111111-2222-3333-4444-555555555555"

    @Test("The code in a picture is read")
    func theCodeIsRead() async throws {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(ours.utf8)
        let code = try #require(filter.outputImage).transformed(by: CGAffineTransform(scaleX: 8, y: 8))
        let page = CIImage(color: .white).cropped(to: code.extent.insetBy(dx: -40, dy: -40))
        #expect(try await QRPictureReader.codes(in: png(code.composited(over: page))) == [ours])
    }

    @Test("A picture without a code gives none")
    func aPictureWithoutACode() async throws {
        let page = CIImage(color: .white).cropped(to: CGRect(x: 0, y: 0, width: 200, height: 200))
        #expect(try await QRPictureReader.codes(in: png(page)).isEmpty)
    }

    @Test("What is no picture is an error, not a picture without a code")
    func whatIsNoPicture() async {
        await #expect(throws: (any Error).self) {
            try await QRPictureReader.codes(in: Data("not a picture".utf8))
        }
    }

    private func png(_ image: CIImage) throws -> Data {
        let space = try #require(CGColorSpace(name: CGColorSpace.sRGB))
        return try #require(CIContext().pngRepresentation(of: image, format: .RGBA8, colorSpace: space))
    }
}
#endif
