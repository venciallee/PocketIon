package dev.antigravity.android

import dev.antigravity.android.ui.chat.ComposerModelPillParts
import dev.antigravity.android.ui.chat.formatComposerModelChipAccessibilityLabel
import dev.antigravity.android.ui.chat.formatComposerModelPillParts
import dev.antigravity.android.ui.chat.isComposerExpandedState
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.ThinkingEffortLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposerTwoStateAndModelChipTest {

    @Test
    fun twoStateComposerExpansionPredicateMatchesSpec() {
        assertFalse(
            isComposerExpandedState(
                isInputFocused = false,
                draftText = "",
                hasAttachments = false,
                workflowCommand = null,
            ),
        )
        assertFalse(
            isComposerExpandedState(
                isInputFocused = false,
                draftText = "   \n ",
                hasAttachments = false,
                workflowCommand = "",
            ),
        )
        assertTrue(
            isComposerExpandedState(
                isInputFocused = true,
                draftText = "",
                hasAttachments = false,
                workflowCommand = null,
            ),
        )
        assertTrue(
            isComposerExpandedState(
                isInputFocused = false,
                draftText = "Use 1000/s on staging",
                hasAttachments = false,
                workflowCommand = null,
            ),
        )
        assertTrue(
            isComposerExpandedState(
                isInputFocused = false,
                draftText = "",
                hasAttachments = true,
                workflowCommand = null,
            ),
        )
        assertTrue(
            isComposerExpandedState(
                isInputFocused = false,
                draftText = "",
                hasAttachments = false,
                workflowCommand = "/browser",
            ),
        )
    }

    @Test
    fun modelChipPartsAndAccessibilityLabelFormatCorrectly() {
        val neon = CascadeModelConfig(
            modelId = "MODEL_GOOGLE_GEMINI_4_NEON",
            displayName = "Gemini 4 Neon",
            subtitle = "Flagship reasoning",
            thinkingEffort = ThinkingEffortLevel.HIGH,
            supportedEfforts = listOf(
                ThinkingEffortLevel.LOW,
                ThinkingEffortLevel.MEDIUM,
                ThinkingEffortLevel.HIGH,
                ThinkingEffortLevel.EXTRA,
            ),
        )
        val parts = formatComposerModelPillParts(neon, ThinkingEffortLevel.HIGH)
        assertEquals(ComposerModelPillParts(name = "Gemini 4 Neon", effort = "High"), parts)
        assertEquals(
            "Model: Gemini 4 Neon, thinking High. Change model",
            formatComposerModelChipAccessibilityLabel(parts, AppLanguage.ENGLISH),
        )
        assertEquals(
            "模型：Gemini 4 Neon，思考强度 High。切换模型",
            formatComposerModelChipAccessibilityLabel(parts, AppLanguage.ZH_HANS),
        )

        val carbon = CascadeModelConfig(
            modelId = "MODEL_GOOGLE_GEMINI_4_CARBON",
            displayName = "Gemini 4 Carbon",
            subtitle = "Fast coding",
            supportedEfforts = emptyList(),
        )
        val carbonParts = formatComposerModelPillParts(carbon, null)
        assertEquals("Gemini 4 Carbon", carbonParts.name)
        assertNull(carbonParts.effort)
        assertEquals(
            "Model: Gemini 4 Carbon. Change model",
            formatComposerModelChipAccessibilityLabel(carbonParts, AppLanguage.ENGLISH),
        )
    }
}
