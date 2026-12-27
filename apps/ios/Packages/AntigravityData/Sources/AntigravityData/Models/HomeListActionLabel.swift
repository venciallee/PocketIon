import Foundation

/// The words on Home's two list buttons (`Approve all`, `Mark all read`) in every state.
///
/// The label is true: it says "all" only when every conversation of the list can be approved, and
/// how many when some of them need an answer instead. Kept in step with the Kotlin copy
/// (`shared/core-model` `HomeListActionLabel`).
public enum HomeListActionLabel {
    /// `approvable` of the `total` conversations that wait can be approved with one tap.
    public static func approve(
        approvable: Int,
        total: Int,
        language: AppLanguage = .english
    ) -> String {
        if total == 1 { return language.t("Approve", "批准") }
        if approvable == total { return PocketIonWords.approveAll(language) }
        return language.t("Approve \(approvable)", "批准 \(approvable) 项")
    }

    /// While the approvals go through: `done` of `total` have an answer.
    public static func busy(done: Int, of total: Int, language: AppLanguage = .english) -> String {
        language.t("\(done) of \(total)", "\(done) / \(total)")
    }

    /// All of them went through.
    public static func through(language: AppLanguage = .english) -> String {
        language.t("Approved", "已批准")
    }

    public static func markAllRead(language: AppLanguage = .english) -> String {
        language.t("Mark all read", "全部标为已读")
    }

    /// After Mark all read, while the dots go out.
    public static func read(language: AppLanguage = .english) -> String {
        language.t("Read", "已读")
    }
}
