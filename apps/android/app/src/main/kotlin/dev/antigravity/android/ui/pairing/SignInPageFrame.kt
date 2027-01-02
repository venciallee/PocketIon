package dev.antigravity.android.ui.pairing

import android.os.SystemClock
import android.view.inputmethod.InputMethodManager
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SwitchAccount
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.BRAND_MARK_RING_SHARE
import dev.antigravity.android.core.ui.components.PocketIonBrandMark
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonDropdownMenu
import dev.antigravity.android.core.ui.components.PocketIonMenuItem
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.components.TurningBrandRing
import dev.antigravity.android.core.ui.components.UsualRingUnderStillMark
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.motion.withUnscaledMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.core.ui.theme.wholeLines
import dev.antigravity.shared.model.CloudRelaySignInPage
import dev.antigravity.shared.model.CloudRelaySignInPage.Stage
import dev.antigravity.shared.model.CloudRelaySignInWords
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

/** What the sign-in page can be asked to do. */
@Immutable
internal data class SignInPageActions(
    val close: () -> Unit = {},
    val reload: () -> Unit = {},
    val useAnotherAccount: () -> Unit = {},
    val goOn: () -> Unit = {},
    val retry: () -> Unit = {},
)

/**
 * The stage of [page]. It is read again when it changes without an event, so one timer runs at most.
 * [clock] counts milliseconds and never goes back.
 */
@Composable
internal fun rememberSignInStage(page: CloudRelaySignInPage, clock: () -> Long = SystemClock::elapsedRealtime): Stage {
    var now by remember(page) { mutableLongStateOf(clock()) }
    LaunchedEffect(page) {
        while (true) {
            val wait = (page.nextChangeAtMs(clock()) ?: break) - clock()
            if (wait > 0) delay(wait)
            now = clock()
        }
    }
    return page.stage(now)
}

/**
 * The sign-in page around Google's own: the bar with the page's address, the line that shows how far it has loaded, and
 * the cover over [web] whenever there is nothing to do on it. [web] is always there and at its full size, also under the
 * cover. There is no web view in here, so tests and pictures put something drawn in its place.
 */
@Composable
internal fun SignInPageFrame(
    stage: Stage,
    address: String,
    /** The share of the page that has loaded, 0 to 1. */
    progress: Float,
    isLoading: Boolean,
    /** The computer's name as the app has it, also when that is only a placeholder. */
    computer: String?,
    failureCode: String?,
    actions: SignInPageActions,
    modifier: Modifier = Modifier,
    web: @Composable () -> Unit,
) {
    val colors = LocalPocketIonStyle.current.colors
    val hasCover = stage.hasCover
    val coverAlpha = remember { Animatable(if (hasCover) 1f else 0f) }
    val isCoverThere by remember { derivedStateOf { coverAlpha.value > 0f } }
    // While the cover fades out it still shows what it said last.
    val lastCover = remember { arrayOf(stage) }
    if (hasCover) lastCover[0] = stage

    val view = LocalView.current
    val focus = LocalFocusManager.current
    LaunchedEffect(hasCover) {
        if (hasCover) {
            // Not Compose's own controller: it does nothing while a field on the web page has the keyboard.
            view.context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(view.windowToken, 0)
            focus.clearFocus()
        }
        withUnscaledMotion { coverAlpha.animateTo(if (hasCover) 1f else 0f, CoverFade) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian)
            // Held sideways, the camera and the three buttons are at the sides.
            .windowInsetsPadding(
                WindowInsets.navigationBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal),
            )
            .testTag("cloud-relay-signin-screen"),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.canvasObsidian),
        ) {
            SignInBar(address = address, actions = actions)
            HorizontalDivider(color = colors.subtleDivider, modifier = Modifier.align(Alignment.BottomCenter))
            if (isLoading && stage != Stage.UNREACHABLE) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .height(UeSpec.SignIn.LINE.dp)
                        .background(colors.slotIonBlue)
                        .testTag("signin-progress"),
                )
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(colors.canvasObsidian)
                // The larger of the two: with the keyboard open, the room for three buttons is part of it.
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.tappableElement).only(WindowInsetsSides.Bottom)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (hasCover) SilentForTalkBack else Modifier),
            ) { web() }
            if (hasCover || isCoverThere) {
                SignInCover(
                    stage = lastCover[0],
                    computer = computer,
                    failureCode = failureCode,
                    onContinue = actions.goOn,
                    onRetry = actions.retry,
                    modifier = Modifier.graphicsLayer { alpha = coverAlpha.value },
                )
            }
        }
    }
}

@Composable
private fun SignInBar(address: String, actions: SignInPageActions) {
    val style = LocalPocketIonStyle.current
    val lang = LocalAppLanguage.current
    var isMenuOpen by remember { mutableStateOf(false) }
    PocketIonTopAppBar(
        title = CloudRelaySignInWords.title(lang),
        navigationIcon = {
            PocketIonTopBarIconButton(
                icon = Icons.Rounded.Close,
                contentDescription = UeWords.close(LocalAppLanguage.current),
                onClick = actions.close,
                iconSize = style.iconSizes.androidBar,
                modifier = Modifier.testTag("btn-relay-signin-cancel"),
            )
        },
        subtitleContent = { SignInAddress(address) },
        actions = {
            Box {
                PocketIonTopBarIconButton(
                    icon = Icons.Rounded.MoreVert,
                    contentDescription = UeWords.moreOptions(LocalAppLanguage.current),
                    onClick = { isMenuOpen = true },
                    iconSize = style.iconSizes.androidBar,
                    modifier = Modifier.testTag("btn-relay-signin-menu"),
                )
                PocketIonDropdownMenu(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
                    PocketIonMenuItem(
                        label = CloudRelaySignInWords.reload(lang),
                        icon = LineGlyphs.Refresh,
                        onClick = {
                            isMenuOpen = false
                            actions.reload()
                        },
                        modifier = Modifier.testTag("btn-relay-signin-reload"),
                    )
                    PocketIonMenuItem(
                        label = CloudRelaySignInWords.anotherAccount(lang),
                        icon = Icons.Outlined.SwitchAccount,
                        onClick = {
                            isMenuOpen = false
                            actions.useAnotherAccount()
                        },
                        modifier = Modifier.testTag("btn-relay-signin-clear-cookies"),
                    )
                }
            }
        },
        modifier = Modifier.statusBarsPadding(),
    )
}

/** Whose page it is. The end of a host says that, so a long one loses its beginning. */
@Composable
private fun SignInAddress(address: String) {
    val style = LocalPocketIonStyle.current
    val said = tr("Address $address", "地址 $address")
    Row(
        modifier = Modifier
            .testTag("signin-address")
            .clearAndSetSemantics { contentDescription = said },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s4),
    ) {
        Icon(
            imageVector = Icons.Rounded.Lock,
            contentDescription = null,
            tint = style.colors.slotEmeraldText,
            modifier = Modifier.size(with(LocalDensity.current) { UeSpec.SignIn.LOCK.sp.toDp() }),
        )
        Text(
            text = address,
            style = style.typography.bodyMedium.wholeLines(),
            color = style.colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.StartEllipsis,
        )
    }
}

/**
 * What lies over the page while there is nothing to do on it: the mark with its ring turning, what is going on, and one
 * button if there is something to tap. It hides the page and takes every touch.
 */
@Composable
internal fun SignInCover(
    stage: Stage,
    computer: String?,
    failureCode: String?,
    onContinue: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val grows = if (style.reducedMotion) Modifier else Modifier.animateContentSize(tween(UeSpec.Motion.SignIn.COVER))
    Box(modifier = modifier.fillMaxSize().testTag("signin-cover")) {
        // Under the words and the button, so that it takes only what they leave.
        Box(modifier = Modifier.matchParentSize().background(colors.canvasObsidian).takesEveryTouch())
        CoverLayout(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = UeSpec.SignIn.SIDES.dp),
            words = {
                Column(modifier = grows, horizontalAlignment = Alignment.CenterHorizontally) {
                    ChangeOver(value = stage == Stage.UNREACHABLE) { isWarning, _ ->
                        if (isWarning) CoverWarning() else CoverMark()
                    }
                    CoverWords(
                        headline = CloudRelaySignInWords.headline(stage, lang),
                        line = CloudRelaySignInWords.line(stage, computer, lang),
                        button = CloudRelaySignInWords.button(stage, lang),
                        modifier = Modifier.padding(top = UeSpec.SignIn.UNDER_MARK.dp),
                    )
                    ChangeOver(value = CloudRelaySignInWords.button(stage, lang)?.let { it to stage }) { button, isCurrent ->
                        if (button != null) {
                            val isRetry = button.second == Stage.UNREACHABLE
                            PocketIonPrimaryButton(
                                text = button.first,
                                onClick = { if (isCurrent) if (isRetry) onRetry() else onContinue() },
                                size = PocketIonButtonSize.MEDIUM_56,
                                horizontalPadding = UeSpec.SignIn.BUTTON_SIDES.dp,
                                modifier = Modifier
                                    .padding(top = UeSpec.SignIn.UNDER_MARK.dp)
                                    .testTag(if (isRetry) "btn-relay-signin-retry" else "btn-relay-use-session"),
                            )
                        }
                    }
                }
            },
            note = {
                val code = failureCode?.takeIf { stage == Stage.UNREACHABLE }?.let { CloudRelaySignInWords.code(it, lang) }
                ChangeOver(value = CoverNote(CloudRelaySignInWords.note(stage, lang), code), isAnchoredAtBottom = true) { note, _ ->
                    if (note.code != null) {
                        Text(
                            text = note.code,
                            style = style.typography.mono12,
                            color = colors.inkSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("signin-error-code"),
                        )
                    } else if (note.words != null) {
                        Text(
                            text = note.words,
                            style = style.typography.bodyMedium.copy(lineHeight = NoteLine).evenLines(),
                            color = colors.inkSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            },
        )
    }
}

private data class CoverNote(val words: String?, val code: String?)

/** The mark, its ring as wide as the standard says. With reduced motion it stands still over the app's usual ring. */
@Composable
private fun CoverMark() {
    val square = (UeSpec.SignIn.MARK / BRAND_MARK_RING_SHARE).dp
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // Only the ring counts for the distances, not the empty edge of the square it is drawn in.
        Box(modifier = Modifier.size(UeSpec.SignIn.MARK.dp), contentAlignment = Alignment.Center) {
            TurningBrandRing { angle ->
                PocketIonBrandMark(
                    size = square,
                    ringRotation = angle,
                    modifier = Modifier.requiredSize(square),
                )
            }
        }
        UsualRingUnderStillMark(modifier = Modifier.padding(top = UeSpec.SignIn.UNDER_MARK.dp))
    }
}

@Composable
private fun CoverWarning() {
    Icon(
        imageVector = Icons.Rounded.Warning,
        contentDescription = null,
        tint = LocalPocketIonStyle.current.colors.slotAmberText,
        modifier = Modifier.size(UeSpec.SignIn.WARNING.dp),
    )
}

/**
 * Both lines are one thing for TalkBack. It stays the same thing when the words change, so the change is read out. A
 * [button] that comes isn't read out by itself, so its label is said here too.
 */
@Composable
private fun CoverWords(headline: String?, line: String?, button: String?, modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    val said = listOfNotNull(headline, line, button).joinToString("\n")
    ChangeOver(
        value = headline to line,
        modifier = modifier.clearAndSetSemantics {
            text = AnnotatedString(said)
            liveRegion = LiveRegionMode.Polite
        },
    ) { (first, second), _ ->
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(UeSpec.SignIn.WORDS.dp),
        ) {
            // Without a first line its room stays, so the second doesn't move when it comes.
            Text(
                text = first.orEmpty(),
                style = style.typography.titleMedium.evenLines(),
                color = style.colors.inkReading,
                textAlign = TextAlign.Center,
            )
            Text(
                text = second.orEmpty(),
                style = style.typography.bodyMedium.evenLines(),
                color = style.colors.inkSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * [words] with their middle [UeSpec.SignIn.HIGHER] above the middle, [note] at the bottom. What doesn't fit with large
 * text moves up first and then makes the whole taller than the screen: the two never lie over each other.
 */
@Composable
private fun CoverLayout(words: @Composable () -> Unit, note: @Composable () -> Unit, modifier: Modifier = Modifier) {
    Layout(contents = listOf(words, note), modifier = modifier) { (wordParts, noteParts), constraints ->
        val loose = Constraints(maxWidth = constraints.maxWidth)
        val top = wordParts.single().measure(loose)
        val bottom = noteParts.single().measure(loose)
        val gap = UeSpec.SignIn.UNDER_MARK.dp.roundToPx()
        val underNote = UeSpec.SignIn.BOTTOM.dp.roundToPx()
        val underWords = if (bottom.height > 0) gap + bottom.height + underNote else gap
        val height = maxOf(constraints.minHeight, gap + top.height + underWords)
        val wanted = height / 2 - UeSpec.SignIn.HIGHER.dp.roundToPx() - top.height / 2
        layout(constraints.maxWidth, height) {
            top.place(
                x = (constraints.maxWidth - top.width) / 2,
                y = wanted.coerceAtMost(height - underWords - top.height).coerceAtLeast(gap),
            )
            bottom.place(x = (constraints.maxWidth - bottom.width) / 2, y = height - underNote - bottom.height)
        }
    }
}

private class Shown<T>(val value: T, alpha: Float) {
    val alpha = Animatable(alpha)
}

/**
 * Shows [value]. When it changes, the old one fades out while the new one fades in, also with animations off. Only the
 * new one takes room, can be tapped and is read out.
 */
@Composable
private fun <T> ChangeOver(
    value: T,
    modifier: Modifier = Modifier,
    isAnchoredAtBottom: Boolean = false,
    content: @Composable (value: T, isCurrent: Boolean) -> Unit,
) {
    val shown = remember { mutableStateListOf(Shown(value, alpha = 1f)) }
    LaunchedEffect(value) {
        if (shown.none { it.value == value }) shown += Shown(value, alpha = 0f)
        withUnscaledMotion {
            shown.toList().map { launch { it.alpha.animateTo(if (it.value == value) 1f else 0f, CoverFade) } }.joinAll()
        }
        shown.removeAll { it.value != value }
    }
    Layout(
        modifier = modifier,
        content = {
            shown.forEach {
                key(it) {
                    val isCurrent = it.value == value
                    Box(
                        modifier = Modifier
                            .layoutId(isCurrent)
                            .graphicsLayer { alpha = it.alpha.value }
                            .then(if (isCurrent) Modifier else SilentForTalkBack),
                    ) { content(it.value, isCurrent) }
                }
            }
        },
    ) { parts, constraints ->
        val placed = parts.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val current = placed[parts.indexOfFirst { it.layoutId == true }.takeIf { it >= 0 } ?: placed.lastIndex]
        layout(constraints.maxWidth, current.height) {
            placed.forEach {
                it.place(
                    x = (constraints.maxWidth - it.width) / 2,
                    y = if (isAnchoredAtBottom) current.height - it.height else 0,
                )
            }
        }
    }
}

private fun Modifier.takesEveryTouch(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent().changes.forEach { it.consume() }
    }
}

/** Lines of about the same length, each with its full height, as the boards draw them. */
private fun TextStyle.evenLines(): TextStyle = wholeLines().copy(lineBreak = LineBreak.Heading)

private val SilentForTalkBack = Modifier.clearAndSetSemantics {}
private val CoverFade = TweenSpec<Float>(UeSpec.Motion.SignIn.COVER, easing = LinearEasing)
private val NoteLine = 18.sp
