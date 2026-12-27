package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.InteractionDecision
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

    /** An answer for longer would allow every path, and nothing on the page would say so. */
    @Test
    fun aPermissionThatNamesNeitherTargetNorPatternIsForOnceOnly() {
        listOf("*", "").forEach { target ->
            val unnamed = RequestedInteraction(
                kind = MemberKind.PERMISSION,
                permission = PermissionInteractionSpec(action = "write_file", target = target),
            )
            assertFalse(InteractionBuilder.supportsWireScope(unnamed))
            val step = CascadeStep("c", 1, CortexStepType.RUN_COMMAND, CortexStepStatus.WAITING, requestedInteraction = unnamed)
            val answer = InteractionBuilder.buildPayload(step, InteractionDecision.AlwaysAllow)
            assertEquals(emptyList(), answer?.permission?.grantPatterns)
        }
    }

    @Test
    fun whetherAPageOpensComesFromTheRequestAndNotFromItsWords() {
        fun permission(action: String, target: String) =
            RequestedInteraction(MemberKind.PERMISSION, PermissionInteractionSpec(action = action, target = target))
        assertTrue(RequestedInteraction(MemberKind.EXECUTE_URL).opensPage)
        assertTrue(permission("read_url", "example.com").opensPage)
        assertFalse(permission("write_file", "home-page.html").opensPage)
    }

    @Test
    fun aPermissionTheComputerWillNotRememberIsAskedForEveryTime() {
        assertTrue(InteractionBuilder.supportsWireScope(permission(PersistSuggestionType.SUGGESTED)))
        assertFalse(InteractionBuilder.supportsWireScope(permission(PersistSuggestionType.BLOCKED)))
    }
}
