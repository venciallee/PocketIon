package dev.antigravity.android.ui.pairing

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonDividerInset
import dev.antigravity.android.core.ui.components.PocketIonGroupedCard
import dev.antigravity.android.core.ui.components.PocketIonInsetDivider
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonPageNote
import dev.antigravity.android.core.ui.components.PocketIonPageSection
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.PairingScan
import dev.antigravity.shared.model.RemoteControlPairingGuide
import dev.antigravity.shared.model.TopBarPolicy
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords

/** What the scanner's page shows. */
internal data class PairingScannerState(
    val scan: PairingScan = PairingScan(),
    val hasCamera: Boolean = true,
    val hasTorch: Boolean = false,
    val isTorchOn: Boolean = false,
    val isLinkExpanded: Boolean = false,
    val link: String = "",
) {
    val noticePlace: PairingScan.NoticePlace? get() = scan.noticePlace(hasCamera, isLinkExpanded)
}

internal data class PairingScannerActions(
    val onClose: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onToggleTorch: () -> Unit = {},
    val onPickPicture: () -> Unit = {},
    val onToggleLink: () -> Unit = {},
    val onLinkChange: (String) -> Unit = {},
    val onConnect: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
)

/**
 * The scanner, full screen (UE `v2-and-qr-scan`): the camera, the three rows that say where the code is on the
 * computer, and the link. Without a camera the rows come first. It only draws; [RemoteControlQrScannerDialog] has the
 * camera, the permission and the picker. [picture] is what the camera sees.
 */
@Composable
internal fun PairingScannerPage(
    state: PairingScannerState,
    actions: PairingScannerActions,
    modifier: Modifier = Modifier,
    picture: @Composable BoxScope.() -> Unit = {},
) {
    val style = LocalPocketIonStyle.current
    val title = tr("Pair via QR code", "扫描二维码配对")
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        enter.animateTo(
            targetValue = 1f,
            animationSpec = AntigravityMotion.Sheet.androidEnterTween(style.reducedMotion),
        )
    }
    BackHandler(onBack = actions.onClose)

    Surface(
        modifier = modifier
            .fillMaxSize()
            .scannerEnterLayer(reducedMotion = style.reducedMotion) { enter.value }
            .semantics { paneTitle = title }
            .testTag("dialog-remote-control-link"),
        color = style.colors.canvasObsidian,
    ) {
        Column(modifier = Modifier.statusBarsPadding().navigationBarsPadding().imePadding()) {
            PocketIonTopAppBar(
                title = title,
                navigationIcon = {
                    PocketIonTopBarIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = UeWords.close(LocalAppLanguage.current),
                        onClick = actions.onClose,
                        modifier = Modifier.testTag("btn-qr-close"),
                    )
                },
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = UeSpec.Distance.EDGE.dp)
                    .padding(top = TopBarPolicy.contentTop().dp, bottom = UeSpec.Distance.EDGE.dp),
                verticalArrangement = Arrangement.spacedBy(UeSpec.Distance.SECTION.dp),
            ) {
                if (state.hasCamera) CameraPicture(state, actions, picture)
                PairingSteps()
                LinkCardAndWhatFollows(state, actions)
            }
        }
    }
}

@Composable
private fun LinkCardAndWhatFollows(state: PairingScannerState, actions: PairingScannerActions) {
    val note = RemoteControlPairingGuide.endAccess(LocalAppLanguage.current)
    val gap = Arrangement.spacedBy(UeSpec.Distance.UNDER_TITLE.dp)
    if (state.hasCamera) {
        Column(verticalArrangement = gap) {
            LinkCard(state, actions)
            PocketIonPageNote(note)
        }
    } else {
        LinkCard(state, actions)
        Column(verticalArrangement = gap) {
            AllowCameraCard(actions.onOpenSettings)
            PocketIonPageNote(note)
        }
    }
}

@Composable
private fun CameraPicture(
    state: PairingScannerState,
    actions: PairingScannerActions,
    picture: @Composable BoxScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val height = RemoteControlPairingGuide.pictureHeight(LocalDensity.current.fontScale).dp
    Column {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .clip(RoundedCornerShape(UeSpec.Corner.BOX.dp))
                .drawBehind {
                    drawRect(Brush.radialGradient(QrPictureShades, Offset(size.width * 0.5f, size.height * 0.4f), size.height))
                }
                .testTag("qr-camera-viewfinder"),
            contentAlignment = Alignment.Center,
        ) {
            picture()
            QrViewfinderReticle(
                animated = state.scan.code == null && !style.reducedMotion,
                modifier = Modifier.size(minOf(UeSpec.Scanner.FINDER.dp, height - UeSpec.Distance.INSET.dp * 2)),
            )
            PictureButtons(state, actions, Modifier.align(Alignment.BottomCenter))
        }
        NoticeAt(PairingScan.NoticePlace.UNDER_CAMERA, state, actions)
    }
}

@Composable
private fun PictureButtons(state: PairingScannerState, actions: PairingScannerActions, modifier: Modifier) {
    val spacing = LocalPocketIonStyle.current.spacing
    val torchState = if (state.isTorchOn) tr("On", "已开启") else tr("Off", "已关闭")
    Row(
        // Each button has 4 of air around it, so the circles end 16 from the sides and 12 from the bottom.
        modifier = modifier.fillMaxWidth().padding(horizontal = spacing.s12, vertical = spacing.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.hasTorch) {
            QrViewfinderGlassButton(
                icon = if (state.isTorchOn) Icons.Rounded.FlashlightOn else Icons.Rounded.Bolt,
                contentDescription = tr("Flashlight", "手电筒"),
                active = state.isTorchOn,
                onClick = actions.onToggleTorch,
                modifier = Modifier
                    .semantics { stateDescription = torchState }
                    .testTag("btn-qr-torch-toggle"),
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        QrViewfinderGlassButton(
            icon = Icons.Rounded.PhotoLibrary,
            contentDescription = tr("Choose from Photos", "从相册选择"),
            active = false,
            onClick = actions.onPickPicture,
            modifier = Modifier.testTag("btn-qr-pick-photo"),
        )
    }
}

/** The notice, when [place] is where it stands now. The box is always there, so that TalkBack reads what appears in it. */
@Composable
private fun NoticeAt(
    place: PairingScan.NoticePlace,
    state: PairingScannerState,
    actions: PairingScannerActions,
    modifier: Modifier = Modifier,
) {
    Box(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        if (state.noticePlace == place) NoticeRow(state.scan, actions.onRetry, modifier)
    }
}

/** Why a code was not taken, in one line. Without a network there is a code to try again with. */
@Composable
private fun NoticeRow(scan: PairingScan, onRetry: () -> Unit, modifier: Modifier) {
    val notice = scan.notice ?: return
    val style = LocalPocketIonStyle.current
    val isOffline = notice == PairingScan.Notice.NO_NETWORK
    Row(
        modifier = modifier.fillMaxWidth().padding(top = UeSpec.Distance.UNDER_TITLE.dp),
        horizontalArrangement = Arrangement.spacedBy(UeSpec.Distance.ICON_GAP.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = notice.text(LocalAppLanguage.current),
            style = style.typography.bodyMedium,
            color = if (isOffline) style.colors.inkReading else style.colors.slotCoralText,
            modifier = Modifier.weight(1f).testTag("qr-notice"),
        )
        if (isOffline) {
            PocketIonSecondaryButton(
                text = UeWords.retry(LocalAppLanguage.current),
                onClick = onRetry,
                size = PocketIonButtonSize.REGULAR_48,
                modifier = Modifier.testTag("btn-qr-retry"),
            )
        }
    }
}

@Composable
private fun PairingSteps() {
    val language = LocalAppLanguage.current
    val steps = RemoteControlPairingGuide.steps(language)
    PocketIonPageSection(
        title = RemoteControlPairingGuide.stepsTitle(language),
        titleMaxLines = LINES_OF_LARGE_TEXT,
    ) {
        PocketIonGroupedCard {
            steps.forEachIndexed { index, step ->
                PairingStepRow(number = index + 1, step = step)
                if (index < steps.lastIndex) PocketIonInsetDivider(inset = PocketIonDividerInset.ANDROID_ROW)
            }
        }
    }
}

@Composable
private fun PairingStepRow(number: Int, step: RemoteControlPairingGuide.Step) {
    val style = LocalPocketIonStyle.current
    val bold = SpanStyle(fontWeight = FontWeight.SemiBold)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = UeSpec.Scanner.STEP.dp)
            .testTag("qr-step-$number")
            .clearAndSetSemantics { contentDescription = "$number. ${step.spoken}" }
            .padding(horizontal = UeSpec.Distance.INSET.dp, vertical = style.spacing.s8)
            // Number and sentence stand on one line of text, and the two together in the middle of the row.
            .wrapContentHeight(),
        horizontalArrangement = Arrangement.spacedBy(UeSpec.Distance.ICON_GAP.dp),
    ) {
        Text(
            text = "$number",
            style = style.typography.rowTitle.copy(fontWeight = FontWeight.SemiBold),
            color = style.colors.inkSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(UeSpec.Row.SLOT.dp).alignByBaseline(),
        )
        Text(
            text = buildAnnotatedString {
                append(step.text)
                val start = step.text.indexOf(step.name)
                if (start >= 0) addStyle(bold, start, start + step.name.length)
            },
            style = style.typography.bodyLarge,
            color = style.colors.inkReading,
            modifier = Modifier.weight(1f).alignByBaseline(),
        )
    }
}

@Composable
private fun LinkCard(state: PairingScannerState, actions: PairingScannerActions) {
    val style = LocalPocketIonStyle.current
    val expanded = if (state.isLinkExpanded) tr("Expanded", "已展开") else tr("Collapsed", "已收起")
    PocketIonGroupedCard {
        CardRow(
            title = tr("Paste link instead", "改为粘贴链接"),
            icon = Icons.Rounded.Link,
            onClick = actions.onToggleLink,
            modifier = Modifier
                .semantics { stateDescription = expanded }
                .testTag("btn-qr-paste-link-toggle"),
            subtitle = RemoteControlPairingGuide.linkHint(LocalAppLanguage.current),
            showChevron = !state.isLinkExpanded,
        )
        AnimatedVisibility(
            visible = state.isLinkExpanded,
            enter = AntigravityMotion.Disclosure.expandEnterTransition(style.profile, style.reducedMotion),
            exit = AntigravityMotion.Disclosure.collapseExitTransition(style.reducedMotion),
        ) {
            LinkField(state, actions)
        }
        if (!state.hasCamera) {
            PocketIonInsetDivider(inset = PocketIonDividerInset.ANDROID_ROW)
            CardRow(
                title = tr("Choose from Photos", "从相册选择"),
                icon = Icons.Rounded.PhotoLibrary,
                onClick = actions.onPickPicture,
                modifier = Modifier.testTag("btn-qr-pick-photo"),
            )
        }
        NoticeAt(
            PairingScan.NoticePlace.UNDER_PHOTOS_ROW,
            state,
            actions,
            Modifier.padding(horizontal = UeSpec.Distance.INSET.dp).padding(bottom = UeSpec.Distance.INSET.dp),
        )
    }
}

@Composable
private fun LinkField(state: PairingScannerState, actions: PairingScannerActions) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = UeSpec.Distance.INSET.dp)
            .padding(bottom = UeSpec.Distance.INSET.dp),
    ) {
        OutlinedTextField(
            value = state.link,
            onValueChange = actions.onLinkChange,
            label = { Text(tr("Link", "链接")) },
            placeholder = { Text("https://antigravity.google.com/r/…", color = colors.inkMuted) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { actions.onConnect() }),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("input-remote-control-link"),
            textStyle = style.typography.mono14.copy(color = colors.inkReading),
            shape = RoundedCornerShape(style.radii.lg16),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.surfaceInput,
                unfocusedContainerColor = colors.surfaceInput,
                focusedBorderColor = colors.slotIonBlue,
                unfocusedBorderColor = colors.cardBorder,
                focusedTextColor = colors.inkReading,
                unfocusedTextColor = colors.inkReading,
            ),
        )
        PocketIonPrimaryButton(
            text = UeWords.connect(LocalAppLanguage.current),
            onClick = actions.onConnect,
            enabled = state.link.isNotBlank(),
            size = PocketIonButtonSize.REGULAR_48,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = style.spacing.s8)
                .testTag("btn-submit-remote-link"),
        )
        NoticeAt(PairingScan.NoticePlace.IN_LINK_FIELD, state, actions)
    }
}

@Composable
private fun AllowCameraCard(onOpenSettings: () -> Unit) {
    PocketIonGroupedCard {
        CardRow(
            title = RemoteControlPairingGuide.allowCamera(LocalAppLanguage.current),
            icon = Icons.Rounded.CameraAlt,
            onClick = onOpenSettings,
            modifier = Modifier.testTag("btn-enable-qr-camera"),
        )
    }
}

@Composable
private fun CardRow(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    showChevron: Boolean = true,
) {
    PocketIonListRow(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        subtitleMaxLines = LINES_OF_LARGE_TEXT,
        titleLines = LINES_OF_LARGE_TEXT,
        showChevron = showChevron,
        onClick = onClick,
        leadingContent = { PocketIonLeadingIconBox(icon = icon, slot = PocketIonAccentSlot.NEUTRAL) },
    )
}

/**
 * Animates the scanner entry using a hardware layer only while in motion; once settled, uses plain
 * `place(0, 0)` so CameraX's `TextureView` is not permanently nested inside a Compose RenderNode.
 */
private fun Modifier.scannerEnterLayer(
    reducedMotion: Boolean,
    progress: () -> Float,
): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) {
        val value = progress().coerceIn(0f, 1f)
        if (value < 0.999f) {
            placeable.placeWithLayer(0, 0) {
                if (reducedMotion) {
                    alpha = value
                } else {
                    translationY = (1f - value) * size.height
                }
            }
        } else {
            placeable.place(0, 0)
        }
    }
}

/** One line at 100 %, up to this many at 200 %. */
private const val LINES_OF_LARGE_TEXT = 3
