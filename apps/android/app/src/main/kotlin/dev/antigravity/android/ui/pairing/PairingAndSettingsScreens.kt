package dev.antigravity.android.ui.pairing

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.PocketIonBrandTile
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonStatusPill
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.TurningBrandRing
import dev.antigravity.android.core.ui.components.UsualRingUnderStillMark
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.CloudRelaySignInWords
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.RemoteControlPairingGuide
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.protocol.ConnectionErrorWords
import kotlin.math.roundToInt

/** `v2-and-welcome`: 200 of 915, of which 24 are above the safe area and 24 below it. */
private const val HERO_TOP = (200f - 24f) / (915f - 24f - 24f)

/**
 * The mark stands at one height, whatever is under the words, so it doesn't move when connecting begins. Only text too
 * large for the page takes it higher.
 *
 * Swift twin: `heroTop` in `AntigravityWelcomeView.swift`.
 */
private object FromTheHeroTop : Arrangement.Vertical {
    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        var y = (totalSize * HERO_TOP).roundToInt().coerceAtMost(totalSize - sizes.sum()).coerceAtLeast(0)
        sizes.forEachIndexed { index, size ->
            outPositions[index] = y
            y += size
        }
    }
}

/**
 * PocketIon v2 Android Welcome & Onboarding Screen (UE Boards 012, 013, 014, 015):
 * - Board 012: Ambient top Ion Blue radial glow, `88dp r20` SSOT PocketIon brand tile,
 *   `32sp Bold` wordmark + two-sentence intro, monochrome `Get Started` capsule CTA, and
 *   bottom-left `56dp r16` M3 Expressive Settings FAB.
 * - Board 013: Edge-to-edge M3 bottom sheet (`Connect to Remote Host`) with monochrome
 *   `Pair via QR Code` primary CTA and `Try Offline Demo` text action.
 * - Board 014: Dimmed hero with borderless coral `Session expired` pill + collapsible coral
 *   error card inside the connect sheet (`Retry Connection` + `Sign in with Google` + tonal
 *   `Pair via QR Code`), never fabricating unavailable token ages.
 * - `v2-ds-signin`: while it connects the ring of the tile turns, under it the computer's name and `Cancel`.
 */
@Composable
fun WelcomeAndPairingScreen(
    onScanQr: () -> Unit = {},
    onCloudRelaySignIn: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onContinueDemo: () -> Unit = {},
    isConnecting: Boolean = false,
    errorText: String? = null,
    isDeviceNetworkReachable: Boolean = true,
    isSessionExpired: Boolean = false,
    onCancelConnecting: () -> Unit = {},
    onRetryConnection: (() -> Unit)? = null,
    initialShowConnectSheet: Boolean = false,
    hostName: String? = null,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val metrics = style.metrics
    val reducedMotion = style.reducedMotion
    val lang = LocalAppLanguage.current

    var showConnectSheet by rememberSaveable(initialShowConnectSheet) { mutableStateOf(initialShowConnectSheet) }
    // Without a sign-in nothing has run out, and "again" would be wrong.
    val isSignInMissing = ConnectionErrorWords.isSignInMissing(errorText)
    val cleanedHostName = ComputerWords.name(hostName)
    val errorBannerTitle = when {
        !isSessionExpired || isSignInMissing ->
            ConnectionErrorWords.pairing(errorText, hostName, isDeviceNetworkReachable, lang)
        cleanedHostName != null -> tr(
            "Google sign-in for $cleanedHostName expired",
            "$cleanedHostName 的 Google 登录已过期",
        )
        else -> tr("Google sign-in expired", "Google 登录已过期")
    }

    LaunchedEffect(isConnecting) {
        if (isConnecting && showConnectSheet) {
            showConnectSheet = false
        }
    }

    val heroDimAlpha by animateFloatAsState(
        targetValue = if (showConnectSheet) 0.35f else 1f,
        animationSpec = AntigravityMotion.Sheet.scrimSpec(reducedMotion),
        label = "welcomeHeroDimAlpha",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian)
            .testTag("welcome-pairing-screen"),
    ) {
        // Board 012 / 013 / 015: Subtle ambient Ion Blue radial glow behind hero
        if (!isSessionExpired || !showConnectSheet) {
            val glowColor = colors.slotIonBlue.copy(alpha = if (colors.isDark) 0.10f else 0.08f)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(520.dp)
                    .align(Alignment.TopCenter),
            ) {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(glowColor, Color.Transparent),
                        center = Offset(size.width / 2f, size.height * 0.27f),
                        radius = maxOf(size.width, size.height) * 0.62f,
                    ),
                )
            }
        }

        // Centered Hero Stack (Boards 012, 014, 015)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = spacing.s24)
                .graphicsLayer { alpha = heroDimAlpha },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = FromTheHeroTop,
        ) {
            TurningBrandRing(turning = isConnecting) { angle ->
                PocketIonBrandTile(size = UeSpec.Tile.WELCOME.dp, cornerRadius = radii.xl20, ringRotation = angle)
            }

            Spacer(modifier = Modifier.height(spacing.s20))

            // Wordmark + two-sentence value proposition
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(spacing.s10),
            ) {
                Text(
                    text = "PocketIon",
                    style = style.typography.title.copy(
                        fontSize = 32.sp,
                        lineHeight = 38.sp,
                        letterSpacing = (-0.64).sp,
                    ),
                    color = colors.inkReading,
                    textAlign = TextAlign.Center,
                )

                Text(
                    text = tr(
                        "Your Personal Dev Agent with Antigravity.",
                        "使用 Antigravity 成为你的个人开发助理。",
                    ),
                    style = style.typography.titleMedium,
                    color = colors.inkReading,
                    textAlign = TextAlign.Center,
                )

                Text(
                    text = UeWords.welcomeLine(lang),
                    style = style.typography.bodyLarge,
                    color = colors.inkSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 304.dp),
                )
            }

            Spacer(modifier = Modifier.height(spacing.s32 + spacing.s6))

            // Action Area: Connecting (Board 015) / Expired Pill (Board 014) / Get Started (Board 012)
            if (isConnecting) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(spacing.s14),
                    modifier = Modifier.testTag("welcome-connecting-card"),
                ) {
                    UsualRingUnderStillMark()

                    Text(
                        text = CloudRelaySignInWords.connectingTo(hostName, lang),
                        style = style.typography.bodyMedium.copy(fontSize = 15.sp),
                        color = colors.inkSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    PocketIonTextActionButton(
                        text = UeWords.cancel(lang),
                        onClick = onCancelConnecting,
                        size = PocketIonButtonSize.SMALL_40,
                        tint = colors.inkReading,
                        modifier = Modifier.testTag("btn-welcome-cancel-connecting"),
                    )
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(spacing.s14),
                ) {
                    if (isSessionExpired) {
                        PocketIonStatusPill(
                            text = UeWords.signInNeeded(lang),
                            slot = PocketIonAccentSlot.AMBER,
                            leadingIcon = Icons.Rounded.Info,
                            onClick = { showConnectSheet = true },
                            modifier = Modifier
                                .defaultMinSize(minHeight = spacing.s32)
                                .testTag("badge-welcome-session-expired"),
                        )
                    } else if (!errorText.isNullOrBlank() && !showConnectSheet) {
                        WelcomeErrorCard(
                            title = errorBannerTitle,
                            onRetryConnection = onRetryConnection,
                            modifier = Modifier.widthIn(max = 328.dp),
                        )
                    }

                    // Board 014: Hide Get Started behind expired connect sheet; keep accessible when idle or sheet closed
                    if (!isSessionExpired || !showConnectSheet) {
                        PocketIonPrimaryButton(
                            text = tr("Get started", "开始使用"),
                            onClick = { showConnectSheet = true },
                            size = PocketIonButtonSize.MEDIUM_56,
                            modifier = Modifier
                                .widthIn(min = 196.dp)
                                .testTag("btn-welcome-get-started"),
                        )
                    }
                }
            }
        }

        // Bottom-Left M3 Expressive Squircle Settings FAB (56×56dp, r16, Boards 012–015)
        Surface(
            onClick = onOpenSettings,
            shape = RoundedCornerShape(radii.fab),
            color = if (colors.isDark) colors.surfacePopover else colors.surfaceWell,
            shadowElevation = 0.dp,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = spacing.s20, bottom = spacing.s20)
                .size(metrics.buttonMediumHeight)
                .graphicsLayer { alpha = heroDimAlpha }
                .testTag("btn-welcome-settings"),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = SolidGlyphs.Gear,
                    contentDescription = tr("Settings", "设置"),
                    tint = colors.inkReading,
                    modifier = Modifier.size(style.iconSizes.composer),
                )
            }
        }

        // Connecting a computer (Boards 013 & 014)
        if (showConnectSheet) {
            PocketIonModalSheet(
                kind = SheetKind.Short,
                header = SheetHeader.Title(UeWords.connectComputer(lang)),
                onDismiss = { showConnectSheet = false },
                modifier = Modifier.testTag("sheet-connect-remote-host"),
            ) {
                item(key = "connect") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(spacing.s14),
                    ) {
                        val whatToDo = when {
                            !isSessionExpired -> RemoteControlPairingGuide.welcome(lang)
                            isSignInMissing -> tr(
                                "Sign in with Google, or scan a new QR code.",
                                "请登录 Google，或扫描新的配对二维码。",
                            )
                            else -> tr(
                                "Sign in with Google again, or scan a new QR code.",
                                "请重新登录 Google，或扫描新的配对二维码。",
                            )
                        }
                        Text(
                            text = whatToDo,
                            style = style.typography.bodyMedium.copy(
                                fontSize = 14.5.sp,
                                lineHeight = 21.sp,
                            ),
                            color = colors.inkSecondary,
                            modifier = Modifier.semantics { contentDescription = RemoteControlPairingGuide.spoken(whatToDo) },
                        )

                        // Board 014: Coral error card inside the sheet for expired or error states
                        if (isSessionExpired || !errorText.isNullOrBlank()) {
                            WelcomeErrorCard(
                                title = errorBannerTitle,
                                onRetryConnection = onRetryConnection,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        if (isSessionExpired) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(spacing.s10),
                            ) {
                                PocketIonPrimaryButton(
                                    text = UeWords.signInToGoogle(lang),
                                    onClick = {
                                        showConnectSheet = false
                                        onCloudRelaySignIn()
                                    },
                                    size = PocketIonButtonSize.MEDIUM_56,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("btn-welcome-google-signin"),
                                )

                                PocketIonSecondaryButton(
                                    text = tr("Pair via QR code", "扫描二维码配对"),
                                    onClick = {
                                        showConnectSheet = false
                                        onScanQr()
                                    },
                                    size = PocketIonButtonSize.MEDIUM_56,
                                    leadingIcon = Icons.Rounded.QrCodeScanner,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("btn-welcome-scan-qr"),
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(spacing.s6),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                PocketIonPrimaryButton(
                                    text = tr("Pair via QR code", "扫描二维码配对"),
                                    onClick = {
                                        showConnectSheet = false
                                        onScanQr()
                                    },
                                    size = PocketIonButtonSize.MEDIUM_56,
                                    leadingIcon = Icons.Rounded.QrCodeScanner,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("btn-welcome-scan-qr"),
                                )

                                PocketIonTextActionButton(
                                    text = tr("Try offline demo", "体验离线演示"),
                                    onClick = {
                                        showConnectSheet = false
                                        onContinueDemo()
                                    },
                                    size = PocketIonButtonSize.SMALL_40,
                                    tint = colors.inkReading,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("btn-welcome-demo"),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Coral card with the reason in words (Board 014), and Retry when there is a computer to try again. */
@Composable
private fun WelcomeErrorCard(
    title: String,
    onRetryConnection: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    Surface(
        shape = RoundedCornerShape(style.radii.card),
        color = colors.destructiveSurface,
        modifier = modifier.testTag("welcome-error-banner"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s12, vertical = spacing.s10),
            verticalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s8),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = colors.destructiveForeground,
                    modifier = Modifier.size(style.iconSizes.badge),
                )
                Text(
                    text = title,
                    style = style.typography.titleSmall.copy(
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.destructiveForeground,
                    modifier = Modifier.weight(1f),
                )
            }

            if (onRetryConnection != null) {
                Surface(
                    onClick = {
                        onRetryConnection()
                    },
                    shape = CircleShape,
                    color = colors.tonalButtonBackground,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 34.dp)
                        .testTag("btn-welcome-retry-connection"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = spacing.s14, vertical = spacing.s6),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.s6),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = colors.tonalButtonForeground,
                            modifier = Modifier.size(style.iconSizes.row - 1.dp),
                        )
                        Text(
                            text = UeWords.retry(LocalAppLanguage.current),
                            style = style.typography.eyebrow,
                            color = colors.tonalButtonForeground,
                        )
                    }
                }
            }
        }
    }
}
