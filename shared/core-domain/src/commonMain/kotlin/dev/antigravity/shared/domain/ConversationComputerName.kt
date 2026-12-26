package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CloudRelaySignInWords
import dev.antigravity.shared.model.UeWords

/**
 * What a sentence calls the computer of a conversation: by the name it has now, not the one it had when the conversation
 * began. The one in the cloud is called Cloud. Empty when there is no name: the sentence then does without.
 * Swift twin: `openConversationComputerName`.
 */
public fun ConnectionState.conversationComputerName(
    isInCloud: Boolean,
    originInstanceUuid: String?,
    originHostName: String?,
    language: AppLanguage,
): String {
    if (isInCloud) return UeWords.cloud(language)
    val origin = originInstanceUuid?.trim().orEmpty()
    return origin.takeIf { it.isNotEmpty() }?.let(::nameOf)
        ?: CloudRelaySignInWords.computerName(originHostName?.removePrefix("Offline · ")?.removePrefix("Connecting · "))
        // The conversation of another computer never gets the name of the open one.
        ?: CloudRelaySignInWords.computerName(activeHost?.hostname?.takeIf { origin.isEmpty() })
        ?: ""
}
