import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
import ImageIO
#endif

// MARK: - Unified Image Preview Model & Cache

public struct ImagePreviewItem: Identifiable, Hashable, Sendable {
    public let id: String
    public let title: String
    public let mimeType: String
    public let inlineBase64Data: String?
    public let thumbnailBase64Data: String?
    public let binaryData: Data?
    public let remoteURL: URL?
    public let hostResourceURI: String?
    public let stepIndex: Int?

    public init(
        id: String,
        title: String,
        mimeType: String = "image/jpeg",
        inlineBase64Data: String? = nil,
        thumbnailBase64Data: String? = nil,
        binaryData: Data? = nil,
        remoteURL: URL? = nil,
        hostResourceURI: String? = nil,
        stepIndex: Int? = nil
    ) {
        self.id = id
        self.title = title
        self.mimeType = mimeType
        self.inlineBase64Data = inlineBase64Data
        self.thumbnailBase64Data = thumbnailBase64Data
        self.binaryData = binaryData
        self.remoteURL = remoteURL
        self.hostResourceURI = hostResourceURI
        self.stepIndex = stepIndex
    }

    public static func fromComposerChip(_ chip: ComposerAttachmentChip) -> ImagePreviewItem {
        let lower = chip.targetUri.lowercased()
        let remote: URL? = (lower.hasPrefix("https://") || lower.hasPrefix("http://"))
            ? URL(string: chip.targetUri)
            : nil
        let hostUri: String? = (remote == nil && (lower.hasPrefix("file://") || lower.hasPrefix("data:")))
            ? chip.targetUri
            : nil
        return ImagePreviewItem(
            id: chip.id,
            title: chip.label,
            mimeType: chip.mimeType ?? "image/jpeg",
            inlineBase64Data: chip.inlineBase64Data,
            thumbnailBase64Data: nil,
            binaryData: nil,
            remoteURL: remote,
            hostResourceURI: hostUri
        )
    }

    public static func fromStepMedia(_ media: StepMediaAttachment, stepIndex: Int? = nil) -> ImagePreviewItem {
        let rawUri = media.uri?.trimmingCharacters(in: .whitespacesAndNewlines)
        let lower = (rawUri ?? "").lowercased()
        let remote: URL? = (lower.hasPrefix("https://") || lower.hasPrefix("http://"))
            ? rawUri.flatMap(URL.init(string:))
            : nil
        let hostUri: String? = (remote == nil && rawUri?.isEmpty == false) ? rawUri : nil
        return ImagePreviewItem(
            id: media.id,
            title: media.label,
            mimeType: media.mimeType,
            inlineBase64Data: media.inlineBase64Data,
            thumbnailBase64Data: media.thumbnailBase64Data,
            binaryData: nil,
            remoteURL: remote,
            hostResourceURI: hostUri,
            stepIndex: stepIndex
        )
    }
}

public struct ImagePreviewPresentation: Identifiable, Hashable, Sendable {
    public let id: String
    public let items: [ImagePreviewItem]
    public let initialIndex: Int

    public init(items: [ImagePreviewItem], initialIndex: Int = 0) {
        self.items = items
        self.initialIndex = max(0, min(initialIndex, max(0, items.count - 1)))
        self.id = "\(items.map(\.id).joined(separator: "|"))#\(self.initialIndex)"
    }
}

#if canImport(UIKit)
@MainActor
internal enum AntigravityImageCache {
    private static let thumbnailCache: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.countLimit = 192
        cache.totalCostLimit = 32 * 1024 * 1024
        return cache
    }()

    /// Indexes already-decoded thumbnails by stable `itemId` or normalized URI so
    /// `FullScreenImagePreviewSheet` can display the exact thumbnail on Frame 0 while
    /// fetching the full-resolution asset.
    private static let thumbnailByIdentityCache: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.countLimit = 192
        cache.totalCostLimit = 32 * 1024 * 1024
        return cache
    }()

    private static let fullImageCache: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.countLimit = 24
        cache.totalCostLimit = 24 * 1024 * 1024
        return cache
    }()

    private static let remoteFullImageCache: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.countLimit = 24
        cache.totalCostLimit = 24 * 1024 * 1024
        return cache
    }()

    static func clearAll() {
        thumbnailCache.removeAllObjects()
        thumbnailByIdentityCache.removeAllObjects()
        fullImageCache.removeAllObjects()
        remoteFullImageCache.removeAllObjects()
    }

    nonisolated private static func imageCostBytes(_ image: UIImage) -> Int {
        let pixels = image.size.width * image.scale * image.size.height * image.scale
        return max(1, Int(pixels * 4.0))
    }

    /// O(1) string length for cache-key fingerprinting across both native UTF-8 Swift strings and
    /// bridged ObjC/Kotlin `__NSCFString` payloads (avoids O(N) `String.count` grapheme iteration
    /// over multi-megabyte base64 image payloads on the Main Thread).
    nonisolated static func fastStringLength(_ raw: String) -> Int {
        raw.utf8.withContiguousStorageIfAvailable { $0.count } ?? raw.utf16.count
    }

    /// O(1) non-whitespace check that stops at the very first non-whitespace code unit instead of
    /// copying/trimming multi-megabyte base64 payloads on every SwiftUI view evaluation.
    nonisolated static func hasNonWhitespaceContent(_ raw: String?) -> Bool {
        guard let raw, !raw.isEmpty else { return false }
        if let result = raw.utf8.withContiguousStorageIfAvailable({ buf -> Bool in
            for b in buf {
                if b != 0x20 && b != 0x0A && b != 0x0D && b != 0x09 {
                    return true
                }
            }
            return false
        }) {
            return result
        }
        for u in raw.utf16 {
            if u != 0x20 && u != 0x0A && u != 0x0D && u != 0x09 {
                return true
            }
        }
        return false
    }

    nonisolated static func decodeBase64Data(_ raw: String?) -> Data? {
        guard let raw, hasNonWhitespaceContent(raw) else {
            return nil
        }
        // Only inspect the short prefix for `data:...;base64,` headers instead of copying a
        // multi-megabyte payload via `trimmingCharacters` (Data(base64Encoded:options:.ignoreUnknownCharacters)
        // already skips whitespace and newlines natively).
        let prefixProbe = String(raw.prefix(128))
        let trimmedPrefix = prefixProbe.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmedPrefix.lowercased().hasPrefix("data:"),
           let commaRange = raw.range(of: ",") {
            let payloadSlice = raw[commaRange.upperBound...]
            guard !payloadSlice.isEmpty else { return nil }
            return Data(base64Encoded: String(payloadSlice), options: .ignoreUnknownCharacters)
        }
        return Data(base64Encoded: raw, options: .ignoreUnknownCharacters)
    }

    nonisolated static func decodeImage(from data: Data?) -> UIImage? {
        guard let data, !data.isEmpty,
              let image = UIImage(data: data),
              image.size.width > 0 && image.size.height > 0 else {
            return nil
        }
        return image
    }

    /// Decodes a downsampled thumbnail directly through ImageIO so large screenshots/photos never
    /// allocate a full uncompressed bitmap just to render a chat thumbnail, and can safely run off-main.
    nonisolated static func decodeDownsampledThumbnail(
        binaryData: Data,
        maxPixelSide: CGFloat
    ) -> UIImage? {
        guard !binaryData.isEmpty else { return nil }
        let targetMax = max(1, Int(maxPixelSide.rounded()))
        let sourceOptions: [CFString: Any] = [kCGImageSourceShouldCache: false]
        if let source = CGImageSourceCreateWithData(binaryData as CFData, sourceOptions as CFDictionary) {
            let thumbOptions: [CFString: Any] = [
                kCGImageSourceCreateThumbnailFromImageAlways: true,
                kCGImageSourceCreateThumbnailWithTransform: true,
                kCGImageSourceShouldCacheImmediately: true,
                kCGImageSourceThumbnailMaxPixelSize: targetMax
            ]
            if let cgImage = CGImageSourceCreateThumbnailAtIndex(source, 0, thumbOptions as CFDictionary),
               cgImage.width > 0 && cgImage.height > 0 {
                return UIImage(cgImage: cgImage)
            }
        }
        guard let fullImage = decodeImage(from: binaryData) else {
            return nil
        }
        return downsampled(fullImage, maxPixelSide: maxPixelSide)
    }

    nonisolated static func decodeDownsampledThumbnail(
        base64Data: String,
        maxPixelSide: CGFloat
    ) -> UIImage? {
        guard let data = decodeBase64Data(base64Data) else { return nil }
        return decodeDownsampledThumbnail(binaryData: data, maxPixelSide: maxPixelSide)
    }

    private static func normalizedIdentityURI(_ uri: String?) -> String? {
        guard let raw = uri?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return nil
        }
        let lower = raw.lowercased()
        if lower.hasPrefix("http://") || lower.hasPrefix("https://") || lower.hasPrefix("data:") {
            return raw
        }
        let normalized = ResolvedEmbedResource.normalizePath(raw)
        return normalized.isEmpty ? raw : normalized
    }

    private static let maxIdentityThumbnailPixelSide: CGFloat = 640

    static func cacheThumbnail(_ image: UIImage, itemId: String?, uri: String?) {
        guard image.size.width > 0 && image.size.height > 0 else { return }
        let trimmedId = itemId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let idKey: NSString? = (trimmedId?.isEmpty == false) ? ("id:\(trimmedId!)" as NSString) : nil
        let normUri = normalizedIdentityURI(uri)
        let uriKey: NSString? = normUri.map { "uri:\($0)" as NSString }
        guard idKey != nil || uriKey != nil else { return }

        // O(1) fast-path: skip duplicate writes and bitmap resampling when identity keys are already warm.
        let idReady = idKey.map { thumbnailByIdentityCache.object(forKey: $0) != nil } ?? true
        let uriReady = uriKey.map { thumbnailByIdentityCache.object(forKey: $0) != nil } ?? true
        if idReady && uriReady {
            return
        }

        let largestPixelSide = max(image.size.width * image.scale, image.size.height * image.scale)
        if largestPixelSide <= maxIdentityThumbnailPixelSide {
            let cost = imageCostBytes(image)
            if let idKey {
                thumbnailByIdentityCache.setObject(image, forKey: idKey, cost: cost)
            }
            if let uriKey {
                thumbnailByIdentityCache.setObject(image, forKey: uriKey, cost: cost)
            }
            return
        }

        // Full-resolution source (> 640px): downsample strictly off the Main Thread so scrolling
        // or remote image arrival never runs `UIGraphicsImageRenderer` on `@MainActor`.
        let idKeyString = idKey as String?
        let uriKeyString = uriKey as String?
        Task.detached(priority: .utility) {
            let thumb = downsampled(image, maxPixelSide: 420)
            let cost = imageCostBytes(thumb)
            await MainActor.run {
                if let idKeyString {
                    thumbnailByIdentityCache.setObject(thumb, forKey: idKeyString as NSString, cost: cost)
                }
                if let uriKeyString {
                    thumbnailByIdentityCache.setObject(thumb, forKey: uriKeyString as NSString, cost: cost)
                }
            }
        }
    }

    static func cachedThumbnail(itemId: String, uri: String?) -> UIImage? {
        let trimmedId = itemId.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedId.isEmpty,
           let byId = thumbnailByIdentityCache.object(forKey: "id:\(trimmedId)" as NSString) {
            return byId
        }
        if let normUri = normalizedIdentityURI(uri),
           let byUri = thumbnailByIdentityCache.object(forKey: "uri:\(normUri)" as NSString) {
            return byUri
        }
        return nil
    }

    /// Pure O(1) in-memory cache lookup — never touches `URLCache.shared` disk I/O or decodes
    /// full-resolution bitmaps on the Main Thread during scroll/cell init.
    static func cachedRemoteImage(for url: URL) -> UIImage? {
        remoteFullImageCache.object(forKey: url.absoluteString as NSString)
    }

    static func fetchRemoteThumbnail(
        url: URL,
        maxPixelSide: CGFloat,
        timeoutInterval: TimeInterval = 15
    ) async throws -> UIImage? {
        let cacheKey = "remote:\(url.absoluteString)"
        if let cached = cachedThumbnail(cacheKey: cacheKey, maxPixelSide: maxPixelSide) {
            return cached
        }
        if let cachedFull = cachedRemoteImage(for: url) {
            let thumb = await Task.detached(priority: .userInitiated) {
                downsampled(cachedFull, maxPixelSide: maxPixelSide)
            }.value
            storeThumbnail(thumb, cacheKey: cacheKey, maxPixelSide: maxPixelSide)
            cacheThumbnail(thumb, itemId: nil, uri: url.absoluteString)
            return thumb
        }
        let request = URLRequest(url: url, cachePolicy: .returnCacheDataElseLoad, timeoutInterval: timeoutInterval)
        let data: Data
        if let cachedResp = URLCache.shared.cachedResponse(for: request), !cachedResp.data.isEmpty {
            data = cachedResp.data
        } else {
            let (fetchedData, response) = try await URLSession.shared.data(for: request)
            if let http = response as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
                return nil
            }
            data = fetchedData
        }
        guard !data.isEmpty else { return nil }
        let decodedThumb = await Task.detached(priority: .userInitiated) {
            decodeDownsampledThumbnail(binaryData: data, maxPixelSide: maxPixelSide)
        }.value
        guard let thumb = decodedThumb else {
            return nil
        }
        storeThumbnail(thumb, cacheKey: cacheKey, maxPixelSide: maxPixelSide)
        cacheThumbnail(thumb, itemId: nil, uri: url.absoluteString)
        return thumb
    }

    static func fetchRemoteImage(url: URL, timeoutInterval: TimeInterval = 15) async throws -> UIImage? {
        if let cached = cachedRemoteImage(for: url) {
            return cached
        }
        let request = URLRequest(url: url, cachePolicy: .returnCacheDataElseLoad, timeoutInterval: timeoutInterval)
        let data: Data
        if let cachedResp = URLCache.shared.cachedResponse(for: request), !cachedResp.data.isEmpty {
            data = cachedResp.data
        } else {
            let (fetchedData, response) = try await URLSession.shared.data(for: request)
            if let http = response as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
                return nil
            }
            data = fetchedData
        }
        let decodedImage = await Task.detached(priority: .userInitiated) {
            decodeImage(from: data)
        }.value
        guard let image = decodedImage else {
            return nil
        }
        remoteFullImageCache.setObject(image, forKey: url.absoluteString as NSString, cost: imageCostBytes(image))
        cacheThumbnail(image, itemId: nil, uri: url.absoluteString)
        return image
    }

    static func cachedThumbnail(
        cacheKey: String,
        maxPixelSide: CGFloat = 360
    ) -> UIImage? {
        let nsKey = "\(cacheKey):\(Int(maxPixelSide))" as NSString
        return thumbnailCache.object(forKey: nsKey)
    }

    static func storeThumbnail(
        _ image: UIImage,
        cacheKey: String,
        maxPixelSide: CGFloat = 360
    ) {
        let nsKey = "\(cacheKey):\(Int(maxPixelSide))" as NSString
        thumbnailCache.setObject(image, forKey: nsKey, cost: imageCostBytes(image))
    }

    static func thumbnail(
        cacheKey: String,
        binaryData: Data?,
        maxPixelSide: CGFloat = 360
    ) -> UIImage? {
        let nsKey = "\(cacheKey):\(Int(maxPixelSide))" as NSString
        if let cached = thumbnailCache.object(forKey: nsKey) {
            return cached
        }
        guard let binaryData,
              let thumb = decodeDownsampledThumbnail(binaryData: binaryData, maxPixelSide: maxPixelSide) else {
            return nil
        }
        thumbnailCache.setObject(thumb, forKey: nsKey, cost: imageCostBytes(thumb))
        return thumb
    }

    static func thumbnail(
        cacheKey: String,
        base64Data: String?,
        maxPixelSide: CGFloat = 360
    ) -> UIImage? {
        let nsKey = "\(cacheKey):\(Int(maxPixelSide))" as NSString
        if let cached = thumbnailCache.object(forKey: nsKey) {
            return cached
        }
        guard let base64Data,
              let thumb = decodeDownsampledThumbnail(base64Data: base64Data, maxPixelSide: maxPixelSide) else {
            return nil
        }
        thumbnailCache.setObject(thumb, forKey: nsKey, cost: imageCostBytes(thumb))
        return thumb
    }

    static func fullImage(
        cacheKey: String,
        binaryData: Data? = nil,
        base64Data: String? = nil
    ) -> UIImage? {
        let nsKey = cacheKey as NSString
        if let cached = fullImageCache.object(forKey: nsKey) {
            return cached
        }
        let resolvedData: Data?
        if let binaryData, !binaryData.isEmpty {
            resolvedData = binaryData
        } else {
            resolvedData = decodeBase64Data(base64Data)
        }
        guard let image = decodeImage(from: resolvedData) else {
            return nil
        }
        fullImageCache.setObject(image, forKey: nsKey, cost: imageCostBytes(image))
        return image
    }

    nonisolated private static func downsampled(_ image: UIImage, maxPixelSide: CGFloat) -> UIImage {
        let pixelW = image.size.width * image.scale
        let pixelH = image.size.height * image.scale
        let largest = max(pixelW, pixelH)
        guard largest > maxPixelSide && largest > 0 else { return image }
        let ratio = maxPixelSide / largest
        let target = CGSize(
            width: max(1, (pixelW * ratio).rounded()),
            height: max(1, (pixelH * ratio).rounded())
        )
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1.0
        return UIGraphicsImageRenderer(size: target, format: format).image { _ in
            image.draw(in: CGRect(origin: .zero, size: target))
        }
    }
}
#endif

// MARK: - Conversation Media Thumbnail Tile

internal struct StepMediaThumbnailView: View {
    let media: StepMediaAttachment
    let store: AntigravitySessionStore?
    let width: CGFloat
    let height: CGFloat
    let cornerRadius: CGFloat
    let onTap: () -> Void

    @Environment(\.appLanguage) private var lang
    @State private var resolved: ResolvedEmbedResource?
    @State private var resolvedKey: String?
    #if canImport(UIKit)
    @State private var decodedThumbnail: UIImage?
    @State private var decodedThumbnailKey: String?
    @State private var remoteImage: UIImage?
    @State private var remoteImageKey: String?
    #endif
    @State private var isLoading: Bool

    private static func resolveInlineBase64Candidate(for media: StepMediaAttachment) -> String? {
        #if canImport(UIKit)
        if let thumb = media.thumbnailBase64Data, AntigravityImageCache.hasNonWhitespaceContent(thumb) {
            return thumb
        }
        if let inline = media.inlineBase64Data, AntigravityImageCache.hasNonWhitespaceContent(inline) {
            return inline
        }
        return nil
        #else
        if let thumb = media.thumbnailBase64Data, !thumb.isEmpty {
            return thumb
        }
        if let inline = media.inlineBase64Data, !inline.isEmpty {
            return inline
        }
        return nil
        #endif
    }

    private static func inlineBase64CacheKey(mediaId: String, base64Data: String) -> String {
        #if canImport(UIKit)
        return "\(mediaId):\(AntigravityImageCache.fastStringLength(base64Data))"
        #else
        return "\(mediaId):\(base64Data.utf16.count)"
        #endif
    }

    private static func buildTaskKey(media: StepMediaAttachment, inlineB64: String?) -> String {
        let inlinePart = inlineB64.map { inlineBase64CacheKey(mediaId: media.id, base64Data: $0) } ?? ""
        return "\(media.id):\(media.uri ?? ""):\(inlinePart)"
    }

    init(
        media: StepMediaAttachment,
        store: AntigravitySessionStore?,
        width: CGFloat,
        height: CGFloat,
        cornerRadius: CGFloat,
        onTap: @escaping () -> Void
    ) {
        self.media = media
        self.store = store
        self.width = width
        self.height = height
        self.cornerRadius = cornerRadius
        self.onTap = onTap

        let inlineB64 = Self.resolveInlineBase64Candidate(for: media)
        let hasInlineB64 = inlineB64 != nil
        let taskKey = Self.buildTaskKey(media: media, inlineB64: inlineB64)
        let rawUri = media.uri?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let lowerUri = rawUri.lowercased()
        let isHttpUri = lowerUri.hasPrefix("https://") || lowerUri.hasPrefix("http://")
        let isDataUri = lowerUri.hasPrefix("data:")
        // Pure O(1) cache lookup only — never base64-decode `data:` URIs synchronously in `init`.
        let initialResolved: ResolvedEmbedResource? = {
            guard !hasInlineB64, !isHttpUri, !isDataUri, !rawUri.isEmpty else { return nil }
            return store?.cachedEmbedResource(for: rawUri)
        }()
        #if canImport(UIKit)
        let targetMaxPixelSide = max(width, height) * 2.5
        let initialDecodedThumbnail: UIImage? = {
            if let b64 = inlineB64 {
                let key = Self.inlineBase64CacheKey(mediaId: media.id, base64Data: b64)
                return AntigravityImageCache.cachedThumbnail(cacheKey: key, maxPixelSide: targetMaxPixelSide)
                    ?? AntigravityImageCache.cachedThumbnail(itemId: media.id, uri: media.uri)
            }
            if let data = initialResolved?.binaryData {
                return AntigravityImageCache.cachedThumbnail(
                    cacheKey: "res:\(media.id):\(data.count)",
                    maxPixelSide: targetMaxPixelSide
                )
            }
            if isDataUri {
                return AntigravityImageCache.cachedThumbnail(
                    cacheKey: "data:\(media.id):\(AntigravityImageCache.fastStringLength(rawUri))",
                    maxPixelSide: targetMaxPixelSide
                )
            }
            return nil
        }()
        self._decodedThumbnail = State(initialValue: initialDecodedThumbnail)
        self._decodedThumbnailKey = State(initialValue: initialDecodedThumbnail != nil ? taskKey : nil)
        let initialRemoteImage: UIImage? = {
            guard !hasInlineB64, isHttpUri, let url = URL(string: rawUri) else { return nil }
            return AntigravityImageCache.cachedThumbnail(
                cacheKey: "remote:\(url.absoluteString)",
                maxPixelSide: targetMaxPixelSide
            )
                ?? AntigravityImageCache.cachedRemoteImage(for: url)
                ?? AntigravityImageCache.cachedThumbnail(itemId: media.id, uri: rawUri)
        }()
        self._remoteImage = State(initialValue: initialRemoteImage)
        self._remoteImageKey = State(initialValue: initialRemoteImage != nil ? taskKey : nil)
        let needsRemoteFetch = !hasInlineB64 && isHttpUri && initialRemoteImage == nil
        let needsAsyncDecode = (hasInlineB64 && initialDecodedThumbnail == nil)
            || (!hasInlineB64 && isDataUri && initialDecodedThumbnail == nil)
            || (!hasInlineB64 && initialResolved?.binaryData != nil && initialDecodedThumbnail == nil)
        #else
        let needsRemoteFetch = false
        let needsAsyncDecode = false
        #endif
        self._resolved = State(initialValue: initialResolved)
        self._resolvedKey = State(initialValue: initialResolved != nil ? taskKey : nil)
        self._isLoading = State(initialValue: needsAsyncDecode || (!hasInlineB64 && !isHttpUri && !rawUri.isEmpty && initialResolved == nil) || needsRemoteFetch)
    }

    private var inlineBase64Candidate: String? {
        Self.resolveInlineBase64Candidate(for: media)
    }

    private var mediaTaskKey: String {
        Self.buildTaskKey(media: media, inlineB64: inlineBase64Candidate)
    }

    private var targetThumbnailPixelSide: CGFloat {
        max(width, height) * 2.5
    }

    private var remoteURL: URL? {
        guard let raw = media.uri?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return nil
        }
        let lower = raw.lowercased()
        guard lower.hasPrefix("https://") || lower.hasPrefix("http://") else { return nil }
        return URL(string: raw)
    }

    var body: some View {
        let currentTaskKey = mediaTaskKey
        Button {
            AntigravityHaptics.selection()
            onTap()
        } label: {
            thumbnailBody
                .frame(width: width, height: height)
                .background(AntigravityTheme.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96, pressedOpacity: 0.92))
        .accessibilityLabel(lang.t("Preview image \(media.label)", "预览图片 \(media.label)"))
        .accessibilityIdentifier("step-media-thumb-\(media.id)")
        .task(id: currentTaskKey) {
            let maxPixelSide = targetThumbnailPixelSide
            if let b64 = inlineBase64Candidate {
                #if canImport(UIKit)
                let cacheKey = Self.inlineBase64CacheKey(mediaId: media.id, base64Data: b64)
                if let cached = AntigravityImageCache.cachedThumbnail(cacheKey: cacheKey, maxPixelSide: maxPixelSide) {
                    if decodedThumbnailKey != currentTaskKey {
                        decodedThumbnail = cached
                        decodedThumbnailKey = currentTaskKey
                    }
                    AntigravityImageCache.cacheThumbnail(cached, itemId: media.id, uri: media.uri)
                    isLoading = false
                    return
                }
                isLoading = true
                let decoded = await Task.detached(priority: .userInitiated) {
                    AntigravityImageCache.decodeDownsampledThumbnail(
                        base64Data: b64,
                        maxPixelSide: maxPixelSide
                    )
                }.value
                guard !Task.isCancelled else { return }
                if let decoded {
                    AntigravityImageCache.storeThumbnail(decoded, cacheKey: cacheKey, maxPixelSide: maxPixelSide)
                    AntigravityImageCache.cacheThumbnail(decoded, itemId: media.id, uri: media.uri)
                    decodedThumbnail = decoded
                    decodedThumbnailKey = currentTaskKey
                    isLoading = false
                    return
                }
                isLoading = false
                #else
                isLoading = false
                return
                #endif
            }
            if let remoteURL {
                #if canImport(UIKit)
                let remoteCacheKey = "remote:\(remoteURL.absoluteString)"
                if let cached = AntigravityImageCache.cachedThumbnail(cacheKey: remoteCacheKey, maxPixelSide: maxPixelSide)
                    ?? AntigravityImageCache.cachedRemoteImage(for: remoteURL) {
                    if remoteImageKey != currentTaskKey {
                        remoteImage = cached
                        remoteImageKey = currentTaskKey
                    }
                    AntigravityImageCache.cacheThumbnail(cached, itemId: media.id, uri: remoteURL.absoluteString)
                    isLoading = false
                    return
                }
                isLoading = true
                defer { isLoading = false }
                if let fetched = try? await AntigravityImageCache.fetchRemoteThumbnail(
                    url: remoteURL,
                    maxPixelSide: maxPixelSide
                ) {
                    guard !Task.isCancelled else { return }
                    remoteImage = fetched
                    remoteImageKey = currentTaskKey
                    AntigravityImageCache.cacheThumbnail(fetched, itemId: media.id, uri: remoteURL.absoluteString)
                }
                #else
                isLoading = false
                #endif
                return
            }
            guard let rawUri = media.uri?.trimmingCharacters(in: .whitespacesAndNewlines), !rawUri.isEmpty else {
                isLoading = false
                return
            }
            if rawUri.lowercased().hasPrefix("data:") {
                #if canImport(UIKit)
                let dataKey = "data:\(media.id):\(AntigravityImageCache.fastStringLength(rawUri))"
                if let cachedThumb = AntigravityImageCache.cachedThumbnail(cacheKey: dataKey, maxPixelSide: maxPixelSide) {
                    if decodedThumbnailKey != currentTaskKey {
                        decodedThumbnail = cachedThumb
                        decodedThumbnailKey = currentTaskKey
                    }
                    AntigravityImageCache.cacheThumbnail(cachedThumb, itemId: media.id, uri: rawUri)
                    isLoading = false
                    return
                }
                isLoading = true
                let decodedPair: (ResolvedEmbedResource?, UIImage?) = await Task.detached(priority: .userInitiated) {
                    let res = ResolvedEmbedResource.decodeDataURI(rawUri)
                    let thumb = res?.binaryData.flatMap {
                        AntigravityImageCache.decodeDownsampledThumbnail(binaryData: $0, maxPixelSide: maxPixelSide)
                    }
                    return (res, thumb)
                }.value
                guard !Task.isCancelled else { return }
                resolved = decodedPair.0
                resolvedKey = currentTaskKey
                if let thumb = decodedPair.1 {
                    AntigravityImageCache.storeThumbnail(thumb, cacheKey: dataKey, maxPixelSide: maxPixelSide)
                    AntigravityImageCache.cacheThumbnail(thumb, itemId: media.id, uri: rawUri)
                    decodedThumbnail = thumb
                    decodedThumbnailKey = currentTaskKey
                }
                isLoading = false
                #else
                isLoading = false
                #endif
                return
            }
            if let cached = store?.cachedEmbedResource(for: rawUri) {
                resolved = cached
                resolvedKey = currentTaskKey
                #if canImport(UIKit)
                if let data = cached.binaryData {
                    let resKey = "res:\(media.id):\(data.count)"
                    if let cachedThumb = AntigravityImageCache.cachedThumbnail(cacheKey: resKey, maxPixelSide: maxPixelSide) {
                        if decodedThumbnailKey != currentTaskKey {
                            decodedThumbnail = cachedThumb
                            decodedThumbnailKey = currentTaskKey
                        }
                        AntigravityImageCache.cacheThumbnail(cachedThumb, itemId: media.id, uri: rawUri)
                    } else {
                        let thumb = await Task.detached(priority: .userInitiated) {
                            AntigravityImageCache.decodeDownsampledThumbnail(
                                binaryData: data,
                                maxPixelSide: maxPixelSide
                            )
                        }.value
                        guard !Task.isCancelled else { return }
                        if let thumb {
                            AntigravityImageCache.storeThumbnail(thumb, cacheKey: resKey, maxPixelSide: maxPixelSide)
                            AntigravityImageCache.cacheThumbnail(thumb, itemId: media.id, uri: rawUri)
                            decodedThumbnail = thumb
                            decodedThumbnailKey = currentTaskKey
                        }
                    }
                }
                #endif
                isLoading = false
                return
            }
            if resolvedKey == currentTaskKey, let existingData = resolved?.binaryData {
                #if canImport(UIKit)
                let resKey = "res:\(media.id):\(existingData.count)"
                if let cachedThumb = AntigravityImageCache.cachedThumbnail(cacheKey: resKey, maxPixelSide: maxPixelSide) {
                    decodedThumbnail = cachedThumb
                    decodedThumbnailKey = currentTaskKey
                } else {
                    let thumb = await Task.detached(priority: .userInitiated) {
                        AntigravityImageCache.decodeDownsampledThumbnail(
                            binaryData: existingData,
                            maxPixelSide: maxPixelSide
                        )
                    }.value
                    guard !Task.isCancelled else { return }
                    if let thumb {
                        AntigravityImageCache.storeThumbnail(thumb, cacheKey: resKey, maxPixelSide: maxPixelSide)
                        AntigravityImageCache.cacheThumbnail(thumb, itemId: media.id, uri: rawUri)
                        decodedThumbnail = thumb
                        decodedThumbnailKey = currentTaskKey
                    }
                }
                #endif
                isLoading = false
                return
            }
            isLoading = true
            defer { isLoading = false }
            if let store {
                let fetched = await store.resolveEmbedResource(uri: rawUri)
                guard !Task.isCancelled else { return }
                resolved = fetched
                resolvedKey = currentTaskKey
                #if canImport(UIKit)
                if let data = fetched?.binaryData {
                    let resKey = "res:\(media.id):\(data.count)"
                    let thumb = await Task.detached(priority: .userInitiated) {
                        AntigravityImageCache.decodeDownsampledThumbnail(
                            binaryData: data,
                            maxPixelSide: maxPixelSide
                        )
                    }.value
                    guard !Task.isCancelled else { return }
                    if let thumb {
                        AntigravityImageCache.storeThumbnail(thumb, cacheKey: resKey, maxPixelSide: maxPixelSide)
                        AntigravityImageCache.cacheThumbnail(thumb, itemId: media.id, uri: rawUri)
                        decodedThumbnail = thumb
                        decodedThumbnailKey = currentTaskKey
                    }
                }
                #endif
            }
        }
    }

    @ViewBuilder
    private var thumbnailBody: some View {
        #if canImport(UIKit)
        if let uiImg = resolvedDisplayThumbnail {
            Image(uiImage: uiImg)
                .resizable()
                .scaledToFill()
        } else if let remoteImg = resolvedDisplayRemoteImage {
            Image(uiImage: remoteImg)
                .resizable()
                .scaledToFill()
        } else if isLoading {
            PocketIonRingSpinner(size: 16, tint: AntigravityTheme.inkSecondary, respectsShowDelay: false)
        } else {
            fallbackPlaceholder
        }
        #else
        fallbackPlaceholder
        #endif
    }

    #if canImport(UIKit)
    private var resolvedDisplayRemoteImage: UIImage? {
        let currentTaskKey = mediaTaskKey
        if remoteImageKey == currentTaskKey, let remoteImage {
            return remoteImage
        }
        guard let remoteURL else { return nil }
        return AntigravityImageCache.cachedThumbnail(
            cacheKey: "remote:\(remoteURL.absoluteString)",
            maxPixelSide: targetThumbnailPixelSide
        ) ?? AntigravityImageCache.cachedRemoteImage(for: remoteURL)
    }

    /// Pure O(1) cache/state lookup for `thumbnailBody` so scrolling or SwiftUI body re-evaluations
    /// never scan bridged base64 strings, decode images synchronously on the Main Thread, or display
    /// stale bitmaps when `UICollectionView` recycles a user prompt cell.
    private var resolvedDisplayThumbnail: UIImage? {
        let currentTaskKey = mediaTaskKey
        if decodedThumbnailKey == currentTaskKey, let decodedThumbnail {
            return decodedThumbnail
        }
        let maxPixelSide = targetThumbnailPixelSide
        if let b64 = inlineBase64Candidate {
            let key = Self.inlineBase64CacheKey(mediaId: media.id, base64Data: b64)
            if let cached = AntigravityImageCache.cachedThumbnail(cacheKey: key, maxPixelSide: maxPixelSide) {
                return cached
            }
        }
        if resolvedKey == currentTaskKey, let data = resolved?.binaryData {
            if let cached = AntigravityImageCache.cachedThumbnail(
                cacheKey: "res:\(media.id):\(data.count)",
                maxPixelSide: maxPixelSide
            ) {
                return cached
            }
        }
        if let rawUri = media.uri?.trimmingCharacters(in: .whitespacesAndNewlines),
           rawUri.lowercased().hasPrefix("data:") {
            let dataKey = "data:\(media.id):\(AntigravityImageCache.fastStringLength(rawUri))"
            if let cached = AntigravityImageCache.cachedThumbnail(cacheKey: dataKey, maxPixelSide: maxPixelSide) {
                return cached
            }
        }
        if let byIdentity = AntigravityImageCache.cachedThumbnail(itemId: media.id, uri: media.uri) {
            return byIdentity
        }
        return nil
    }
    #endif

    private var fallbackPlaceholder: some View {
        VStack(spacing: 4) {
            Image(systemName: "photo")
                .font(.system(size: 18, weight: .medium))
                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
            Text(media.label)
                .font(.system(size: 10.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .truncationMode(.middle)
                .padding(.horizontal, 6)
        }
    }
}

// MARK: - Full-Screen Interactive Lightbox (Board 048)

public struct FullScreenImagePreviewSheet: View {
    public let items: [ImagePreviewItem]
    public let initialIndex: Int
    public let store: AntigravitySessionStore?

    @Environment(\.dismiss) private var dismiss
    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @State private var currentIndex: Int
    @State private var dismissDragY: CGFloat = 0
    #if canImport(UIKit)
    @State private var resolvedImages: [String: UIImage] = [:]
    @State private var shareActivityItems: [Any]? = nil
    #endif
    @State private var transientToast: String? = nil

    public init(
        items: [ImagePreviewItem],
        initialIndex: Int = 0,
        store: AntigravitySessionStore? = nil
    ) {
        self.items = items
        self.initialIndex = max(0, min(initialIndex, max(0, items.count - 1)))
        self.store = store
        self._currentIndex = State(initialValue: max(0, min(initialIndex, max(0, items.count - 1))))
    }

    private var activeItem: ImagePreviewItem? {
        guard currentIndex >= 0 && currentIndex < items.count else { return items.first }
        return items[currentIndex]
    }

    #if canImport(UIKit)
    private var activeImage: UIImage? {
        guard let item = activeItem else { return nil }
        return resolvedImages[item.id]
    }
    #endif

    private var backdropOpacity: Double {
        let progress = min(1.0, abs(Double(dismissDragY)) / 240.0)
        return max(0.35, 1.0 - progress * 0.65)
    }

    private var chromeOpacity: Double {
        let progress = min(1.0, abs(Double(dismissDragY)) / 140.0)
        return max(0.0, 1.0 - progress)
    }

    private var metadataSubtitle: String {
        var parts: [String] = []
        #if canImport(UIKit)
        if let image = activeImage {
            let pxW = image.cgImage?.width ?? Int((image.size.width * image.scale).rounded())
            let pxH = image.cgImage?.height ?? Int((image.size.height * image.scale).rounded())
            if pxW > 0 && pxH > 0 {
                parts.append("\(pxW) × \(pxH)")
            }
        }
        #endif
        if let stepIndex = activeItem?.stepIndex, stepIndex >= 0 {
            parts.append(lang.t("from step \(stepIndex + 1)", "来自步骤 \(stepIndex + 1)"))
        }
        parts.append(lang.t("pinch to zoom, swipe down to close", "双指缩放，下滑关闭"))
        return parts.joined(separator: " · ")
    }

    private func showToast(_ message: String) {
        withAnimation(AntigravityMotion.stateTint(reduceMotion: reduceMotion)) {
            transientToast = message
        }
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(1.8))
            withAnimation(AntigravityMotion.stateTint(reduceMotion: reduceMotion)) {
                if transientToast == message {
                    transientToast = nil
                }
            }
        }
    }

    private func presentShare() {
        #if canImport(UIKit)
        var activityItems: [Any] = []
        if let img = activeImage {
            activityItems.append(img)
        } else if let remote = activeItem?.remoteURL {
            activityItems.append(remote)
        } else if let uri = activeItem?.hostResourceURI, !uri.isEmpty {
            activityItems.append(uri)
        } else if let title = activeItem?.title, !title.isEmpty {
            activityItems.append(title)
        }
        guard !activityItems.isEmpty else { return }
        shareActivityItems = activityItems
        #endif
    }

    public var body: some View {
        ZStack {
            Color.black
                .opacity(backdropOpacity)
                .ignoresSafeArea()

            if items.count > 1 {
                TabView(selection: $currentIndex) {
                    ForEach(Array(items.enumerated()), id: \.offset) { idx, item in
                        ZoomableImagePageView(
                            item: item,
                            isActivePage: currentIndex == idx,
                            isNearbyPage: abs(currentIndex - idx) <= 1,
                            store: store,
                            dismissDragY: $dismissDragY,
                            onImageResolved: { resolved in
                                #if canImport(UIKit)
                                resolvedImages[item.id] = resolved
                                #endif
                            },
                            onDismissRequest: { dismiss() }
                        )
                        .tag(idx)
                    }
                }
                #if os(iOS)
                .tabViewStyle(.page(indexDisplayMode: .never))
                #endif
                .accessibilityIdentifier("image-preview-pager")
            } else if let item = items.first {
                ZoomableImagePageView(
                    item: item,
                    isActivePage: true,
                    isNearbyPage: true,
                    store: store,
                    dismissDragY: $dismissDragY,
                    onImageResolved: { resolved in
                        #if canImport(UIKit)
                        resolvedImages[item.id] = resolved
                        #endif
                    },
                    onDismissRequest: { dismiss() }
                )
            }

            // Board 048 Floating Top & Bottom Chrome
            VStack(spacing: 0) {
                HStack(spacing: PocketIonSpacing.s12) {
                    AntigravityGlassIconButton(
                        systemImage: "xmark",
                        diameter: 44,
                        iconSize: 16,
                        iconTint: .white,
                        accessibilityLabel: lang.t("Close preview", "关闭预览"),
                        accessibilityIdentifier: "image-preview-close"
                    ) {
                        dismiss()
                    }

                    Spacer(minLength: PocketIonSpacing.s8)

                    AntigravityGlassEffectGroup(spacing: PocketIonSpacing.s8) {
                        HStack(spacing: PocketIonSpacing.s8) {
                            AntigravityGlassIconButton(
                                systemImage: "square.and.arrow.up",
                                diameter: 44,
                                iconSize: 16,
                                iconTint: .white,
                                accessibilityLabel: lang.t("Share image", "分享图片"),
                                accessibilityIdentifier: "image-preview-share"
                            ) {
                                presentShare()
                            }

                            Menu {
                                #if canImport(UIKit)
                                if let img = activeImage {
                                    Button {
                                        UIPasteboard.general.image = img
                                        AntigravityHaptics.selection()
                                        showToast(lang.t("Image copied", "已复制图片"))
                                    } label: {
                                        Label(lang.t("Copy Image", "复制图片"), systemImage: "doc.on.doc")
                                    }
                                }
                                #endif
                                if let path = activeItem?.hostResourceURI ?? activeItem?.remoteURL?.absoluteString,
                                   !path.isEmpty {
                                    Button {
                                        MarkdownClipboardHelper.copyText(path)
                                        AntigravityHaptics.selection()
                                        showToast(lang.t("Path copied", "已复制路径"))
                                    } label: {
                                        Label(lang.t("Copy Path", "复制路径"), systemImage: "link")
                                    }
                                } else if let title = activeItem?.title, !title.isEmpty {
                                    Button {
                                        MarkdownClipboardHelper.copyText(title)
                                        AntigravityHaptics.selection()
                                        showToast(lang.t("Filename copied", "已复制文件名"))
                                    } label: {
                                        Label(lang.t("Copy Filename", "复制文件名"), systemImage: "text.cursor")
                                    }
                                }
                                Button {
                                    presentShare()
                                } label: {
                                    Label(lang.t("Share…", "分享…"), systemImage: "square.and.arrow.up")
                                }
                            } label: {
                                Image(systemName: "ellipsis")
                                    .font(.system(size: 16, weight: .semibold))
                                    .foregroundStyle(Color.white)
                                    .frame(width: 44, height: 44)
                                    .antigravityLiquidGlass(in: Circle(), isInteractive: true)
                                    .contentShape(Circle())
                            }
                            .accessibilityLabel(lang.t("More options", "更多操作"))
                            .accessibilityIdentifier("image-preview-more")
                        }
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.top, PocketIonSpacing.s12)

                if let toast = transientToast {
                    Text(toast)
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(Color.white)
                        .padding(.horizontal, PocketIonSpacing.s14)
                        .padding(.vertical, PocketIonSpacing.s8)
                        .antigravityLiquidGlass(in: Capsule(), isInteractive: false)
                        .padding(.top, PocketIonSpacing.s10)
                        .transition(.opacity)
                }

                Spacer(minLength: 0)

                // Board 048 Bottom Centered Metadata + 7×7 Page Dots
                VStack(spacing: PocketIonSpacing.s6) {
                    Text(activeItem?.title.isEmpty == false ? (activeItem?.title ?? "") : lang.t("Image Preview", "图片预览"))
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(Color.white)
                        .lineLimit(1)
                        .truncationMode(.middle)
                        .accessibilityIdentifier("image-preview-title")

                    Text(metadataSubtitle)
                        .font(.system(size: 13))
                        .foregroundStyle(Color.white.opacity(0.58))
                        .lineLimit(1)
                        .truncationMode(.tail)
                        .multilineTextAlignment(.center)

                    if items.count > 1 {
                        HStack(spacing: PocketIonSpacing.s6) {
                            ForEach(0..<items.count, id: \.self) { idx in
                                Circle()
                                    .fill(idx == currentIndex ? Color.white : Color.white.opacity(0.38))
                                    .frame(width: 7, height: 7)
                            }
                        }
                        .padding(.top, PocketIonSpacing.s2)
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel("\(currentIndex + 1) / \(items.count)")
                        .accessibilityIdentifier("image-preview-counter")
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s20)
                .padding(.bottom, 36)
                .allowsHitTesting(false)
            }
            .opacity(chromeOpacity)
        }
        #if canImport(UIKit)
        .sheet(isPresented: Binding(
            get: { shareActivityItems != nil },
            set: { if !$0 { shareActivityItems = nil } }
        )) {
            if let shareActivityItems {
                ImagePreviewActivityShareSheet(activityItems: shareActivityItems)
                    .ignoresSafeArea()
            }
        }
        #endif
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("image-preview-lightbox")
        .preferredColorScheme(.dark)
    }
}

#if canImport(UIKit)
private struct ImagePreviewActivityShareSheet: UIViewControllerRepresentable {
    let activityItems: [Any]

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: activityItems, applicationActivities: nil)
    }

    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}
#endif

private enum ImagePreviewLoadPhase: Equatable {
    case loading
    case loaded
    case failed
}

private struct ZoomableImagePageView: View {
    let item: ImagePreviewItem
    let isActivePage: Bool
    let isNearbyPage: Bool
    let store: AntigravitySessionStore?
    @Binding var dismissDragY: CGFloat
    #if canImport(UIKit)
    let onImageResolved: (UIImage) -> Void
    #else
    let onImageResolved: (Any) -> Void
    #endif
    let onDismissRequest: () -> Void

    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    #if canImport(UIKit)
    @State private var fullImage: UIImage?
    @State private var thumbnailImage: UIImage?
    #endif
    @State private var loadPhase: ImagePreviewLoadPhase
    @State private var activeLoadTask: Task<Void, Never>? = nil
    @State private var loadGeneration: Int = 0

    private var fetchableURI: String? {
        if let remote = item.remoteURL {
            return remote.absoluteString
        }
        let trimmed = item.hostResourceURI?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return trimmed.isEmpty ? nil : trimmed
    }

    private var hasFetchableSource: Bool {
        fetchableURI != nil
    }

    #if canImport(UIKit)
    init(
        item: ImagePreviewItem,
        isActivePage: Bool,
        isNearbyPage: Bool,
        store: AntigravitySessionStore?,
        dismissDragY: Binding<CGFloat>,
        onImageResolved: @escaping (UIImage) -> Void,
        onDismissRequest: @escaping () -> Void
    ) {
        self.item = item
        self.isActivePage = isActivePage
        self.isNearbyPage = isNearbyPage
        self.store = store
        self._dismissDragY = dismissDragY
        self.onImageResolved = onImageResolved
        self.onDismissRequest = onDismissRequest

        let trimmedHostURI = item.hostResourceURI?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let canFetch = item.remoteURL != nil || !trimmedHostURI.isEmpty

        let seededFull = Self.resolveCachedFullImage(item: item, store: store)
        let seededThumb = seededFull == nil
            ? Self.resolveCachedThumbnailImage(item: item)
            : nil
        self._fullImage = State(initialValue: seededFull)
        self._thumbnailImage = State(initialValue: seededThumb)
        if seededFull != nil {
            self._loadPhase = State(initialValue: .loaded)
        } else if canFetch {
            self._loadPhase = State(initialValue: .loading)
        } else if seededThumb != nil {
            self._loadPhase = State(initialValue: .loaded)
        } else {
            self._loadPhase = State(initialValue: .failed)
        }
    }
    #else
    init(
        item: ImagePreviewItem,
        isActivePage: Bool,
        isNearbyPage: Bool,
        store: AntigravitySessionStore?,
        dismissDragY: Binding<CGFloat>,
        onImageResolved: @escaping (Any) -> Void,
        onDismissRequest: @escaping () -> Void
    ) {
        self.item = item
        self.isActivePage = isActivePage
        self.isNearbyPage = isNearbyPage
        self.store = store
        self._dismissDragY = dismissDragY
        self.onImageResolved = onImageResolved
        self.onDismissRequest = onDismissRequest

        let trimmedHostURI = item.hostResourceURI?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let canFetch = item.remoteURL != nil || !trimmedHostURI.isEmpty
        self._loadPhase = State(initialValue: canFetch ? .loading : .failed)
    }
    #endif

    #if canImport(UIKit)
    @MainActor
    private static func resolveCachedFullImage(
        item: ImagePreviewItem,
        store: AntigravitySessionStore?
    ) -> UIImage? {
        if let data = item.binaryData, !data.isEmpty,
           let img = AntigravityImageCache.fullImage(
               cacheKey: "full:\(item.id):bin:\(data.count)",
               binaryData: data
           ) {
            return img
        }
        if let b64 = item.inlineBase64Data, AntigravityImageCache.hasNonWhitespaceContent(b64),
           let img = AntigravityImageCache.fullImage(
               cacheKey: "full:\(item.id):b64:\(AntigravityImageCache.fastStringLength(b64))",
               base64Data: b64
           ) {
            return img
        }
        if let remoteURL = item.remoteURL,
           let cached = AntigravityImageCache.cachedRemoteImage(for: remoteURL) {
            return cached
        }
        if let rawUri = item.hostResourceURI?.trimmingCharacters(in: .whitespacesAndNewlines), !rawUri.isEmpty {
            let lower = rawUri.lowercased()
            if (lower.hasPrefix("https://") || lower.hasPrefix("http://")),
               let url = URL(string: rawUri),
               let cached = AntigravityImageCache.cachedRemoteImage(for: url) {
                return cached
            }
            if let cachedRes = store?.cachedEmbedResource(for: rawUri),
               let data = cachedRes.binaryData, !data.isEmpty,
               let img = AntigravityImageCache.fullImage(
                   cacheKey: "full:\(item.id):res:\(data.count)",
                   binaryData: data
               ) {
                return img
            }
            if lower.hasPrefix("data:"),
               let decoded = ResolvedEmbedResource.decodeDataURI(rawUri)?.binaryData,
               let img = AntigravityImageCache.fullImage(
                   cacheKey: "full:\(item.id):data:\(decoded.count)",
                   binaryData: decoded
               ) {
                return img
            }
        }
        return nil
    }

    @MainActor
    private static func resolveCachedThumbnailImage(item: ImagePreviewItem) -> UIImage? {
        if let b64 = item.thumbnailBase64Data, AntigravityImageCache.hasNonWhitespaceContent(b64),
           let thumb = AntigravityImageCache.thumbnail(
               cacheKey: "thumb-preview:\(item.id):\(AntigravityImageCache.fastStringLength(b64))",
               base64Data: b64,
               maxPixelSide: 640
           ) {
            AntigravityImageCache.cacheThumbnail(
                thumb,
                itemId: item.id,
                uri: item.remoteURL?.absoluteString ?? item.hostResourceURI
            )
            return thumb
        }
        return AntigravityImageCache.cachedThumbnail(
            itemId: item.id,
            uri: item.remoteURL?.absoluteString ?? item.hostResourceURI
        )
    }
    #endif

    private func seedFromCacheIfAvailable() {
        #if canImport(UIKit)
        if let existing = fullImage {
            onImageResolved(existing)
            return
        }
        if let cachedFull = Self.resolveCachedFullImage(item: item, store: store) {
            fullImage = cachedFull
            loadPhase = .loaded
            onImageResolved(cachedFull)
            return
        }
        if fullImage == nil, thumbnailImage == nil,
           let cachedThumb = Self.resolveCachedThumbnailImage(item: item) {
            thumbnailImage = cachedThumb
        }
        #endif
    }

    private func triggerLoadIfNeeded(force: Bool) {
        seedFromCacheIfAvailable()
        #if canImport(UIKit)
        if fullImage != nil {
            loadPhase = .loaded
            return
        }
        guard hasFetchableSource else {
            loadPhase = (thumbnailImage != nil) ? .loaded : .failed
            return
        }
        if activeLoadTask != nil {
            guard force else { return }
            activeLoadTask?.cancel()
            activeLoadTask = nil
        }
        loadGeneration += 1
        let expectedGeneration = loadGeneration
        loadPhase = .loading

        let currentItem = item
        let currentStore = store
        activeLoadTask = Task { @MainActor in
            defer {
                if loadGeneration == expectedGeneration {
                    activeLoadTask = nil
                }
            }

            var loadedImage: UIImage? = nil
            do {
                if let remoteURL = currentItem.remoteURL {
                    loadedImage = try await AntigravityImageCache.fetchRemoteImage(url: remoteURL)
                } else if let uri = currentItem.hostResourceURI?.trimmingCharacters(in: .whitespacesAndNewlines), !uri.isEmpty {
                    let lower = uri.lowercased()
                    if (lower.hasPrefix("https://") || lower.hasPrefix("http://")),
                       let url = URL(string: uri) {
                        loadedImage = try await AntigravityImageCache.fetchRemoteImage(url: url)
                    } else if lower.hasPrefix("data:") {
                        if let data = ResolvedEmbedResource.decodeDataURI(uri)?.binaryData {
                            loadedImage = AntigravityImageCache.fullImage(
                                cacheKey: "full:\(currentItem.id):data:\(data.count)",
                                binaryData: data
                            )
                        }
                    } else if let currentStore {
                        let resolved = await currentStore.resolveEmbedResource(uri: uri)
                        if Task.isCancelled || loadGeneration != expectedGeneration { return }
                        if let data = resolved?.binaryData, !data.isEmpty {
                            loadedImage = AntigravityImageCache.fullImage(
                                cacheKey: "full:\(currentItem.id):res:\(data.count)",
                                binaryData: data
                            )
                        } else if resolved?.source == .directNetwork,
                                  let url = URL(string: uri) {
                            loadedImage = try await AntigravityImageCache.fetchRemoteImage(url: url)
                        }
                    }
                }
            } catch is CancellationError {
                return
            } catch let urlError as URLError where urlError.code == .cancelled {
                return
            } catch {
                loadedImage = nil
            }

            guard !Task.isCancelled && loadGeneration == expectedGeneration else { return }

            if let loadedImage {
                fullImage = loadedImage
                onImageResolved(loadedImage)
                AntigravityImageCache.cacheThumbnail(
                    loadedImage,
                    itemId: currentItem.id,
                    uri: currentItem.remoteURL?.absoluteString ?? currentItem.hostResourceURI
                )
                loadPhase = .loaded
            } else {
                loadPhase = .failed
            }
        }
        #else
        loadPhase = .failed
        #endif
    }

    var body: some View {
        ZStack {
            Color.clear
            imageContent
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .onAppear {
            seedFromCacheIfAvailable()
            if isActivePage || isNearbyPage {
                triggerLoadIfNeeded(force: false)
            }
        }
        .onChange(of: isActivePage) { _, active in
            guard active else { return }
            seedFromCacheIfAvailable()
            #if canImport(UIKit)
            if fullImage == nil {
                // Auto-load or auto-retry whenever the user switches onto a page that
                // isn't loaded yet (e.g. cancelled prefetch or transient failure).
                if activeLoadTask == nil {
                    triggerLoadIfNeeded(force: true)
                }
            }
            #endif
        }
        .onChange(of: isNearbyPage) { _, nearby in
            guard nearby else { return }
            seedFromCacheIfAvailable()
            #if canImport(UIKit)
            if fullImage == nil && activeLoadTask == nil && loadPhase != .failed {
                triggerLoadIfNeeded(force: false)
            }
            #endif
        }
        .onDisappear {
            activeLoadTask?.cancel()
            activeLoadTask = nil
            #if canImport(UIKit)
            if fullImage == nil && hasFetchableSource && loadPhase == .loading {
                // Keep .loading state cleanly while offscreen so re-entering never flashes error.
                loadPhase = .loading
            }
            #endif
        }
    }

    @ViewBuilder
    private var imageContent: some View {
        #if canImport(UIKit)
        let displayImage = fullImage ?? thumbnailImage
        let isShowingThumbnailOnly = (fullImage == nil && thumbnailImage != nil)

        if let uiImg = displayImage {
            ZStack(alignment: .bottom) {
                ZoomableUIKitImageView(
                    image: uiImg,
                    isActivePage: isActivePage,
                    reduceMotion: reduceMotion,
                    onDismissDragChanged: { dragY in
                        dismissDragY = dragY
                    },
                    onDismissDragEnded: { shouldDismiss in
                        if shouldDismiss {
                            dismissDragY = 0
                            onDismissRequest()
                        } else {
                            withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                                dismissDragY = 0
                            }
                        }
                    }
                )
                .ignoresSafeArea()

                if isShowingThumbnailOnly && loadPhase == .loading {
                    HStack(spacing: 8) {
                        ProgressView()
                            .controlSize(.small)
                            .tint(.white)
                        Text(lang.t("Loading full image…", "正在加载原图…"))
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(Color.white.opacity(0.92))
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .background(.ultraThinMaterial, in: Capsule())
                    .overlay(
                        Capsule()
                            .strokeBorder(Color.white.opacity(0.16), lineWidth: 0.75)
                    )
                    .environment(\.colorScheme, .dark)
                    .padding(.bottom, 54)
                    .accessibilityIdentifier("image-preview-loading")
                } else if isShowingThumbnailOnly && loadPhase == .failed && hasFetchableSource {
                    HStack(spacing: 10) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(Color.orange)
                        Text(lang.t("Full image unavailable", "原图加载失败"))
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(Color.white.opacity(0.9))
                        Button {
                            AntigravityHaptics.selection()
                            triggerLoadIfNeeded(force: true)
                        } label: {
                            HStack(spacing: 4) {
                                Image(systemName: "arrow.clockwise")
                                    .font(.system(size: 11, weight: .semibold))
                                Text(lang.t("Retry", "重试"))
                                    .font(.system(size: 12, weight: .semibold))
                            }
                            .foregroundStyle(Color.white)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(Color.white.opacity(0.18), in: Capsule())
                        }
                        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.94, pressedOpacity: 0.85))
                        .accessibilityIdentifier("image-preview-retry")
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .background(.ultraThinMaterial, in: Capsule())
                    .overlay(
                        Capsule()
                            .strokeBorder(Color.white.opacity(0.16), lineWidth: 0.75)
                    )
                    .environment(\.colorScheme, .dark)
                    .padding(.bottom, 54)
                    .accessibilityElement(children: .contain)
                    .accessibilityIdentifier("image-preview-error")
                }
            }
        } else if loadPhase == .loading {
            VStack(spacing: 12) {
                ProgressView()
                    .controlSize(.regular)
                    .tint(.white)
                Text(lang.t("Loading image…", "正在加载图片…"))
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(Color.white.opacity(0.78))
            }
            .padding(.horizontal, 22)
            .padding(.vertical, 16)
            .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .environment(\.colorScheme, .dark)
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("image-preview-loading")
        } else {
            unavailableState
        }
        #else
        unavailableState
        #endif
    }

    private var unavailableState: some View {
        VStack(spacing: 12) {
            Image(systemName: "photo.badge.exclamationmark")
                .font(.system(size: 34, weight: .light))
                .foregroundStyle(Color.white.opacity(0.72))
            Text(lang.t("Failed to load image", "图片加载失败"))
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(Color.white.opacity(0.92))
            if !item.title.isEmpty {
                Text(item.title)
                    .font(.system(size: 12, design: .monospaced))
                    .foregroundStyle(Color.white.opacity(0.6))
                    .lineLimit(2)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 24)
            }
            Text(
                hasFetchableSource
                    ? lang.t("Check host or network connection and try again.", "请检查主机或网络连接后重试。")
                    : lang.t("Image data is unavailable.", "图片数据不可用。")
            )
            .font(.system(size: 12.5))
            .foregroundStyle(Color.white.opacity(0.58))
            .multilineTextAlignment(.center)
            .padding(.horizontal, 28)

            if hasFetchableSource {
                Button {
                    AntigravityHaptics.selection()
                    triggerLoadIfNeeded(force: true)
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "arrow.clockwise")
                            .font(.system(size: 13, weight: .semibold))
                        Text(lang.t("Retry", "重试"))
                            .font(.system(size: 14, weight: .semibold))
                    }
                    .foregroundStyle(Color.white)
                    .padding(.horizontal, 18)
                    .padding(.vertical, 9)
                    .background(Color.white.opacity(0.16), in: Capsule())
                    .overlay(
                        Capsule()
                            .strokeBorder(Color.white.opacity(0.24), lineWidth: 0.75)
                    )
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.94, pressedOpacity: 0.85))
                .padding(.top, 4)
                .accessibilityIdentifier("image-preview-retry")
            }
        }
        .padding(.horizontal, 24)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("image-preview-error")
    }
}

#if canImport(UIKit)
/// Native `UIScrollView`-backed zoomable photo view modeled after Apple Photos.
///
/// Key gesture-arbitration invariants:
/// - At `1x` zoom, `scrollView.panGestureRecognizer` is disabled so horizontal swipes pass
///   directly to the enclosing `TabView(.page)` pager with zero gesture conflict.
/// - Pinch-to-zoom (`1x–4x`) and double-tap zoom (`1x ↔ 2.5x`) work natively via `UIScrollView`
///   and dynamically re-enable panning whenever `zoomScale > 1.01`.
/// - Vertical swipe-to-dismiss only begins when `zoomScale <= 1.01` and velocity is strictly
///   vertical (`|vy| > |vx| * 1.4`), never intercepting horizontal page swipes.
private struct ZoomableUIKitImageView: UIViewRepresentable {
    let image: UIImage
    let isActivePage: Bool
    let reduceMotion: Bool
    let onDismissDragChanged: (CGFloat) -> Void
    let onDismissDragEnded: (Bool) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(parent: self)
    }

    func makeUIView(context: Context) -> ZoomableImageContainerView {
        let container = ZoomableImageContainerView()
        let scrollView = container.scrollView
        scrollView.delegate = context.coordinator
        scrollView.panGestureRecognizer.isEnabled = false

        let doubleTap = UITapGestureRecognizer(
            target: context.coordinator,
            action: #selector(Coordinator.handleDoubleTap(_:))
        )
        doubleTap.numberOfTapsRequired = 2
        scrollView.addGestureRecognizer(doubleTap)

        let verticalDismissPan = UIPanGestureRecognizer(
            target: context.coordinator,
            action: #selector(Coordinator.handleVerticalDismissPan(_:))
        )
        verticalDismissPan.delegate = context.coordinator
        container.addGestureRecognizer(verticalDismissPan)

        context.coordinator.containerView = container
        container.setImage(image)
        return container
    }

    func updateUIView(_ uiView: ZoomableImageContainerView, context: Context) {
        context.coordinator.parent = self
        uiView.setImage(image)
        if !isActivePage && uiView.scrollView.zoomScale > 1.01 {
            uiView.scrollView.setZoomScale(1.0, animated: false)
            uiView.scrollView.panGestureRecognizer.isEnabled = false
            uiView.centerImageView()
        }
    }

    @MainActor
    final class Coordinator: NSObject, UIScrollViewDelegate, UIGestureRecognizerDelegate {
        var parent: ZoomableUIKitImageView
        weak var containerView: ZoomableImageContainerView?

        init(parent: ZoomableUIKitImageView) {
            self.parent = parent
        }

        func viewForZooming(in scrollView: UIScrollView) -> UIView? {
            containerView?.imageView
        }

        func scrollViewDidZoom(_ scrollView: UIScrollView) {
            containerView?.centerImageView()
            scrollView.panGestureRecognizer.isEnabled = scrollView.zoomScale > 1.01
        }

        func scrollViewDidEndZooming(_ scrollView: UIScrollView, with view: UIView?, atScale scale: CGFloat) {
            if scale <= 1.05 {
                scrollView.setZoomScale(1.0, animated: !parent.reduceMotion)
                scrollView.panGestureRecognizer.isEnabled = false
            } else {
                scrollView.panGestureRecognizer.isEnabled = true
            }
            containerView?.centerImageView()
        }

        @objc func handleDoubleTap(_ gesture: UITapGestureRecognizer) {
            guard let container = containerView else { return }
            let scrollView = container.scrollView
            let animated = !parent.reduceMotion
            AntigravityHaptics.selection()
            if scrollView.zoomScale > 1.05 {
                scrollView.setZoomScale(1.0, animated: animated)
                scrollView.panGestureRecognizer.isEnabled = false
            } else {
                let targetScale: CGFloat = 2.5
                let tapPoint = gesture.location(in: container.imageView)
                let width = scrollView.bounds.width / targetScale
                let height = scrollView.bounds.height / targetScale
                let zoomRect = CGRect(
                    x: tapPoint.x - width / 2,
                    y: tapPoint.y - height / 2,
                    width: width,
                    height: height
                )
                scrollView.panGestureRecognizer.isEnabled = true
                scrollView.zoom(to: zoomRect, animated: animated)
            }
        }

        func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
            guard let pan = gestureRecognizer as? UIPanGestureRecognizer,
                  let container = containerView else {
                return false
            }
            guard container.scrollView.zoomScale <= 1.01 else { return false }
            let velocity = pan.velocity(in: container)
            // Strictly vertical swipes only — never intercept horizontal page swipes.
            return abs(velocity.y) > abs(velocity.x) * 1.4 && abs(velocity.y) > 40
        }

        @objc func handleVerticalDismissPan(_ pan: UIPanGestureRecognizer) {
            guard let container = containerView else { return }
            let translation = pan.translation(in: container)
            let velocity = pan.velocity(in: container)
            switch pan.state {
            case .began, .changed:
                container.scrollView.transform = CGAffineTransform(translationX: 0, y: translation.y)
                parent.onDismissDragChanged(translation.y)
            case .ended, .cancelled, .failed:
                let shouldDismiss = pan.state == .ended
                    && (abs(translation.y) > 110 || abs(velocity.y) > 700)
                if shouldDismiss {
                    parent.onDismissDragEnded(true)
                } else {
                    if parent.reduceMotion {
                        container.scrollView.transform = .identity
                    } else {
                        UIView.animate(
                            withDuration: 0.28,
                            delay: 0,
                            usingSpringWithDamping: 0.88,
                            initialSpringVelocity: 0.5,
                            options: [.allowUserInteraction, .beginFromCurrentState]
                        ) {
                            container.scrollView.transform = .identity
                        }
                    }
                    parent.onDismissDragEnded(false)
                }
            default:
                break
            }
        }
    }
}

@MainActor
private final class ZoomableImageContainerView: UIView {
    let scrollView = UIScrollView()
    let imageView = UIImageView()
    private var lastLayoutSize: CGSize = .zero

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .clear

        scrollView.backgroundColor = .clear
        scrollView.minimumZoomScale = 1.0
        scrollView.maximumZoomScale = 4.0
        scrollView.bouncesZoom = true
        scrollView.alwaysBounceHorizontal = false
        scrollView.alwaysBounceVertical = false
        scrollView.showsHorizontalScrollIndicator = false
        scrollView.showsVerticalScrollIndicator = false
        scrollView.contentInsetAdjustmentBehavior = .never
        scrollView.decelerationRate = .fast
        addSubview(scrollView)

        imageView.contentMode = .scaleAspectFit
        imageView.clipsToBounds = true
        imageView.isUserInteractionEnabled = true
        scrollView.addSubview(imageView)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    func setImage(_ image: UIImage) {
        guard image.size.width > 0 && image.size.height > 0 else { return }
        if imageView.image === image { return }
        imageView.image = image
        scrollView.transform = .identity
        lastLayoutSize = .zero
        setNeedsLayout()
        layoutIfNeeded()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard bounds.size.width > 0 && bounds.size.height > 0 else { return }
        if lastLayoutSize == bounds.size { return }
        lastLayoutSize = bounds.size

        scrollView.transform = .identity
        scrollView.frame = bounds
        scrollView.zoomScale = 1.0
        scrollView.panGestureRecognizer.isEnabled = false

        let fittedSize = aspectFitSize(for: imageView.image?.size ?? bounds.size, in: bounds.size)
        imageView.frame = CGRect(origin: .zero, size: fittedSize)
        scrollView.contentSize = fittedSize
        centerImageView()
    }

    func centerImageView() {
        let boundsSize = scrollView.bounds.size
        var frameToCenter = imageView.frame
        if frameToCenter.size.width < boundsSize.width {
            frameToCenter.origin.x = (boundsSize.width - frameToCenter.size.width) / 2.0
        } else {
            frameToCenter.origin.x = 0
        }
        if frameToCenter.size.height < boundsSize.height {
            frameToCenter.origin.y = (boundsSize.height - frameToCenter.size.height) / 2.0
        } else {
            frameToCenter.origin.y = 0
        }
        imageView.frame = frameToCenter
    }

    private func aspectFitSize(for imageSize: CGSize, in containerSize: CGSize) -> CGSize {
        guard imageSize.width > 0 && imageSize.height > 0 else { return containerSize }
        let horizontalInset: CGFloat = 0
        let verticalInset: CGFloat = 96
        let availW = max(1, containerSize.width - horizontalInset)
        let availH = max(1, containerSize.height - verticalInset)
        let widthRatio = availW / imageSize.width
        let heightRatio = availH / imageSize.height
        let scale = min(widthRatio, heightRatio)
        return CGSize(
            width: max(1, (imageSize.width * scale).rounded()),
            height: max(1, (imageSize.height * scale).rounded())
        )
    }
}
#endif
