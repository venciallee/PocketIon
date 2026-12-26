package dev.antigravity.android.ui.review

import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.EmbedSignInException
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.SheetListFailure
import kotlinx.coroutines.CancellationException

/** A file of a conversation as its computer gave it, or why it didn't. Swift twin: `AppStore.readFile`. */
internal data class ConversationFile(val resource: ResolvedEmbedResource?, val failure: SheetListFailure?)

/**
 * Reads [path]. What the phone has stored comes without a computer, too. That nothing came then says nothing,
 * so there is no failure when nobody was asked.
 */
internal suspend fun AntigravityCoreCoordinator.readConversationFile(path: String, cascadeId: String): ConversationFile {
    val asksComputer = isVerificationMode || connectionStore.activeClient() != null
    return try {
        val resource = resolveEmbedResource(uri = path, cascadeId = cascadeId)
        val failure = SheetListFailure(SheetListFailure.Kind.NO_ANSWER).takeIf { resource == null && asksComputer }
        ConversationFile(resource, failure)
    } catch (e: CancellationException) {
        throw e
    } catch (e: EmbedSignInException) {
        ConversationFile(null, SheetListFailure(SheetListFailure.Kind.SIGN_IN, e.message.orEmpty(), e.isHostRefusal))
    } catch (e: Exception) {
        connectionStore.recordDiagnosticEvent("ConversationFile.failed", e.message.orEmpty())
        ConversationFile(null, SheetListFailure(SheetListFailure.Kind.OTHER, e.message.orEmpty()).takeIf { asksComputer })
    }
}
