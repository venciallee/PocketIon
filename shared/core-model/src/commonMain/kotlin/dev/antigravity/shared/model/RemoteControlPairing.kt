package dev.antigravity.shared.model

/**
 * Where Antigravity on the computer shows its QR code, and the sentences that say so.
 *
 * The names on the computer stay in English in Chinese too: people look for the word they see there.
 * Kept in step with the Swift copy (`AntigravityData` `RemoteControlPairingGuide`).
 */
public object RemoteControlPairingGuide {
    /** It has moved once. When it moves again, this is the only line to change. */
    public const val PATH: String = "Settings → Environments"

    /** The same from the start, for a line that doesn't name the app before it. */
    public const val FULL_PATH: String = "Antigravity → $PATH"

    private const val SWITCH = "Remote Control"
    private const val NAME_FIELD = "Device name"

    /** One row of the scanner. [name] is the part of [text] to look for on the computer. */
    public data class Step(
        public val text: String,
        public val name: String,
    ) {
        /** For TalkBack: an arrow is read as "rightwards arrow". */
        public val spoken: String
            get() = text.replace(" → ", ", ")
    }

    public fun welcome(language: AppLanguage): String = language.t(
        "On your computer: $FULL_PATH. Scan the code there.",
        "在电脑上打开 $FULL_PATH，扫描那里的二维码。",
    )

    public fun stepsTitle(language: AppLanguage): String =
        language.t("On your computer, in Antigravity", "在电脑上的 Antigravity 里")

    public fun steps(language: AppLanguage): List<Step> = listOf(
        Step(text = PATH, name = PATH.substringAfterLast("→ ")),
        Step(text = language.t("Turn on $SWITCH", "打开 $SWITCH"), name = SWITCH),
        Step(
            text = language.t("Scan the code next to $NAME_FIELD", "扫描 $NAME_FIELD 旁边的二维码"),
            name = NAME_FIELD,
        ),
    )

    /** Second line of "Paste link instead". */
    public fun linkHint(language: AppLanguage): String =
        language.t("From “copy link” next to the code", "点二维码旁边的 copy link 复制")

    /** Where the link is, for the page that only takes a link. */
    public fun pasteLink(language: AppLanguage): String = language.t(
        "Paste the link from $FULL_PATH, next to the QR code.",
        "粘贴 $FULL_PATH 里二维码旁边的链接。",
    )

    public fun endAccess(language: AppLanguage): String =
        language.t("Turn $SWITCH off there to end the access.", "在电脑上关闭 $SWITCH 即可停止访问。")

    public fun allowCamera(language: AppLanguage): String =
        language.t("Allow the camera in Settings", "在系统设置里允许使用相机")

    /** How high the camera's picture is. Large text takes its room from the picture first. */
    public fun pictureHeight(textScale: Float): Float {
        val room = (UeSpec.Scanner.PICTURE - UeSpec.Scanner.PICTURE_LEAST).toFloat()
        return UeSpec.Scanner.PICTURE - room * (textScale - 1f).coerceIn(0f, 1f)
    }
}

/**
 * What the scanner has read so far. Nothing is thrown away without a word: a code of ours is kept until there
 * is a network, anything else says why it was not taken.
 */
public data class PairingScan(
    /** One of ours. While it is kept the camera stops looking. */
    public val code: String? = null,
    public val notice: Notice? = null,
) {
    public enum class Notice {
        FOREIGN_CODE,
        NO_NETWORK,
        PICTURE_UNREADABLE,
        PICTURE_WITHOUT_CODE;

        public fun text(language: AppLanguage): String = when (this) {
            FOREIGN_CODE -> language.t("This isn’t an Antigravity code", "这不是 Antigravity 的二维码")
            NO_NETWORK -> language.t("No internet connection", "无网络连接")
            PICTURE_UNREADABLE -> UeWords.couldnt(language.t("read the picture", "读取图片"), language)
            PICTURE_WITHOUT_CODE -> language.t("No QR code in the picture", "图片里没有二维码")
        }
    }

    /** The code to connect with now. null: go on looking, or wait for the network. */
    public val codeToPair: String?
        get() = code.takeIf { notice == null }

    /** From the camera, a picture or a pasted link. */
    public fun reading(raw: String, isNetworkReachable: Boolean): PairingScan {
        val trimmed = raw.trim()
        return when {
            trimmed.isEmpty() -> this
            !isAntigravityCode(trimmed) -> PairingScan(notice = Notice.FOREIGN_CODE)
            !isNetworkReachable -> PairingScan(code = trimmed, notice = Notice.NO_NETWORK)
            else -> PairingScan(code = trimmed)
        }
    }

    /** From a picture with one or more codes in it: ours first. */
    public fun reading(codes: List<String>, isNetworkReachable: Boolean): PairingScan {
        val found = codes.filter { it.isNotBlank() }
        val pick = found.firstOrNull(::isAntigravityCode) ?: found.firstOrNull()
            ?: return PairingScan(notice = Notice.PICTURE_WITHOUT_CODE)
        return reading(pick, isNetworkReachable)
    }

    /** Retry, with the code that was kept. */
    public fun retrying(isNetworkReachable: Boolean): PairingScan =
        code?.let { reading(it, isNetworkReachable) } ?: this

    public companion object {
        public fun isAntigravityCode(raw: String): Boolean {
            val trimmed = raw.trim()
            return trimmed.isNotEmpty() &&
                (RemoteHostInstance.parseRemoteControlTarget(trimmed) != null ||
                    RemoteHostInstance.isDirectLanPairingUri(trimmed))
        }
    }
}
