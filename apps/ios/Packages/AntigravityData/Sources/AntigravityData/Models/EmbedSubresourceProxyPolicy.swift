import Foundation

/// Shared cross-platform security policy and path resolver for PocketIon's same-origin
/// HTML subresource proxy (1:1 parity with KMP `EmbedSubresourceProxyPolicy`).
///
/// Security invariants (deny-by-default):
/// - Binds each HTML preview to an isolated per-session virtual origin keyed by a random token.
/// - Jails relative subresource requests strictly to the entry HTML's parent directory
///   (or `.design/` when the entry lives inside `/.design/previews/`).
/// - Rejects path traversal (`..`, `.`), double-encoding (`%25`), backslashes, null/control bytes,
///   drive-letter colons, and hidden dotfiles (`.env`, `.git`, `.ssh`, ...).
/// - Restricts proxied subresources to a strict static web-asset extension allowlist and exact MIME types.
/// - Emits a strict Content-Security-Policy blocking network exfiltration (`connect-src`/`img-src`/`base-uri`).
public enum EmbedSubresourceProxyPolicy {
    /// Custom URL scheme registered on iOS `WKWebViewConfiguration` (never hits mDNS).
    public static let iosScheme: String = "pocketion-embed"

    /// RFC 2606 guaranteed non-routable virtual host suffix intercepted on Android `WebView`.
    public static let androidVirtualHostSuffix: String = ".embed.pocketion.invalid"

    /// Maximum distinct subresources fetched per preview session.
    public static let maxSubresourcesPerSession: Int = 64

    /// Maximum byte size of any single proxied subresource (4 MB).
    public static let maxSingleSubresourceBytes: Int = 4 * 1024 * 1024

    /// Maximum cumulative subresource bytes served in one preview session (24 MB).
    public static let maxTotalSessionBytes: Int64 = 24 * 1024 * 1024

    /// Maximum concurrent RPC subresource fetches per preview session.
    public static let maxConcurrentRequestsPerSession: Int = 4

    /// Strict static web-asset allowlist (extension -> exact MIME type).
    public static let allowedMimeByExtension: [String: String] = [
        "css": "text/css; charset=utf-8",
        "js": "application/javascript; charset=utf-8",
        "mjs": "application/javascript; charset=utf-8",
        "cjs": "application/javascript; charset=utf-8",
        "json": "application/json; charset=utf-8",
        "webmanifest": "application/manifest+json; charset=utf-8",
        "wasm": "application/wasm",
        "svg": "image/svg+xml",
        "png": "image/png",
        "jpg": "image/jpeg",
        "jpeg": "image/jpeg",
        "webp": "image/webp",
        "gif": "image/gif",
        "ico": "image/x-icon",
        "avif": "image/avif",
        "bmp": "image/bmp",
        "woff2": "font/woff2",
        "woff": "font/woff",
        "ttf": "font/ttf",
        "otf": "font/otf",
        "mp3": "audio/mpeg",
        "wav": "audio/wav",
        "ogg": "audio/ogg",
        "m4a": "audio/mp4",
        "aac": "audio/aac",
        "mp4": "video/mp4",
        "webm": "video/webm",
    ]

    private static let textExtensions: Set<String> = [
        "css", "js", "mjs", "cjs", "json", "webmanifest", "svg"
    ]

    public struct SubresourceJail: Sendable, Equatable, Hashable {
        /// Canonical host directory that bounds every allowed subresource (no trailing slash).
        public let jailRoot: String
        /// Relative directory of the entry HTML inside `jailRoot` (empty or `"previews"`).
        public let entryRelativeDir: String
        /// File name of the entry HTML (e.g. `"index.html"`).
        public let entryFileName: String

        public init(jailRoot: String, entryRelativeDir: String, entryFileName: String) {
            self.jailRoot = jailRoot
            self.entryRelativeDir = entryRelativeDir
            self.entryFileName = entryFileName
        }
    }

    public enum BlockReason: String, Sendable, Equatable {
        case invalidPath
        case pathTraversal
        case hiddenFile
        case disallowedExtension
        case sessionExpired
        case quotaExceeded
        case payloadTooLarge

        public var httpStatus: Int {
            switch self {
            case .invalidPath: return 400
            case .pathTraversal, .hiddenFile, .disallowedExtension, .sessionExpired: return 403
            case .quotaExceeded: return 429
            case .payloadTooLarge: return 413
            }
        }
    }

    public enum SubresourceResolution: Sendable, Equatable {
        case allowed(
            hostURI: String,
            hostPath: String,
            relativePath: String,
            mimeType: String,
            isText: Bool
        )
        case blocked(reason: BlockReason, httpStatus: Int)
    }

    /// Validates a per-preview session token (16–64 lowercase ASCII hex/alphanumeric characters).
    public static func isValidSessionToken(_ token: String?) -> Bool {
        guard let raw = token?.trimmingCharacters(in: .whitespacesAndNewlines) else { return false }
        guard raw.count >= 16, raw.count <= 64 else { return false }
        return raw.unicodeScalars.allSatisfy { scalar in
            (scalar.value >= 97 && scalar.value <= 122) || (scalar.value >= 48 && scalar.value <= 57)
        }
    }

    /// Extracts the validated session token from an Android virtual host
    /// (`<token>.embed.pocketion.invalid`), or returns `nil` if it does not match.
    public static func extractAndroidSessionToken(host: String?) -> String? {
        guard let lower = host?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased(),
              lower.hasSuffix(androidVirtualHostSuffix) else {
            return nil
        }
        let candidate = String(lower.dropLast(androidVirtualHostSuffix.count))
        guard !candidate.contains("."), isValidSessionToken(candidate) else { return nil }
        return candidate
    }

    /// Returns `true` when `url` targets a valid iOS or Android per-session virtual origin.
    public static func isVirtualPreviewOriginURL(_ url: URL?) -> Bool {
        guard let url else { return false }
        let scheme = (url.scheme ?? "").lowercased()
        let host = (url.host ?? "").lowercased()
        switch scheme {
        case iosScheme:
            return isValidSessionToken(host)
        case "https":
            return extractAndroidSessionToken(host: host) != nil
        default:
            return false
        }
    }

    /// Derives the host-side directory jail from an entry HTML's source URI.
    /// Returns `nil` for inline/data/http(s) URIs or paths without a safe non-root parent directory.
    public static func deriveJail(entrySourceURI: String?) -> SubresourceJail? {
        guard let raw = entrySourceURI?.trimmingCharacters(in: .whitespacesAndNewlines),
              !raw.isEmpty else {
            return nil
        }
        let lower = raw.lowercased()
        if lower.hasPrefix("data:") || lower.hasPrefix("http://") || lower.hasPrefix("https://") {
            return nil
        }
        if raw.contains("://") && !lower.hasPrefix("file://") {
            return nil
        }

        var normalized = ResolvedEmbedResource.normalizePath(raw).replacingOccurrences(of: "\\", with: "/")
        while normalized.hasSuffix("/") { normalized.removeLast() }
        guard !normalized.isEmpty else { return nil }
        if normalized.unicodeScalars.contains(where: { $0.value == 0 || $0.value < 0x20 }) {
            return nil
        }

        guard let lastSlash = normalized.lastIndex(of: "/"),
              lastSlash > normalized.startIndex else {
            return nil
        }
        let entryDir = String(normalized[..<lastSlash])
        let entryFileName = String(normalized[normalized.index(after: lastSlash)...])
        guard !entryFileName.isEmpty, entryFileName != ".", entryFileName != ".." else {
            return nil
        }
        guard !isFilesystemRoot(entryDir) else { return nil }

        let dirSegments = entryDir.split(separator: "/", omittingEmptySubsequences: true)
        if dirSegments.contains(where: { $0 == "." || $0 == ".." }) {
            return nil
        }

        let designPreviewsSuffix = "/.design/previews"
        if entryDir.lowercased().hasSuffix(designPreviewsSuffix) {
            let designRoot = String(entryDir.dropLast("/previews".count))
            if !isFilesystemRoot(designRoot) {
                return SubresourceJail(
                    jailRoot: designRoot,
                    entryRelativeDir: "previews",
                    entryFileName: entryFileName
                )
            }
        }

        return SubresourceJail(
            jailRoot: entryDir,
            entryRelativeDir: "",
            entryFileName: entryFileName
        )
    }

    /// Builds the iOS `pocketion-embed://<token>/...` entry URL for a preview session.
    public static func buildIOSEntryURL(token: String, jail: SubresourceJail) -> URL? {
        URL(string: "\(iosScheme)://\(token)\(buildEntryPath(jail: jail))")
    }

    /// Builds the Android `https://<token>.embed.pocketion.invalid/...` entry URL for a preview session.
    public static func buildAndroidEntryURL(token: String, jail: SubresourceJail) -> URL? {
        URL(string: "https://\(token)\(androidVirtualHostSuffix)\(buildEntryPath(jail: jail))")
    }

    /// Returns the normalized virtual path of the entry document (e.g. `"/index.html"` or `"/previews/01.html"`).
    public static func buildEntryPath(jail: SubresourceJail) -> String {
        let encodedName = percentEncodePathSegment(jail.entryFileName)
        return jail.entryRelativeDir.isEmpty
            ? "/\(encodedName)"
            : "/\(jail.entryRelativeDir)/\(encodedName)"
    }

    /// Strict Content-Security-Policy for host-backed HTML previews.
    /// Prevents exfiltration of local sibling assets while allowing local JS/CSS/images/fonts/audio/WASM
    /// and the allowlisted gstatic Tailwind script.
    public static func buildSandboxCSP(virtualOrigin: String) -> String {
        var origin = virtualOrigin.trimmingCharacters(in: .whitespacesAndNewlines)
        while origin.hasSuffix("/") { origin.removeLast() }
        let selfAndOrigin = origin.isEmpty ? "'self'" : "'self' \(origin)"
        return [
            "default-src \(selfAndOrigin) data: blob:",
            "connect-src \(selfAndOrigin) data: blob:",
            "img-src \(selfAndOrigin) data: blob:",
            "media-src \(selfAndOrigin) data: blob:",
            "font-src \(selfAndOrigin) data: blob:",
            "style-src \(selfAndOrigin) 'unsafe-inline' data:",
            "script-src \(selfAndOrigin) 'unsafe-inline' 'wasm-unsafe-eval' https://www.gstatic.com/antigravity/",
            "object-src 'none'",
            "base-uri 'none'",
            "form-action 'none'",
        ].joined(separator: "; ")
    }

    /// Validates a subresource request path against `jail` and resolves it to a canonical host URI.
    /// Never trusts raw unvalidated paths; query strings and fragments are stripped before validation.
    public static func resolveRequest(jail: SubresourceJail, rawRequestPath: String) -> SubresourceResolution {
        let noFrag = rawRequestPath.split(separator: "#", maxSplits: 1, omittingEmptySubsequences: false).first.map(String.init) ?? ""
        let stripped = (noFrag.split(separator: "?", maxSplits: 1, omittingEmptySubsequences: false).first.map(String.init) ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)

        guard !stripped.isEmpty, stripped != "/" else {
            return .blocked(reason: .invalidPath, httpStatus: BlockReason.invalidPath.httpStatus)
        }
        if stripped.contains("\\") || stripped.contains("\0") || stripped.lowercased().contains("%00") {
            return .blocked(reason: .invalidPath, httpStatus: BlockReason.invalidPath.httpStatus)
        }
        if stripped.lowercased().contains("%25") {
            return .blocked(reason: .pathTraversal, httpStatus: BlockReason.pathTraversal.httpStatus)
        }
        if stripped.hasSuffix("/") {
            return .blocked(reason: .invalidPath, httpStatus: BlockReason.invalidPath.httpStatus)
        }

        guard let decoded = strictPercentDecodeUTF8(stripped),
              !decoded.isEmpty,
              !decoded.hasSuffix("/") else {
            return .blocked(reason: .invalidPath, httpStatus: BlockReason.invalidPath.httpStatus)
        }
        if decoded.unicodeScalars.contains(where: { $0.value == 0 || $0.value < 0x20 || $0 == "\\" }) {
            return .blocked(reason: .invalidPath, httpStatus: BlockReason.invalidPath.httpStatus)
        }

        var trimmedLeading = decoded
        while trimmedLeading.hasPrefix("/") { trimmedLeading.removeFirst() }
        let rawSegments = trimmedLeading.split(separator: "/", omittingEmptySubsequences: false).map(String.init)
        guard !rawSegments.isEmpty, !rawSegments.contains(where: { $0.isEmpty }) else {
            return .blocked(reason: .invalidPath, httpStatus: BlockReason.invalidPath.httpStatus)
        }

        for seg in rawSegments {
            if seg == "." || seg == ".." {
                return .blocked(reason: .pathTraversal, httpStatus: BlockReason.pathTraversal.httpStatus)
            }
            if seg.hasPrefix(".") {
                return .blocked(reason: .hiddenFile, httpStatus: BlockReason.hiddenFile.httpStatus)
            }
            if seg.contains(":") {
                return .blocked(reason: .invalidPath, httpStatus: BlockReason.invalidPath.httpStatus)
            }
        }

        guard let fileName = rawSegments.last,
              let dotIdx = fileName.lastIndex(of: "."),
              dotIdx > fileName.startIndex,
              fileName.index(after: dotIdx) < fileName.endIndex else {
            return .blocked(reason: .disallowedExtension, httpStatus: BlockReason.disallowedExtension.httpStatus)
        }
        let ext = String(fileName[fileName.index(after: dotIdx)...]).lowercased()
        guard let mimeType = allowedMimeByExtension[ext] else {
            return .blocked(reason: .disallowedExtension, httpStatus: BlockReason.disallowedExtension.httpStatus)
        }

        let relativePath = rawSegments.joined(separator: "/")
        let hostPath = "\(jail.jailRoot)/\(relativePath)"
        guard hostPath.hasPrefix("\(jail.jailRoot)/") else {
            return .blocked(reason: .pathTraversal, httpStatus: BlockReason.pathTraversal.httpStatus)
        }
        let hostURI = ResolvedEmbedResource.toFileURIIfLocalPath(hostPath)

        return .allowed(
            hostURI: hostURI,
            hostPath: hostPath,
            relativePath: relativePath,
            mimeType: mimeType,
            isText: textExtensions.contains(ext)
        )
    }

    private static func isFilesystemRoot(_ dir: String) -> Bool {
        if dir.isEmpty || dir == "/" { return true }
        var stripped = dir
        while stripped.hasPrefix("/") { stripped.removeFirst() }
        let scalars = Array(stripped.unicodeScalars)
        return scalars.count == 2
            && ((scalars[0].value >= 65 && scalars[0].value <= 90) || (scalars[0].value >= 97 && scalars[0].value <= 122))
            && scalars[1] == ":"
    }

    private static func strictPercentDecodeUTF8(_ input: String) -> String? {
        guard input.contains("%") else { return input }
        var bytes: [UInt8] = []
        bytes.reserveCapacity(input.utf8.count)
        let chars = Array(input)
        var i = 0
        while i < chars.count {
            if chars[i] == "%" {
                guard i + 2 < chars.count,
                      let hi = hexDigit(chars[i + 1]),
                      let lo = hexDigit(chars[i + 2]) else {
                    return nil
                }
                bytes.append((hi << 4) | lo)
                i += 3
            } else {
                bytes.append(contentsOf: String(chars[i]).utf8)
                i += 1
            }
        }
        return String(bytes: bytes, encoding: .utf8)
    }

    private static func hexDigit(_ c: Character) -> UInt8? {
        guard let v = c.asciiValue else { return nil }
        switch v {
        case 48...57: return v - 48
        case 65...70: return v - 65 + 10
        case 97...102: return v - 97 + 10
        default: return nil
        }
    }

    private static func percentEncodePathSegment(_ segment: String) -> String {
        let hex = Array("0123456789ABCDEF")
        var out = ""
        out.reserveCapacity(segment.utf8.count)
        for byte in segment.utf8 {
            if (byte >= 65 && byte <= 90)
                || (byte >= 97 && byte <= 122)
                || (byte >= 48 && byte <= 57)
                || byte == 45 || byte == 95 || byte == 46 || byte == 126 {
                out.append(Character(UnicodeScalar(byte)))
            } else {
                out.append("%")
                out.append(hex[Int(byte >> 4)])
                out.append(hex[Int(byte & 0x0F)])
            }
        }
        return out
    }
}
