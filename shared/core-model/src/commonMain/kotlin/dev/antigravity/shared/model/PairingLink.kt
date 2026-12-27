package dev.antigravity.shared.model

/**
 * What a direct pairing link says. It is read here only, so the address that a question shows is the one that gets
 * connected, also when the link has two of them.
 *
 * Swift twin: `PairingLink.swift`.
 */
public data class DirectPairingLink(
    public val endpointUrl: String,
    public val csrfToken: String,
    public val certSha256: String?,
    /** What the link calls the computer. Anybody can write one, so it proves nothing. */
    public val name: String?,
) {
    public companion object {
        public fun parse(rawUri: String): DirectPairingLink? {
            val trimmed = rawUri.trim()
            if (!RemoteHostInstance.isDirectLanPairingUri(trimmed)) return null
            val said = SimpleUriParts.parse(trimmed)?.queryParams ?: return null
            fun first(key: String) = said.firstOrNull { it.first == key }?.second
            return DirectPairingLink(
                endpointUrl = first("url").orEmpty().trim(),
                csrfToken = first("csrf").orEmpty(),
                certSha256 = first("sha256")?.takeIf { it.isNotBlank() },
                name = first("name")?.takeIf { it.isNotBlank() },
            )
        }
    }
}

/**
 * The question before a pairing link connects that was opened outside the app: any page or message can hold one, and
 * the messages and files of the person go to its address.
 *
 * Swift twin: `PairingLink.swift`.
 *
 * @property address where the link really leads, with nothing of what it says about itself
 */
public data class PairingLinkQuestion(
    public val link: String,
    public val address: String,
    public val name: String? = null,
) {
    public fun title(language: AppLanguage): String = UeWords.connectToAddress(address, language)

    public fun message(language: AppLanguage): String =
        name?.let { UeWords.linkAsksToConnectNamed(it, language) } ?: UeWords.linkAsksToConnect(language)

    public companion object {
        /** A longer host would lose its end, and the end says whose it is. */
        private const val LONGEST_ADDRESS = 80
        private const val LONGEST_NAME = 40
        private val hostAndPort = Regex("""(\[[0-9A-Fa-f:.]+]|[A-Za-z0-9._-]+)(:\d{1,5})?""")
        private val instance = Regex("""[A-Za-z0-9._-]{1,128}""")
        private val spaces = Regex("""\s+""")

        /** `null` when it can't be said for certain where [rawUri] leads. Such a link connects to nothing. */
        public fun of(rawUri: String): PairingLinkQuestion? {
            val link = rawUri.trim()
            DirectPairingLink.parse(link)?.let { direct ->
                return addressOf(direct.endpointUrl)?.let { PairingLinkQuestion(link, it, cleaned(direct.name)) }
            }
            val target = RemoteHostInstance.parseRemoteControlTarget(link) ?: return null
            if (target.instanceId.isEmpty()) {
                return addressOf(target.originalUrlString ?: target.relayOrigin)?.let { PairingLinkQuestion(link, it) }
            }
            if (!instance.matches(target.instanceId)) return null
            return addressOf(target.relayOrigin)?.let { PairingLinkQuestion(link, "$it/r/${target.instanceId}") }
        }

        /** Whether [rawUri] leads to a computer of the relay that is here already, so there is nothing to ask. */
        public fun isForAKnownComputer(rawUri: String, knownHosts: List<RemoteHostInstance>): Boolean {
            val target = RemoteHostInstance.parseRemoteControlTarget(rawUri) ?: return false
            return target.instanceId.isNotEmpty() && knownHosts.any { host ->
                host.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                    host.instanceId == target.instanceId &&
                    addressOf(host.endpointUrl) == addressOf(target.relayOrigin)
            }
        }

        /** Host and port of a web address. `null` for anything that two readers could understand differently. */
        internal fun addressOf(url: String): String? {
            val afterScheme = when {
                url.startsWith("https://", ignoreCase = true) -> url.substring("https://".length)
                url.startsWith("http://", ignoreCase = true) -> url.substring("http://".length)
                else -> return null
            }
            if (url.any { it.isWhitespace() || it == '\\' }) return null
            val authority = afterScheme.takeWhile { it != '/' && it != '?' && it != '#' }
            return authority.takeIf { it.length <= LONGEST_ADDRESS && hostAndPort.matches(it) }?.lowercase()
        }

        /** Without what can't be seen or turns the words around it. */
        private fun cleaned(name: String?): String? = name
            ?.filterNot { it.category == CharCategory.FORMAT || it == '“' || it == '”' }
            ?.map { if (it.category == CharCategory.CONTROL) ' ' else it }
            ?.joinToString("")
            ?.replace(spaces, " ")
            ?.trim()
            ?.take(LONGEST_NAME)
            ?.takeIf { it.isNotEmpty() }
    }
}
