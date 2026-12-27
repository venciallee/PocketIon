package dev.antigravity.android.ui.home

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.BranchSheet
import dev.antigravity.shared.model.RepoBranchInfo
import dev.antigravity.shared.model.UeWords

/**
 * One branch. Its name is never cut at the usual text size: it takes two lines, and the time goes under it if it has to.
 *
 * @param canBeChosen a branch that another worktree has checked out can only be the start of a new worktree.
 */
@Composable
internal fun BranchRow(
    branch: RepoBranchInfo,
    query: String,
    isChosen: Boolean,
    canBeChosen: Boolean,
    time: String?,
    spokenTime: String?,
    onClick: () -> Unit,
) {
    val colors = LocalPocketIonStyle.current.colors
    val haptics = rememberAntigravityHaptics()
    val ink = if (canBeChosen) colors.inkReading else colors.inkMuted
    val quiet = if (canBeChosen) colors.inkSecondary else colors.inkMuted
    val name = remember(branch.name, query, ink, quiet) { drawnBranchName(branch.name, query, ink, quiet) }
    val elsewhere = UeWords.inAnotherWorktree(LocalAppLanguage.current)
    PickRow(
        title = branch.name,
        titleParts = name,
        titleLines = 2,
        subtitle = if (branch.isCheckedOutInAnotherWorktree) {
            listOfNotNull(elsewhere, branch.displayWorktreePath).joinToString(" · ")
        } else {
            null
        },
        isChosen = isChosen,
        enabled = canBeChosen,
        value = time.takeUnless { isChosen },
        spokenValue = spokenTime,
        onClick = {
            if (!isChosen) haptics.changed()
            onClick()
        },
        modifier = Modifier.testTag("home-branch-option-${branch.name}"),
    )
}

private fun drawnBranchName(name: String, query: String, ink: Color, quiet: Color): AnnotatedString = buildAnnotatedString {
    val parts = BranchSheet.nameParts(name, query)
    parts.forEachIndexed { index, part ->
        val style = when (part.look) {
            BranchSheet.NamePart.Look.INK -> SpanStyle(color = ink)
            BranchSheet.NamePart.Look.QUIET -> SpanStyle(color = quiet)
            BranchSheet.NamePart.Look.MATCH -> SpanStyle(color = ink, fontWeight = FontWeight.SemiBold)
        }
        // A line may also end where one piece does.
        val next = parts.getOrNull(index + 1)?.text?.take(1).orEmpty()
        withStyle(style) { append(BranchSheet.breakable(part.text + next).removeSuffix(next)) }
    }
}

/** The whole box is the switch, for a finger and for a screen reader. */
@Composable
internal fun NewWorktreeSwitch(isOn: Boolean, onChange: (Boolean) -> Unit) {
    val lang = LocalAppLanguage.current
    val haptics = rememberAntigravityHaptics()
    val touches = remember { MutableInteractionSource() }
    Box(modifier = Modifier.testTag("home-branch-new-worktree-row")) {
        PocketIonListRow(
            title = UeWords.newWorktree(lang),
            subtitle = UeWords.keepsCheckout(lang),
            segmentPosition = PocketIonSegmentedPosition.SINGLE,
            modifier = Modifier
                .testTag("home-branch-new-worktree-toggle")
                .toggleable(
                    value = isOn,
                    interactionSource = touches,
                    indication = null,
                    role = Role.Switch,
                    onValueChange = { turnsOn ->
                        haptics.changed(turnsOn)
                        onChange(turnsOn)
                    },
                ),
            trailingContent = { PocketIonSwitch(checked = isOn, onCheckedChange = null) },
        )
    }
}
