package dev.antigravity.shared.model

/**
 * Shared cross-platform security policy and path resolver for PocketIon's same-origin
 * HTML subresource proxy (iOS `WKURLSchemeHandler` + Android `WebViewClient.shouldInterceptRequest`).
 *
 * Security invariants (deny-by-default):
 * - Binds each HTML preview to an isolated per-session virtual origin keyed by a random token.
 * - Jails relative subresource requests strictly to the entry HTML's parent directory
 *   (or `.design/` when the entry lives inside `/.design/previews/`).
 * - Rejects path traversal (`..`, `.`), double-encoding (`%25`), backslashes, null/control bytes,
 *   drive-letter colons, and hidden dotfiles (`.env`, `.git`, `.ssh`, ...).
 * - Restricts proxied subresources to a strict static web-asset extension allowlist and exact MIME types.
 * - Emits a strict Content-Security-Policy blocking network exfiltration (`connect-src`/`img-src`/`base-uri`).
 */
public object EmbedSubresourceProxyPolicy {

    /** Custom URL scheme registered on iOS `WKWebViewConfiguration` (never hits mDNS). */
    public const val IOS_SCHEME: String = "pocketion-embed"

    /** RFC 2606 guaranteed non-routable virtual host suffix intercepted on Android `WebView`. */
    public const val ANDROID_VIRTUAL_HOST_SUFFIX: String = ".embed.pocketion.invalid"

    /** Maximum distinct subresources fetched per preview session. */
    public const val MAX_SUBRESOURCES_PER_SESSION: Int = 64

    /** Maximum byte size of any single proxied subresource (4 MB). */
    public const val MAX_SINGLE_SUBRESOURCE_BYTES: Int = 4 * 1024 * 1024

    /** Maximum cumulative subresource bytes served in one preview session (24 MB). */
    public const val MAX_TOTAL_SESSION_BYTES: Long = 24L * 1024L * 1024L

    /** Maximum concurrent RPC subresource fetches per preview session. */
    public const val MAX_CONCURRENT_REQUESTS_PER_SESSION: Int = 4

    /** Strict static web-asset allowlist (extension -> exact MIME type). */
    public val ALLOWED_MIME_BY_EXTENSION: Map<String, String> = mapOf(
        "css" to "text/css; charset=utf-8",
        "js" to "application/javascript; charset=utf-8",
        "mjs" to "application/javascript; charset=utf-8",
        "cjs" to "application/javascript; charset=utf-8",
        "json" to "application/json; charset=utf-8",
        "webmanifest" to "application/manifest+json; charset=utf-8",
        "wasm" to "application/wasm",
        "svg" to "image/svg+xml",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "webp" to "image/webp",
        "gif" to "image/gif",
        "ico" to "image/x-icon",
        "avif" to "image/avif",
        "bmp" to "image/bmp",
        "woff2" to "font/woff2",
        "woff" to "font/woff",
        "ttf" to "font/ttf",
        "otf" to "font/otf",
        "mp3" to "audio/mpeg",
        "wav" to "audio/wav",
        "ogg" to "audio/ogg",
        "m4a" to "audio/mp4",
        "aac" to "audio/aac",
        "mp4" to "video/mp4",
        "webm" to "video/webm",
    )

    private val TEXT_EXTENSIONS: Set<String> = setOf("css", "js", "mjs", "cjs", "json", "webmanifest", "svg")

    public data class SubresourceJail(
        /** Canonical host directory that bounds every allowed subresource (no trailing slash). */
        public val jailRoot: String,
        /** Relative directory of the entry HTML inside [jailRoot] (empty or `"previews"`). */
        public val entryRelativeDir: String,
        /** File name of the entry HTML (e.g. `"index.html"`). */
        public val entryFileName: String,
    )

    public enum class BlockReason(public val httpStatus: Int) {
        INVALID_PATH(400),
        PATH_TRAVERSAL(403),
        HIDDEN_FILE(403),
        DISALLOWED_EXTENSION(403),
        SESSION_EXPIRED(403),
        QUOTA_EXCEEDED(429),
        PAYLOAD_TOO_LARGE(413),
    }

    public sealed interface SubresourceResolution {
        public data class Allowed(
            public val hostUri: String,
            public val hostPath: String,
            public val relativePath: String,
            public val mimeType: String,
            public val isText: Boolean,
        ) : SubresourceResolution

        public data class Blocked(
            public val reason: BlockReason,
            public val httpStatus: Int = reason.httpStatus,
        ) : SubresourceResolution
    }

    /**
     * Validates a per-preview session token (16–64 lowercase ASCII hex/alphanumeric characters).
     */
    public fun isValidSessionToken(token: String?): Boolean {
        val t = token?.trim().orEmpty()
        if (t.length !in 16..64) return false
        return t.all { it in 'a'..'z' || it in '0'..'9' }
    }

    /**
     * Extracts the validated session token from an Android virtual host
     * (`<token>.embed.pocketion.invalid`), or returns `null` if it does not match.
     */
    public fun extractAndroidSessionToken(host: String?): String? {
        val lower = host?.trim()?.lowercase().orEmpty()
        if (!lower.endsWith(ANDROID_VIRTUAL_HOST_SUFFIX)) return null
        val candidate = lower.removeSuffix(ANDROID_VIRTUAL_HOST_SUFFIX)
        if (candidate.contains('.')) return null
        return candidate.takeIf { isValidSessionToken(it) }
    }

    /**
     * Extracts the lowercase host when [rawUrl] is an `https://` URL targeting the Android virtual
     * proxy host suffix (`.embed.pocketion.invalid`), or returns `null` for unrelated URLs.
     */
    public fun extractAndroidVirtualHost(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val parsed = SimpleUriParts.parse(trimmed) ?: return null
        if (!parsed.scheme.equals("https", ignoreCase = true)) return null
        val host = parsed.host.lowercase()
        return host.takeIf { it.endsWith(ANDROID_VIRTUAL_HOST_SUFFIX) }
    }

    /** Returns `true` when [rawUrl] targets a valid iOS or Android per-session virtual origin. */
    public fun isVirtualPreviewOriginUrl(rawUrl: String?): Boolean {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        val parsed = SimpleUriParts.parse(trimmed) ?: return false
        val scheme = parsed.scheme.lowercase()
        val host = parsed.host.lowercase()
        return when (scheme) {
            IOS_SCHEME -> isValidSessionToken(host)
            "https" -> extractAndroidSessionToken(host) != null
            else -> false
        }
    }

    /**
     * Derives the host-side directory jail from an entry HTML's source URI.
     * Returns `null` for inline/data/http(s) URIs or paths without a safe non-root parent directory.
     */
    public fun deriveJail(entrySourceUri: String?): SubresourceJail? {
        val raw = entrySourceUri?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val lower = raw.lowercase()
        if (lower.startsWith("data:") || lower.startsWith("http://") || lower.startsWith("https://")) {
            return null
        }
        // Only local paths or `file://` URIs can anchor a host directory jail.
        if (raw.contains("://") && !lower.startsWith("file://")) return null

        val normalized = ResolvedEmbedResource.normalizePath(raw)
            .replace('\\', '/')
            .trimEnd('/')
        if (normalized.isEmpty()) return null
        if (normalized.any { it == '\u0000' || it < ' ' }) return null

        val lastSlash = normalized.lastIndexOf('/')
        if (lastSlash <= 0) return null
        val entryDir = normalized.substring(0, lastSlash)
        val entryFileName = normalized.substring(lastSlash + 1)
        if (entryFileName.isEmpty() || entryFileName == "." || entryFileName == "..") return null

        // Refuse filesystem root or bare Windows drive root (e.g. "/" or "C:").
        if (isFilesystemRoot(entryDir)) return null

        // Reject entry paths containing unnormalized traversal segments.
        val dirSegments = entryDir.split('/').filter { it.isNotEmpty() }
        if (dirSegments.any { it == "." || it == ".." }) return null

        // Safe bounded exception for `.design/previews/<board>.html` referencing `../tokens.css` or `../assets/*`:
        // widen jail root by at most 1 level to `.design` when the parent directory is explicitly `/.design/previews`.
        val designPreviewsSuffix = "/.design/previews"
        if (entryDir.lowercase().endsWith(designPreviewsSuffix)) {
            val designRoot = entryDir.substring(0, entryDir.length - "/previews".length)
            if (!isFilesystemRoot(designRoot)) {
                return SubresourceJail(
                    jailRoot = designRoot,
                    entryRelativeDir = "previews",
                    entryFileName = entryFileName,
                )
            }
        }

        return SubresourceJail(
            jailRoot = entryDir,
            entryRelativeDir = "",
            entryFileName = entryFileName,
        )
    }

    /** Builds the iOS `pocketion-embed://<token>/...` entry URL for a preview session. */
    public fun buildIosEntryUrl(token: String, jail: SubresourceJail): String {
        val origin = "$IOS_SCHEME://$token"
        return "$origin${buildEntryPath(jail)}"
    }

    /** Builds the Android `https://<token>.embed.pocketion.invalid/...` entry URL for a preview session. */
    public fun buildAndroidEntryUrl(token: String, jail: SubresourceJail): String {
        val origin = "https://$token$ANDROID_VIRTUAL_HOST_SUFFIX"
        return "$origin${buildEntryPath(jail)}"
    }

    /** Returns the normalized virtual path of the entry document (e.g. `"/index.html"` or `"/previews/01.html"`). */
    public fun buildEntryPath(jail: SubresourceJail): String {
        val encodedName = percentEncodePathSegment(jail.entryFileName)
        return if (jail.entryRelativeDir.isEmpty()) {
            "/$encodedName"
        } else {
            "/${jail.entryRelativeDir}/$encodedName"
        }
    }

    /**
     * Strict Content-Security-Policy for host-backed HTML previews.
     * Prevents exfiltration of local sibling assets (`connect-src`, `img-src`, `form-action`, `base-uri`)
     * while allowing local JS/CSS/images/fonts/audio/WASM and the allowlisted gstatic Tailwind script.
     */
    public fun buildSandboxCsp(virtualOrigin: String): String {
        val origin = virtualOrigin.trim().trimEnd('/')
        val selfAndOrigin = if (origin.isEmpty()) "'self'" else "'self' $origin"
        return listOf(
            "default-src $selfAndOrigin data: blob:",
            "connect-src $selfAndOrigin data: blob:",
            "img-src $selfAndOrigin data: blob:",
            "media-src $selfAndOrigin data: blob:",
            "font-src $selfAndOrigin data: blob:",
            "style-src $selfAndOrigin 'unsafe-inline' data:",
            "script-src $selfAndOrigin 'unsafe-inline' 'wasm-unsafe-eval' https://www.gstatic.com/antigravity/",
            "object-src 'none'",
            "base-uri 'none'",
            "form-action 'none'",
        ).joinToString("; ")
    }

    /**
     * Validates a subresource request path against [jail] and resolves it to a canonical host URI.
     * Never trusts raw unvalidated paths; query strings and fragments are stripped before validation.
     */
    public fun resolveRequest(jail: SubresourceJail, rawRequestPath: String): SubresourceResolution {
        val stripped = rawRequestPath
            .substringBefore('#')
            .substringBefore('?')
            .trim()
        if (stripped.isEmpty() || stripped == "/") {
            return SubresourceResolution.Blocked(BlockReason.INVALID_PATH)
        }
        // Reject raw backslashes, control chars, null bytes, and double-encoded percent tricks (`%25`).
        if (stripped.contains('\\') || stripped.contains('\u0000') || stripped.contains("%00", ignoreCase = true)) {
            return SubresourceResolution.Blocked(BlockReason.INVALID_PATH)
        }
        if (stripped.contains("%25", ignoreCase = true)) {
            return SubresourceResolution.Blocked(BlockReason.PATH_TRAVERSAL)
        }
        if (stripped.endsWith('/')) {
            return SubresourceResolution.Blocked(BlockReason.INVALID_PATH)
        }

        val decoded = strictPercentDecodeUtf8(stripped)
            ?: return SubresourceResolution.Blocked(BlockReason.INVALID_PATH)
        if (decoded.isEmpty() || decoded.endsWith('/')) {
            return SubresourceResolution.Blocked(BlockReason.INVALID_PATH)
        }
        if (decoded.any { it == '\\' || it == '\u0000' || it < ' ' }) {
            return SubresourceResolution.Blocked(BlockReason.INVALID_PATH)
        }

        val rawSegments = decoded.trimStart('/').split('/')
        if (rawSegments.isEmpty() || rawSegments.any { it.isEmpty() }) {
            return SubresourceResolution.Blocked(BlockReason.INVALID_PATH)
        }

        for (seg in rawSegments) {
            if (seg == "." || seg == "..") {
                return SubresourceResolution.Blocked(BlockReason.PATH_TRAVERSAL)
            }
            if (seg.startsWith('.')) {
                return SubresourceResolution.Blocked(BlockReason.HIDDEN_FILE)
            }
            if (seg.contains(':')) {
                return SubresourceResolution.Blocked(BlockReason.INVALID_PATH)
            }
        }

        val fileName = rawSegments.last()
        val dotIdx = fileName.lastIndexOf('.')
        if (dotIdx <= 0 || dotIdx == fileName.lastIndex) {
            return SubresourceResolution.Blocked(BlockReason.DISALLOWED_EXTENSION)
        }
        val ext = fileName.substring(dotIdx + 1).lowercase()
        val mimeType = ALLOWED_MIME_BY_EXTENSION[ext]
            ?: return SubresourceResolution.Blocked(BlockReason.DISALLOWED_EXTENSION)

        val relativePath = rawSegments.joinToString("/")
        val hostPath = "${jail.jailRoot}/$relativePath"
        if (!hostPath.startsWith("${jail.jailRoot}/")) {
            return SubresourceResolution.Blocked(BlockReason.PATH_TRAVERSAL)
        }
        val hostUri = ResolvedEmbedResource.toFileUriIfLocalPath(hostPath)

        return SubresourceResolution.Allowed(
            hostUri = hostUri,
            hostPath = hostPath,
            relativePath = relativePath,
            mimeType = mimeType,
            isText = ext in TEXT_EXTENSIONS,
        )
    }

    private fun isFilesystemRoot(dir: String): Boolean {
        if (dir.isEmpty() || dir == "/") return true
        // Windows bare drive like "C:" or "/C:"
        val stripped = dir.trimStart('/')
        return stripped.length == 2 && stripped[0].isLetter() && stripped[1] == ':'
    }

    private fun strictPercentDecodeUtf8(input: String): String? {
        if (!input.contains('%')) return input
        val out = ByteArray(input.encodeToByteArray().size)
        var outIdx = 0
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '%') {
                if (i + 2 >= input.length) return null
                val hi = hexDigit(input[i + 1])
                val lo = hexDigit(input[i + 2])
                if (hi < 0 || lo < 0) return null
                out[outIdx++] = ((hi shl 4) or lo).toByte()
                i += 3
            } else {
                val utf8 = ch.toString().encodeToByteArray()
                for (b in utf8) {
                    out[outIdx++] = b
                }
                i++
            }
        }
        return out.copyOf(outIdx).decodeToString()
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    private fun percentEncodePathSegment(segment: String): String {
        val bytes = segment.encodeToByteArray()
        val sb = StringBuilder(bytes.size)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            val c = v.toChar()
            if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '_' || c == '.' || c == '~') {
                sb.append(c)
            } else {
                sb.append('%')
                sb.append("0123456789ABCDEF"[v ushr 4])
                sb.append("0123456789ABCDEF"[v and 0x0F])
            }
        }
        return sb.toString()
    }
}
