package dev.antigravity.shared.model

/**
 * What the app asks before something that can't be undone: a question that names the thing, one sentence on what is lost,
 * and the verb on the button. One wording for each act, wherever it is started. Swift has the same in `AlertWords.swift`.
 */
public data class AlertWords(
    public val title: String,
    public val message: String,
    /** On the button that does it. The other one is [UeWords.cancel]. */
    public val action: String,
) {
    public companion object {
        public fun deleteConversation(language: AppLanguage): AlertWords = AlertWords(
            title = language.t("Delete conversation?", "删除此对话？"),
            message = language.t("This conversation will be permanently deleted.", "此对话将被永久删除，无法恢复。"),
            action = UeWords.delete(language),
        )

        public fun deleteAutomation(name: String, language: AppLanguage): AlertWords {
            val it = name.trim()
            return AlertWords(
                title = language.t("Delete automation?", "删除此自动化？"),
                message = language.t(
                    "${if (it.isEmpty()) "It" else "“$it”"} won’t run again, the conversations it started stay.",
                    "${if (it.isEmpty()) "它" else "“$it”"}将不再运行，它创建的对话会保留。",
                ),
                action = UeWords.delete(language),
            )
        }

        /** @param isPaired it was added with its QR code, else it is in the account's Remote Control list. */
        public fun removeComputer(name: String, isPaired: Boolean, language: AppLanguage): AlertWords {
            val it = name.trim()
            return AlertWords(
                title = if (it.isEmpty()) {
                    language.t("Remove this computer?", "移除这台电脑？")
                } else {
                    language.t("Remove “$it”?", "移除「$it」？")
                },
                message = if (isPaired) {
                    language.t(
                        "Its conversations go from this device too, and only its QR code brings it back.",
                        "它在这台设备上缓存的对话会一并移除，重新添加需要再次扫描它的二维码。",
                    )
                } else {
                    language.t(
                        "It leaves your account’s Remote Control list until you turn on Remote Control there again.",
                        "它会从账号的 Remote Control 列表中移除，在该电脑上重新打开 Remote Control 后会再次出现。",
                    )
                },
                action = UeWords.remove(language),
            )
        }

        /** @param path the file, with or without its folders. Only its name is shown. */
        public fun revertFile(path: String, language: AppLanguage): AlertWords {
            val it = path.trim().trimEnd('/').substringAfterLast('/')
            return AlertWords(
                title = language.t("Revert file changes?", "还原文件更改？"),
                message = language.t(
                    "Uncommitted changes in ${it.ifEmpty { "this file" }} will be lost.",
                    if (it.isEmpty()) "此文件中未提交的更改将会丢失。" else "$it 中未提交的更改将会丢失。",
                ),
                action = UeWords.revert(language),
            )
        }

        public fun revertConversation(language: AppLanguage): AlertWords = AlertWords(
            title = language.t("Revert conversation to this message?", "回退对话到此消息？"),
            message = language.t(
                "This message and everything after it will be removed, and its text goes back to the composer.",
                "此消息及之后的内容将被移除，它的文字会回到输入框。",
            ),
            action = language.t("Revert", "回退"),
        )
    }
}
