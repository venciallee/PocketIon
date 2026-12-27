package dev.antigravity.android.ui.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.BRAND_TILE_MARK_SHARE
import dev.antigravity.android.core.ui.components.PocketIonBrandMark
import dev.antigravity.android.core.ui.components.PocketIonInkButton
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.motion.withUnscaledMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.NewPageMiddle
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords

/**
 * Stands in the middle of the free room while there is a [middle], and scrolls when it doesn't fit. It goes at once
 * with the first message; where movement is reduced it fades out.
 */
@Composable
internal fun NewConversationLayer(
    middle: NewPageMiddle?,
    tag: String,
    isChecking: Boolean,
    onRetry: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    var last by remember { mutableStateOf(middle) }
    val fade = remember { Animatable(1f) }
    SideEffect { if (middle != null) last = middle }
    LaunchedEffect(middle == null) {
        if (middle != null) {
            fade.snapTo(1f)
        } else if (last != null) {
            if (style.reducedMotion) withUnscaledMotion { fade.animateTo(0f, tween(UeSpec.Motion.Base.FADE)) }
            last = null
        }
    }
    val shown = middle ?: last.takeIf { style.reducedMotion } ?: return
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = if (middle == null) fade.value else 1f }
            .then(if (middle == null) Modifier.clearAndSetSemantics { testTag = "$tag-leaving" } else Modifier)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = style.spacing.screenHorizontal, vertical = style.spacing.s16),
        contentAlignment = Alignment.Center,
    ) {
        NewConversationPage(shown, isChecking, onRetry, Modifier.testTag(tag))
    }
}

/**
 * The middle of a page nobody has written in yet: a tile, what to do, one line. It has no box and no button, except
 * Retry while nothing can be sent.
 */
@Composable
private fun NewConversationPage(
    middle: NewPageMiddle,
    isChecking: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val language = LocalAppLanguage.current
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        NewPageTile(middle)
        Text(
            text = middle.title(language),
            style = style.typography.titleLarge.copy(fontWeight = FontWeight.Medium),
            color = colors.inkReading,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(top = UeSpec.NewPage.UNDER_TILE.dp)
                .semantics { heading() }
                .testTag("new-page-title"),
        )
        middle.line(language)?.let { line ->
            Text(
                text = line,
                style = style.typography.bodyMedium,
                color = colors.inkSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(top = UeSpec.NewPage.UNDER_TITLE.dp)
                    .widthIn(max = UeSpec.NewPage.TEXT.dp)
                    .testTag("new-page-line"),
            )
        }
        if (middle.canRetry) {
            PocketIonInkButton(
                text = UeWords.retry(language),
                onClick = onRetry,
                isLoading = isChecking,
                modifier = Modifier
                    .padding(top = UeSpec.NewPage.ABOVE_BUTTON.dp)
                    .testTag("btn-draft-recheck-host"),
            )
        }
    }
}

/** Says nothing to TalkBack: the title under it does. */
@Composable
private fun NewPageTile(middle: NewPageMiddle) {
    val colors = LocalPocketIonStyle.current.colors
    val tile = UeSpec.NewPage.TILE.dp
    Box(
        modifier = Modifier
            .testTag("new-page-tile")
            .size(tile)
            .background(colors.androidIconBoxNeutral, RoundedCornerShape(UeSpec.NewPage.CORNER.dp)),
        contentAlignment = Alignment.Center,
    ) {
        when (middle) {
            NewPageMiddle.Conversation -> PocketIonBrandMark(
                size = tile * BRAND_TILE_MARK_SHARE,
                tint = colors.inkReading,
                ringStops = colors.brandRingStops,
            )
            NewPageMiddle.Automation -> TileGlyph(SolidGlyphs.Clock, colors.slotViolet)
            is NewPageMiddle.ComputerOffline -> TileGlyph(SolidGlyphs.Laptop, colors.inkSecondary)
            NewPageMiddle.NoInternet -> TileGlyph(Icons.Rounded.WifiOff, colors.inkSecondary)
        }
    }
}

@Composable
private fun TileGlyph(glyph: ImageVector, tint: Color) {
    Icon(imageVector = glyph, contentDescription = null, tint = tint, modifier = Modifier.size(UeSpec.NewPage.GLYPH.dp))
}
