package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.PermissionInteractionSpec
import dev.antigravity.shared.model.PersistSuggestionType
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RequestedInteraction.MemberKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which requests can be allowed for longer than once. `InteractionBuilder.supportsWireScope` in Swift says the same. */
class InteractionScopeTest {

    private fun permission(type: PersistSuggestionType) = RequestedInteraction(
        kind = MemberKind.PERMISSION,
        permission = PermissionInteractionSpec(
            action = "mcp",
            target = "mobile-use_mobile-use/mobile_screenshot",
            suggestedPersistPattern = "mcp(mobile-use_mobile-use/mobile_screenshot)",
            persistSuggestionType = type,
        ),
    )

    @Test
    fun onlyFourKindsOfRequestCanBeAllowedForLonger() {
        val lasting = setOf(MemberKind.PERMISSION, MemberKind.FILE_PERMISSION, MemberKind.EXECUTE_URL, MemberKind.DOWNLOAD_URL)
        MemberKind.entries.forEach { kind ->
            assertEquals(kind in lasting, InteractionBuilder.supportsWireScope(RequestedInteraction(kind = kind)), kind.name)
        }
    }

    @Test
    fun aPermissionTheComputerWillNotRememberIsAskedForEveryTime() {
        assertTrue(InteractionBuilder.supportsWireScope(permission(PersistSuggestionType.SUGGESTED)))
        assertFalse(InteractionBuilder.supportsWireScope(permission(PersistSuggestionType.BLOCKED)))
    }
}
