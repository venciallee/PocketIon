import CoreGraphics
import Foundation
import ImageIO
import Testing
import UniformTypeIdentifiers
@testable import AntigravityData

/// Pictures are made to fit into a message before they are sent.
struct AttachmentImporterTests {

    @Test("A small upright picture is sent as it is", arguments: [("image/png", UTType.png), ("image/jpeg", UTType.jpeg)])
    func smallPictureIsUntouched(mimeType: String, type: UTType) throws {
        let original = try picture(width: 300, height: 200, type: type)
        let prepared = try #require(AttachmentImporter.prepareImage(from: original, preferredMimeType: mimeType))
        #expect(Data(base64Encoded: prepared.base64) == original)
        #expect(prepared.mimeType == mimeType)
    }

    @Test("A large photo is made to fit, alone and with nine others", arguments: [1, 10])
    func largePhotoFits(count: Int) throws {
        let original = try picture(width: 4000, height: 3000, type: .jpeg, isNoise: true)
        let budget = InlineMediaBudget.perImageByteBudget(totalImageCount: count)
        #expect(original.count > budget)

        let prepared = try #require(
            AttachmentImporter.prepareImage(from: original, preferredMimeType: "image/jpeg", expectedTotalImages: count)
        )

        #expect(prepared.byteSize <= budget)
        #expect(prepared.mimeType == "image/jpeg")
        #expect(prepared.fileExtension == "jpg")
        let size = try pixelSize(of: prepared)
        #expect(max(size.width, size.height) <= InlineMediaBudget.maxDimensionPx(forByteBudget: budget))
        #expect(abs(Double(size.width) / Double(size.height) - 4.0 / 3.0) < 0.01)
    }

    @Test("A photo taken with the phone on its side comes out upright")
    func sidewaysPhotoIsTurned() throws {
        let sideways = try picture(width: 400, height: 200, type: .jpeg, orientation: .right)
        let prepared = try #require(AttachmentImporter.prepareImage(from: sideways, preferredMimeType: "image/jpeg"))
        let size = try pixelSize(of: prepared)
        #expect(size.width == 200)
        #expect(size.height == 400)
    }

    @Test("A HEIC photo is sent as JPEG, which every model reads")
    func heicBecomesJPEG() throws {
        let photo = try picture(width: 300, height: 200, type: .heic)
        let prepared = try #require(AttachmentImporter.prepareImage(from: photo, preferredMimeType: "image/heic"))
        #expect(prepared.mimeType == "image/jpeg")
        #expect(try pixelSize(of: prepared) == (300, 200))
    }

    @Test("A wide screenshot stays a PNG when it fits")
    func screenshotStaysPNG() throws {
        let wide = try picture(width: 4000, height: 1000, type: .png)
        let prepared = try #require(AttachmentImporter.prepareImage(from: wide, preferredMimeType: "image/png"))
        #expect(prepared.mimeType == "image/png")
        #expect(try pixelSize(of: prepared) == (2048, 512))
    }

    @Test("What is not a picture is refused", arguments: [Data(), Data("not a picture".utf8)])
    func notAPicture(data: Data) {
        #expect(AttachmentImporter.prepareImage(from: data, preferredMimeType: "image/png") == nil)
    }

    // MARK: - Made-up pictures

    private func picture(
        width: Int,
        height: Int,
        type: UTType,
        isNoise: Bool = false,
        orientation: CGImagePropertyOrientation = .up
    ) throws -> Data {
        var generator = SystemRandomNumberGenerator()
        let pixels = (0..<(width * height)).map { index -> UInt32 in
            isNoise ? generator.next() : (index % width < width / 2 ? 0xFF33_66CC : 0xFFCC_9933)
        }
        let context = try #require(CGContext(
            data: nil,
            width: width,
            height: height,
            bitsPerComponent: 8,
            bytesPerRow: width * 4,
            space: CGColorSpace(name: CGColorSpace.sRGB)!,
            bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
        ))
        pixels.withUnsafeBytes { bytes in
            context.data?.copyMemory(from: bytes.baseAddress!, byteCount: bytes.count)
        }
        let data = NSMutableData()
        let destination = try #require(CGImageDestinationCreateWithData(data, type.identifier as CFString, 1, nil))
        let properties = [kCGImagePropertyOrientation: orientation.rawValue] as CFDictionary
        CGImageDestinationAddImage(destination, try #require(context.makeImage()), properties)
        #expect(CGImageDestinationFinalize(destination))
        return data as Data
    }

    private func pixelSize(of media: AttachmentImporter.PreparedMedia) throws -> (width: Int, height: Int) {
        let data = try #require(Data(base64Encoded: media.base64))
        #expect(data.count == media.byteSize)
        let source = try #require(CGImageSourceCreateWithData(data as CFData, nil))
        let image = try #require(CGImageSourceCreateImageAtIndex(source, 0, nil))
        return (image.width, image.height)
    }
}
