import Foundation

/// What stands over the whole output of a command (`v2-ios-command-detail`): what the step says of itself, and how it
/// ended.
///
/// Kotlin twin: `ApprovalCommandDetailPreview` in the Android app.
public enum CommandOutputWords: Sendable {
    /// Without a sentence of its own, the first line of the command.
    public static func title(sentence: String, commandLine: String, language: AppLanguage) -> String {
        let firstLine = commandLine.split(whereSeparator: \.isNewline).lazy
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .first { !$0.isEmpty }
        let said = sentence.trimmingCharacters(in: .whitespacesAndNewlines)
        return said.isEmpty ? firstLine ?? language.t("Command", "命令") : said
    }

    /// `nil` when neither the time nor the exit code is known. While it runs there is no clock: the sheet shows the
    /// command as it was when it opened, so one would stand still.
    public static func howItEnded(
        exitCode: Int?,
        durationMs: Int?,
        isRunning: Bool,
        language: AppLanguage
    ) -> String? {
        if isRunning { return language.t("Running…", "运行中…") }
        let failed = exitCode.flatMap { $0 == 0 ? nil : $0 }
        switch (PocketIonTime.tookOrNil(milliseconds: durationMs, language), failed) {
        case (let took?, let code?): return language.t("Finished in \(took) · exit \(code)", "用时 \(took) · 退出码 \(code)")
        case (let took?, nil): return language.t("Finished in \(took)", "用时 \(took)")
        case (nil, let code?): return language.t("Failed · exit \(code)", "失败 · 退出码 \(code)")
        case (nil, nil): return nil
        }
    }
}
