import Foundation

/// What the app asks before something that can't be undone: a question that names the thing, one sentence on what is lost,
/// and the verb on the button. One wording for each act, wherever it is started. Kotlin has the same in `AlertWords.kt`.
public struct AlertWords: Sendable, Equatable {
    public let title: String
    public let message: String
    /// On the button that does it. The other one is `PocketIonWords.cancel`.
    public let action: String

    public init(title: String, message: String, action: String) {
        self.title = title
        self.message = message
        self.action = action
    }

    public static func deleteConversation(_ language: AppLanguage) -> AlertWords {
        AlertWords(
            title: language.t("Delete conversation?", "删除此对话？"),
            message: language.t("This conversation will be permanently deleted.", "此对话将被永久删除，无法恢复。"),
            action: PocketIonWords.delete(language)
        )
    }

    public static func deleteAutomation(name: String, language: AppLanguage) -> AlertWords {
        let it = name.trimmingCharacters(in: .whitespacesAndNewlines)
        return AlertWords(
            title: language.t("Delete automation?", "删除此自动化？"),
            message: language.t(
                "\(it.isEmpty ? "It" : "“\(it)”") won’t run again, the conversations it started stay.",
                "\(it.isEmpty ? "它" : "“\(it)”")将不再运行，它创建的对话会保留。"
            ),
            action: PocketIonWords.delete(language)
        )
    }

    /// - Parameter isPaired: it was added with its QR code, else it is in the account's Remote Control list.
    public static func removeComputer(name: String, isPaired: Bool, language: AppLanguage) -> AlertWords {
        let it = name.trimmingCharacters(in: .whitespacesAndNewlines)
        return AlertWords(
            title: it.isEmpty
                ? language.t("Remove this computer?", "移除这台电脑？")
                : language.t("Remove “\(it)”?", "移除「\(it)」？"),
            message: isPaired
                ? language.t(
                    "Its conversations go from this device too, and only its QR code brings it back.",
                    "它在这台设备上缓存的对话会一并移除，重新添加需要再次扫描它的二维码。"
                )
                : language.t(
                    "It leaves your account’s Remote Control list until you turn on Remote Control there again.",
                    "它会从账号的 Remote Control 列表中移除，在该电脑上重新打开 Remote Control 后会再次出现。"
                ),
            action: PocketIonWords.remove(language)
        )
    }

    /// - Parameter path: the file, with or without its folders. Only its name is shown.
    public static func revertFile(path: String, language: AppLanguage) -> AlertWords {
        let it = path.trimmingCharacters(in: .whitespacesAndNewlines).split(separator: "/").last.map(String.init) ?? ""
        return AlertWords(
            title: language.t("Revert file changes?", "还原文件更改？"),
            message: language.t(
                "Uncommitted changes in \(it.isEmpty ? "this file" : it) will be lost.",
                it.isEmpty ? "此文件中未提交的更改将会丢失。" : "\(it) 中未提交的更改将会丢失。"
            ),
            action: PocketIonWords.revert(language)
        )
    }

    /// - Parameter files: whose changes are lost too, with or without their folders. Empty: not known which. `nil`: none.
    ///   Android has a switch for them in its dialog, so its sentence leaves them out.
    public static func revertConversation(_ language: AppLanguage, files: [String]?) -> AlertWords {
        let lost = switch files.map({ $0.compactMap { $0.split(separator: "/").last.map(String.init) } }) {
        case nil: language.t("This message and everything after it", "此消息及之后的内容")
        case []?: language.t("This message, everything after it and the file changes made since", "此消息、之后的内容和文件更改")
        case let names? where names.count == 1:
            language.t(
                "This message, everything after it and the changes to \(names[0])",
                "此消息、之后的内容以及对 \(names[0]) 的更改"
            )
        case let names?:
            language.t(
                "This message, everything after it and the changes to \(names[0]) and \(names.count - 1) more",
                "此消息、之后的内容以及对 \(names[0]) 等 \(names.count) 个文件的更改"
            )
        }
        return AlertWords(
            title: language.t("Revert conversation to this message?", "回退对话到此消息？"),
            message: language.t(
                "\(lost) will be removed, and its text goes back to the composer.",
                "\(lost)将被移除，它的文字会回到输入框。"
            ),
            action: language.t("Revert", "回退")
        )
    }

    /// On the second button of `revertConversation`: the files stay as they are now.
    public static func revertConversationOnly(_ language: AppLanguage) -> String {
        language.t("Conversation only", "仅回退对话")
    }
}
