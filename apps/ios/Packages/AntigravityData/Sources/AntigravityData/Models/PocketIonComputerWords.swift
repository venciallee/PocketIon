import Foundation

/// What the app says about one computer: with its own name when it has one, else as `PocketIonWords.theComputer`.
///
/// Kotlin twin: `ComputerWords`.
public enum PocketIonComputerWords: Sendable {
    /// Where the name goes in a sentence given to `fill`.
    public static let place = "{name}"

    /// Words the app itself put where a name was missing. They are no names.
    private static let standIns: Set<String> = [
        "antigravity desktop", "desktop", "desktop host", "local", "host", "pc", "桌面端", "桌面设备", "主机", "本地",
    ]
    private static let cloudNames: Set<String> = ["cloud", "antigravity cloud", "云端"]

    /// The computer's own name, or `nil` when it isn't known.
    public static func name(_ raw: String?) -> String? {
        let cleaned = DeviceGroupingHelper.cleanDeviceLabel(raw, fallback: "")
        return cleaned.isEmpty || standIns.contains(cleaned.lowercased()) ? nil : cleaned
    }

    /// Alone, as a title or in a list: the name, Cloud, or "This computer".
    public static func label(_ raw: String?, _ language: AppLanguage) -> String {
        guard let name = name(raw) else { return PocketIonWords.thisComputer(language) }
        return isCloud(raw) ? PocketIonWords.cloud(language) : name
    }

    /// Whether a name stands for the cloud, where no computer can be asked and the Google sign-in decides.
    public static func isCloud(_ raw: String?) -> Bool {
        name(raw).map { cloudNames.contains($0.lowercased()) } ?? false
    }

    /// Puts the computer into a sentence that says `{name}`. Without a name it says `PocketIonWords.theComputer`, with
    /// its capital only at the start of a sentence. In Chinese the space beside `{name}` goes when both sides are Chinese.
    public static func fill(_ sentence: String, _ raw: String?, _ language: AppLanguage) -> String {
        let known = name(raw).map { label($0, language) }
        let parts = sentence.components(separatedBy: place)
        return parts.dropFirst().reduce(parts[0]) { before, after in
            let name = known ?? unnamed(after: before, language)
            guard language.isChinese else { return before + name + after }
            let left = isHan(name.first) && isHan(before.last { !$0.isWhitespace }) ? trimmedEnd(before) : before
            let right = isHan(name.last) && isHan(after.first { !$0.isWhitespace })
                ? String(after.drop { $0.isWhitespace })
                : after
            return left + name + right
        }
    }

    public static func connectingTo(_ raw: String?, _ language: AppLanguage) -> String {
        fill(PocketIonWords.connectingTo(place, language), raw, language)
    }

    public static func isOffline(_ raw: String?, _ language: AppLanguage) -> String {
        fill(PocketIonWords.isOffline(place, language), raw, language)
    }

    public static func didntAnswer(_ raw: String?, _ language: AppLanguage) -> String {
        fill(PocketIonWords.didntAnswer(place, language), raw, language)
    }

    public static func answeredWithError(_ raw: String?, _ language: AppLanguage) -> String {
        fill(PocketIonWords.answeredWithError(place, language), raw, language)
    }

    public static func signInAgain(_ raw: String?, _ language: AppLanguage) -> String {
        fill(PocketIonWords.signInAgain(place, language), raw, language)
    }

    public static func refusedAccess(_ raw: String?, _ language: AppLanguage) -> String {
        fill(PocketIonWords.refusedAccess(place, language), raw, language)
    }

    public static func addInAntigravity(_ raw: String?, _ language: AppLanguage) -> String {
        fill(PocketIonWords.addInAntigravity(place, language), raw, language)
    }

    private static func unnamed(after before: String, _ language: AppLanguage) -> String {
        let words = PocketIonWords.theComputer(language)
        guard let last = before.last(where: { !$0.isWhitespace }), !".!?".contains(last) else { return words }
        return words.prefix(1).lowercased() + words.dropFirst()
    }

    private static func trimmedEnd(_ text: String) -> String {
        guard let last = text.lastIndex(where: { !$0.isWhitespace }) else { return "" }
        return String(text[...last])
    }

    private static func isHan(_ character: Character?) -> Bool {
        guard let scalar = character?.unicodeScalars.first else { return false }
        return ("\u{4E00}"..."\u{9FFF}").contains(scalar)
    }
}

/// Why there is no list of plugins to show. A computer that is known is named in the title, so the message says "it".
///
/// Kotlin twin: `PluginWords`.
public enum PocketIonPluginWords: Sendable {
    public static func disconnectedTitle(_ hostName: String?, _ language: AppLanguage) -> String {
        let raw = hostName?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if raw.isEmpty { return PocketIonWords.notConnected(language) }
        if PocketIonComputerWords.label(raw, language) == PocketIonWords.cloud(language) {
            return language.t("Plugins live on your computers", "插件在你的电脑上")
        }
        return PocketIonComputerWords.isOffline(raw, language)
    }

    public static func notPaired(_ language: AppLanguage) -> String {
        language.t("Connect a computer to see its plugins.", "连接电脑后即可查看它的插件。")
    }

    public static func noInternet(_ language: AppLanguage) -> String {
        PocketIonWords.noInternet(language) + language.t(". Reconnect to see your plugins.", "，联网后即可查看插件。")
    }

    public static func signInExpired(_ language: AppLanguage) -> String {
        PocketIonWords.googleSignInExpired(language)
    }

    public static func computerOffline(_ language: AppLanguage) -> String {
        language.t("Connect it to see its plugins.", "连接后即可查看它的插件。")
    }

    public static func noComputerOnline(_ language: AppLanguage) -> String {
        language.t("None of your computers is online. Connect one to see its plugins.", "没有在线的电脑，连接后即可查看插件。")
    }

    public static func cloudProject(_ language: AppLanguage) -> String {
        language.t(
            "This project runs in Cloud. Manage plugins in Antigravity on your computer.",
            "这个项目在云端运行，请在你电脑上的 Antigravity 中管理插件。"
        )
    }

    public static func cloudRequiresSignIn(_ language: AppLanguage) -> String {
        language.t(
            "Sign in to Google to see Cloud plugins.",
            "登录 Google 账号后即可查看云端插件。"
        )
    }

    public static func unsupportedTitle(_ hostName: String?, _ language: AppLanguage) -> String {
        PocketIonComputerWords.fill(
            language.t("{name} can’t list its plugins yet", "{name} 暂时无法列出插件"),
            hostName,
            language
        )
    }

    public static func unsupported(_ language: AppLanguage) -> String {
        language.t("Update Antigravity on that computer, then retry.", "请更新这台电脑上的 Antigravity，然后重试。")
    }
}
