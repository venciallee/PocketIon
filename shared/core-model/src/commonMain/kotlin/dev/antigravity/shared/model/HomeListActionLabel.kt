package dev.antigravity.shared.model

/**
 * The words on Home's two list buttons (`Approve all`, `Mark all read`) in every state.
 *
 * The label is true: it says "all" only when every conversation of the list can be approved, and
 * how many when some of them need an answer instead. Kept in step with the Swift copy.
 */
public object HomeListActionLabel {
    /** [approvable] of the [total] conversations that wait can be approved with one tap. */
    public fun approve(
        approvable: Int,
        total: Int,
        language: AppLanguage = AppLanguage.ENGLISH,
    ): String = when {
        total == 1 -> language.t("Approve", "批准")
        approvable == total -> language.t("Approve all", "全部批准")
        else -> language.t("Approve $approvable", "批准 $approvable 项")
    }

    /** While the approvals go through: [done] of [of] have an answer. */
    public fun busy(
        done: Int,
        of: Int,
        language: AppLanguage = AppLanguage.ENGLISH,
    ): String = language.t("$done of $of", "$done / $of")

    /** All of them went through. */
    public fun through(language: AppLanguage = AppLanguage.ENGLISH): String =
        language.t("Approved", "已批准")

    public fun markAllRead(language: AppLanguage = AppLanguage.ENGLISH): String =
        language.t("Mark all read", "全部标为已读")

    /** After Mark all read, while the dots go out. */
    public fun read(language: AppLanguage = AppLanguage.ENGLISH): String =
        language.t("Read", "已读")
}
