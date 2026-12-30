package dev.antigravity.shared.model

/**
 * What the app says about one computer: with its own name when it has one, else as [UeWords.theComputer].
 *
 * Swift twin: `PocketIonComputerWords`.
 */
public object ComputerWords {
    /** Where the name goes in a sentence given to [fill]. */
    public const val PLACE: String = "{name}"

    /** Words the app itself put where a name was missing. They are no names. */
    private val standIns = setOf(
        "antigravity desktop", "desktop", "desktop host", "local", "host", "pc", "桌面端", "桌面设备", "主机", "本地",
    )
    private val cloudNames = setOf("cloud", "antigravity cloud", "云端")

    /** The computer's own name, or `null` when it isn't known. */
    public fun name(raw: String?): String? =
        DeviceGroupingHelper.cleanDeviceLabel(raw, fallback = "").takeUnless { it.isEmpty() || it.lowercase() in standIns }

    /** Alone, as a title or in a list: the name, Cloud, or "This computer". */
    public fun label(raw: String?, language: AppLanguage): String {
        val name = name(raw) ?: return UeWords.thisComputer(language)
        return if (isCloud(raw)) UeWords.cloud(language) else name
    }

    /** Whether a name stands for the cloud, where no computer can be asked and the Google sign-in decides. */
    public fun isCloud(raw: String?): Boolean = name(raw)?.lowercase() in cloudNames

    /**
     * Puts the computer into a [sentence] that says `{name}`. Without a name it says [UeWords.theComputer], with its
     * capital only at the start of a sentence. In Chinese the space beside `{name}` goes when both sides are Chinese.
     */
    public fun fill(sentence: String, raw: String?, language: AppLanguage): String {
        val known = name(raw)?.let { label(it, language) }
        val parts = sentence.split(PLACE)
        return parts.drop(1).fold(parts.first()) { before, after ->
            val startsSentence = before.isBlank() || before.trimEnd().last() in ".!?"
            val name = known ?: UeWords.theComputer(language).let { if (startsSentence) it else it.replaceFirstChar(Char::lowercase) }
            val left = if (language.isChinese && name.first().isHan() && before.trimEnd().lastOrNull()?.isHan() == true) before.trimEnd() else before
            val right = if (language.isChinese && name.last().isHan() && after.trimStart().firstOrNull()?.isHan() == true) after.trimStart() else after
            left + name + right
        }
    }

    /** [fill] for several [computers]. */
    public fun fillAll(sentence: String, computers: List<String>, language: AppLanguage): String =
        fill(sentence, joined(computers, language), language)

    /** Several [computers] as one name: "another computer" stands for the ones without, unless none has one. */
    public fun joined(computers: List<String>, language: AppLanguage): String {
        val known = computers.filter { name(it) != null }.map { label(it, language) }
        val others = if (known.isEmpty() || known.size == computers.size) {
            emptyList()
        } else {
            listOf(language.t("another computer", "另一台电脑"))
        }
        return (known + others).joinToString(language.t(", ", "、"))
    }

    public fun connectingTo(raw: String?, language: AppLanguage): String =
        fill(UeWords.connectingTo(PLACE, language), raw, language)

    public fun isOffline(raw: String?, language: AppLanguage): String = fill(UeWords.isOffline(PLACE, language), raw, language)

    public fun didntAnswer(raw: String?, language: AppLanguage): String = fill(UeWords.didntAnswer(PLACE, language), raw, language)

    public fun answeredWithError(raw: String?, language: AppLanguage): String =
        fill(UeWords.answeredWithError(PLACE, language), raw, language)

    public fun signInAgain(raw: String?, language: AppLanguage): String = fill(UeWords.signInAgain(PLACE, language), raw, language)

    public fun refusedAccess(raw: String?, language: AppLanguage): String = fill(UeWords.refusedAccess(PLACE, language), raw, language)

    public fun addInAntigravity(raw: String?, language: AppLanguage): String =
        fill(UeWords.addInAntigravity(PLACE, language), raw, language)

    private fun Char.isHan(): Boolean = this in '\u4E00'..'\u9FFF'
}

/**
 * Why there is no list of plugins to show. A computer that is known is named in the title, so the message says "it".
 *
 * Swift twin: `PocketIonPluginWords`.
 */
public object PluginWords {
    public fun disconnectedTitle(hostName: String?, language: AppLanguage): String = when {
        hostName.isNullOrBlank() -> language.t("Not connected", "未连接")
        ComputerWords.label(hostName, language) == UeWords.cloud(language) ->
            language.t("Plugins live on your computers", "插件在你的电脑上")
        else -> ComputerWords.isOffline(hostName, language)
    }

    public fun notPaired(language: AppLanguage): String =
        language.t("Connect a computer to see its plugins.", "连接电脑后即可查看它的插件。")

    public fun noInternet(language: AppLanguage): String =
        UeWords.noInternet(language) + language.t(". Reconnect to see your plugins.", "，联网后即可查看插件。")

    public fun signInExpired(language: AppLanguage): String = UeWords.googleSignInExpired(language)

    public fun computerOffline(language: AppLanguage): String =
        language.t("Connect it to see its plugins.", "连接后即可查看它的插件。")

    public fun noComputerOnline(language: AppLanguage): String =
        language.t("None of your computers is online. Connect one to see its plugins.", "没有在线的电脑，连接后即可查看插件。")

    public fun cloudProject(language: AppLanguage): String = language.t(
        "This project runs in Cloud. Manage plugins in Antigravity on your computer.",
        "这个项目在云端运行，请在你电脑上的 Antigravity 中管理插件。",
    )

    public fun cloudRequiresSignIn(language: AppLanguage): String = language.t(
        "Sign in to Google to see Cloud plugins.",
        "登录 Google 账号后即可查看云端插件。",
    )

    public fun unsupportedTitle(hostName: String?, language: AppLanguage): String = ComputerWords.fill(
        language.t("{name} can’t list its plugins yet", "{name} 暂时无法列出插件"),
        hostName,
        language,
    )

    public fun unsupported(language: AppLanguage): String =
        language.t("Update Antigravity on that computer, then retry.", "请更新这台电脑上的 Antigravity，然后重试。")
}
