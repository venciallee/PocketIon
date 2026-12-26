import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

/// A file on the phone that the user picked or shared, with the name to show for it.
public struct AttachmentSource: Sendable, Equatable {
    public let url: URL
    public let name: String

    public init(url: URL, name: String? = nil) {
        self.url = url
        self.name = name ?? url.lastPathComponent
    }
}

/// Turns a picture or a file on the phone into a draft attachment that carries its own bytes.
/// The photo picker, the file picker and the share sheet all go through here.
public enum AttachmentImporter {
    public static let maxFileBytes = 8 * 1024 * 1024
    /// Pictures are made smaller before they are sent, so the original may be larger than other files.
    public static let maxImageBytes = 24 * 1024 * 1024

    public struct PreparedMedia: Sendable {
        public let base64: String
        public let mimeType: String
        public let byteSize: Int
        public let fileExtension: String
    }

    public static func kind(ofFileNamed name: String) -> ComposerAttachmentChip.Kind {
        switch (name as NSString).pathExtension.lowercased() {
        case "pdf": return .pdfDocument
        case "zip": return .archiveZip
        case "png", "jpg", "jpeg", "webp", "heic", "heif", "gif": return .imageScreenshot
        case "m4a", "mp3", "wav", "aac", "flac": return .audioRecording
        case "mp4", "mov", "m4v": return .videoClip
        default: return .genericFile
        }
    }

    public static func maxBytes(forFileNamed name: String) -> Int {
        kind(ofFileNamed: name) == .imageScreenshot ? maxImageBytes : maxFileBytes
    }

    /// `nil` when the file cannot be opened, is empty, or is too large.
    public static func chip(
        from source: AttachmentSource,
        takenLabels: Set<String>,
        expectedTotalImages: Int
    ) async -> ComposerAttachmentChip? {
        let kind = kind(ofFileNamed: source.name)
        let prepared = await Task.detached(priority: .userInitiated) {
            prepareFile(source, expectedTotalImages: expectedTotalImages)
        }.value
        guard let prepared else { return nil }
        let originalExtension = (source.name as NSString).pathExtension.lowercased()
        let stem = (source.name as NSString).deletingPathExtension
        let isHEIC = originalExtension == "heic" || originalExtension == "heif"
        let label = isHEIC ? "\(stem).\(prepared.fileExtension)" : source.name
        let freeLabel = takenLabels.contains(label)
            ? uniqueLabel(base: stem, fileExtension: prepared.fileExtension, taken: takenLabels)
            : label
        let chipId = UUID().uuidString
        return ComposerAttachmentChip(
            id: chipId,
            kind: kind,
            label: freeLabel,
            targetUri: "attachment://file/\(chipId)/\(freeLabel)",
            mimeType: prepared.mimeType,
            byteSize: prepared.byteSize,
            inlineBase64Data: prepared.base64
        )
    }

    public static func uniqueLabel(base: String, fileExtension: String, taken: Set<String>) -> String {
        let cleanBase = base.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "photo" : base
        let cleanExtension = fileExtension.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "jpg" : fileExtension
        var counter = 1
        while taken.contains("\(cleanBase)-\(counter).\(cleanExtension)") { counter += 1 }
        return "\(cleanBase)-\(counter).\(cleanExtension)"
    }

    /// Compresses pictures again when all of them together no longer fit in one message.
    public static func rebalanced(_ chips: [ComposerAttachmentChip]) async -> [ComposerAttachmentChip] {
        guard InlineMediaBudget.totalInlineImageRawBytes(in: chips) > InlineMediaBudget.maxTotalTurnImageBytes else {
            return chips
        }
        let imageCount = chips.filter(\.isInlineImage).count
        guard imageCount > 0 else { return chips }
        let budget = InlineMediaBudget.perImageByteBudget(totalImageCount: imageCount)
        return await Task.detached(priority: .userInitiated) {
            chips.map { chip -> ComposerAttachmentChip in
                guard chip.isInlineImage, let base64 = chip.inlineBase64Data else { return chip }
                let currentBytes = chip.byteSize ?? InlineMediaBudget.estimatedRawBytesFromBase64(base64.count)
                guard currentBytes > budget,
                      let raw = Data(base64Encoded: base64),
                      let smaller = prepareImage(
                          from: raw,
                          preferredMimeType: chip.mimeType,
                          expectedTotalImages: imageCount
                      ) else {
                    return chip
                }
                var updated = chip
                updated.mimeType = smaller.mimeType
                updated.byteSize = smaller.byteSize
                updated.inlineBase64Data = smaller.base64
                return updated
            }
        }.value
    }

    private static func prepareFile(_ source: AttachmentSource, expectedTotalImages: Int) -> PreparedMedia? {
        let accessed = source.url.startAccessingSecurityScopedResource()
        defer {
            if accessed { source.url.stopAccessingSecurityScopedResource() }
        }
        let fileExtension = (source.name as NSString).pathExtension.lowercased()
        let mimeType = UTType(filenameExtension: fileExtension)?.preferredMIMEType ?? "application/octet-stream"
        let limit = maxBytes(forFileNamed: source.name)
        // Ask for the size first, so a huge file is never read into memory.
        let size = (try? source.url.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0
        guard size <= limit,
              let data = try? Data(contentsOf: source.url),
              !data.isEmpty, data.count <= limit else {
            return nil
        }
        if kind(ofFileNamed: source.name) == .imageScreenshot {
            return prepareImage(from: data, preferredMimeType: mimeType, expectedTotalImages: expectedTotalImages)
        }
        return PreparedMedia(
            base64: data.base64EncodedString(),
            mimeType: mimeType,
            byteSize: data.count,
            fileExtension: fileExtension.isEmpty ? "bin" : fileExtension
        )
    }

    // MARK: - Pictures

    /// Tried in this order until the picture fits: how much smaller, and the JPEG qualities to try at that size.
    private static let encodingPlan: [(scale: Double, qualities: [Double])] = [
        (1.0, [0.88, 0.82, 0.74, 0.66]),
        (0.82, [0.82, 0.74, 0.64]),
        (0.66, [0.76, 0.66, 0.56]),
        (0.50, [0.68, 0.56, 0.44]),
    ]

    /// Makes a picture fit into a message together with `expectedTotalImages - 1` others: all pictures of one
    /// message stay within `InlineMediaBudget`, so double Base64 encoding over the desktop's cloud relay
    /// stays under gRPC's 4 MB limit. `nil` when the bytes are not a picture.
    public static func prepareImage(
        from rawData: Data,
        preferredMimeType: String?,
        expectedTotalImages: Int = 1
    ) -> PreparedMedia? {
        guard let source = CGImageSourceCreateWithData(rawData as CFData, nil),
              CGImageSourceGetCount(source) > 0,
              let original = pictureInfo(source) else { return nil }
        let budget = InlineMediaBudget.perImageByteBudget(totalImageCount: expectedTotalImages)
        let mimeType = (preferredMimeType ?? "").lowercased()
        let isPNG = mimeType == "image/png"
        let isStandardWebImage = isPNG || mimeType == "image/jpeg" || mimeType == "image/jpg"
        if isStandardWebImage, original.isUpright, rawData.count <= budget,
           original.largestSide <= InlineMediaBudget.maxPassthroughDimensionPx {
            return media(rawData, type: isPNG ? .png : .jpeg)
        }

        let largestSide = min(original.largestSide, InlineMediaBudget.maxDimensionPx(forByteBudget: budget))
        var smallestSoFar: Data?
        for step in encodingPlan {
            let side = max(1, Int((Double(largestSide) * step.scale).rounded()))
            guard let picture = uprightPicture(source, largestSide: side) else { return nil }
            if isPNG, step.scale == 1.0, picture.width * picture.height <= InlineMediaBudget.maxPngPreservePixels,
               let png = encode(picture, as: .png), png.count <= budget {
                return media(png, type: .png)
            }
            guard let opaque = withoutTransparency(picture) else { return nil }
            for quality in step.qualities {
                guard let jpeg = encode(opaque, as: .jpeg, quality: quality) else { return nil }
                if jpeg.count <= budget { return media(jpeg, type: .jpeg) }
                smallestSoFar = jpeg
            }
        }
        return smallestSoFar.map { media($0, type: .jpeg) }
    }

    private static func pictureInfo(_ source: CGImageSource) -> (largestSide: Int, isUpright: Bool)? {
        let index = CGImageSourceGetPrimaryImageIndex(source)
        guard let properties = CGImageSourceCopyPropertiesAtIndex(source, index, nil) as? [CFString: Any],
              let width = properties[kCGImagePropertyPixelWidth] as? Int,
              let height = properties[kCGImagePropertyPixelHeight] as? Int,
              width > 0, height > 0 else { return nil }
        let orientation = properties[kCGImagePropertyOrientation] as? UInt32 ?? CGImagePropertyOrientation.up.rawValue
        return (max(width, height), orientation == CGImagePropertyOrientation.up.rawValue)
    }

    /// Read at the size asked for, so a very large photo is never unpacked in full.
    private static func uprightPicture(_ source: CGImageSource, largestSide: Int) -> CGImage? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: largestSide,
        ]
        return CGImageSourceCreateThumbnailAtIndex(
            source,
            CGImageSourceGetPrimaryImageIndex(source),
            options as CFDictionary
        )
    }

    /// JPEG knows no transparency and is read everywhere in sRGB.
    private static func withoutTransparency(_ picture: CGImage) -> CGImage? {
        guard let colors = CGColorSpace(name: CGColorSpace.sRGB),
              let context = CGContext(
                  data: nil,
                  width: picture.width,
                  height: picture.height,
                  bitsPerComponent: 8,
                  bytesPerRow: 0,
                  space: colors,
                  bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
              ) else { return nil }
        context.draw(picture, in: CGRect(x: 0, y: 0, width: picture.width, height: picture.height))
        return context.makeImage()
    }

    private static func encode(_ picture: CGImage, as type: UTType, quality: Double? = nil) -> Data? {
        let data = NSMutableData()
        guard let destination = CGImageDestinationCreateWithData(data, type.identifier as CFString, 1, nil) else {
            return nil
        }
        let options = quality.map { [kCGImageDestinationLossyCompressionQuality: $0] as CFDictionary }
        CGImageDestinationAddImage(destination, picture, options)
        return CGImageDestinationFinalize(destination) ? data as Data : nil
    }

    private static func media(_ data: Data, type: UTType) -> PreparedMedia {
        PreparedMedia(
            base64: data.base64EncodedString(),
            mimeType: type == .png ? "image/png" : "image/jpeg",
            byteSize: data.count,
            fileExtension: type == .png ? "png" : "jpg"
        )
    }
}

extension ComposerAttachmentChip {
    /// A picture whose bytes are in the attachment itself.
    public var isInlineImage: Bool {
        kind == .imageScreenshot && !(inlineBase64Data ?? "").isEmpty
    }
}
