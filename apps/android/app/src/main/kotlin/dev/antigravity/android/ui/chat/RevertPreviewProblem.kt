package dev.antigravity.android.ui.chat

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.StoredErrorWords
import dev.antigravity.shared.model.UeWords

/**
 * What the revert dialog says when nobody could tell which files change. `null` when that is known. An empty list of
 * files means "nothing changes" only then.
 */
internal fun revertPreviewProblem(note: String?, computer: String?, language: AppLanguage, isCloudRelay: Boolean): String? {
    if (note.isNullOrBlank()) return null
    val why = StoredErrorWords.why(note.takeUnless { it.startsWith("Preview unavailable") }, computer, language, isCloudRelay)
    return listOfNotNull(UeWords.couldnt(language.t("check the files", "检查文件"), language), why).joinToString(" · ")
}
