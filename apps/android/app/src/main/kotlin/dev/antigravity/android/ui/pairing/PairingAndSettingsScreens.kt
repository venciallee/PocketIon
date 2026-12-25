package dev.antigravity.android.ui.pairing

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.remember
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.R
import dev.antigravity.android.core.ui.components.AntigravityBrandIconBadge
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonStatusPill
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.AppLocalizationFormatter
import dev.antigravity.shared.model.RemoteControlPairingGuide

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
 * - Board 015: Unboxed connecting stack with `26dp` PocketIon breathing ring spinner,
 *   localized status copy, and `Cancel` text action.
 */
@Composable
fun WelcomeAndPairingScreen(
    onScanQr: () -> Unit = {},
    onCloudRelaySignIn: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onContinueDemo: () -> Unit = {},
    isConnecting: Boolean = false,
    statusText: String? = null,
    errorText: String? = null,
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
    val resolvedExpired = isSessionExpired ||
        (statusText?.contains("Expired", ignoreCase = true) == true) ||
        (errorText?.contains("unauthorized", ignoreCase = true) == true) ||
        (errorText?.contains("expired", ignoreCase = true) == true)

    val cleanedHostName = hostName?.trim()?.takeIf { it.isNotEmpty() }
    val expiredHeadline = if (cleanedHostName != null) {
        tr(
            "Google sign-in for $cleanedHostName expired",
            "$cleanedHostName 的 Google 登录已过期",
        )
    } else {
        tr("Google sign-in expired", "Google 登录已过期")
    }
    val errorBannerTitle = if (resolvedExpired) {
        expiredHeadline
    } else {
        errorText?.trim().orEmpty()
    }
    val errorTechnicalDetail = remember(resolvedExpired, errorText, statusText, errorBannerTitle) {
        val rawError = errorText?.trim()?.takeIf { it.isNotEmpty() && it != errorBannerTitle }
        val rawStatus = statusText?.trim()?.takeIf {
            resolvedExpired && it.isNotEmpty() && it != errorBannerTitle && !it.equals("Session expired", ignoreCase = true)
        }
        rawError ?: rawStatus
    }
    var isErrorExpanded by rememberSaveable(resolvedExpired, errorTechnicalDetail) {
        mutableStateOf(resolvedExpired && !errorTechnicalDetail.isNullOrBlank())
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

    val settingsInteraction = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian)
            .testTag("welcome-pairing-screen"),
    ) {
        // Board 012 / 013 / 015: Subtle ambient Ion Blue radial glow behind hero
        if (!resolvedExpired || !showConnectSheet) {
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
        ) {
            Spacer(modifier = Modifier.weight(0.86f))

            // PocketIon App Icon Tile (88dp r20, SSOT from assets/brand/)
            AntigravityBrandIconBadge(
                iconResId = R.drawable.ic_brand_badge,
                size = 88.dp,
                cornerRadius = radii.xl20,
                surfaceColor = colors.surfaceCard,
                borderColor = colors.cardBorder,
                shadowElevation = 0.dp,
            )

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
                    style = style.typography.headline.copy(
                        fontSize = 18.sp,
                        lineHeight = 24.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = colors.inkReading,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 312.dp),
                )

                Text(
                    text = tr(
                        "Connect to Antigravity on your Mac or PC to continue your sessions.",
                        "连接电脑端的 Antigravity，随时继续你的会话。",
                    ),
                    style = style.typography.bodyMedium.copy(
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                    ),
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
                    PocketIonBrandRingSpinner(
                        size = spacing.s24 + spacing.s2,
                        strokeWidth = metrics.progressRingStrokeWidth,
                    )

                    Text(
                        text = statusText?.takeIf { it.isNotBlank() }
                            ?.let { AppLocalizationFormatter.localizeConnectionStatus(it, lang) }
                            ?: tr("Connecting to Antigravity…", "正在连接 Antigravity…"),
                        style = style.typography.bodyMedium.copy(fontSize = 15.sp),
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    PocketIonTextActionButton(
                        text = tr("Cancel", "取消"),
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
                    if (resolvedExpired) {
                        PocketIonStatusPill(
                            text = tr("Session expired", "登录已过期"),
                            slot = PocketIonAccentSlot.CORAL,
                            leadingIcon = Icons.Rounded.Info,
                            onClick = { showConnectSheet = true },
                            modifier = Modifier
                                .defaultMinSize(minHeight = spacing.s32)
                                .testTag("badge-welcome-session-expired"),
                        )
                    } else if (!errorText.isNullOrBlank() && !showConnectSheet) {
                        WelcomeCollapsibleErrorCard(
                            title = errorBannerTitle,
                            technicalDetail = errorTechnicalDetail,
                            expanded = isErrorExpanded,
                            onToggleExpand = { isErrorExpanded = !isErrorExpanded },
                            onRetryConnection = onRetryConnection,
                            modifier = Modifier.widthIn(max = 328.dp),
                        )
                    }

                    // Board 014: Hide Get Started behind expired connect sheet; keep accessible when idle or sheet closed
                    if (!resolvedExpired || !showConnectSheet) {
                        PocketIonPrimaryButton(
                            text = tr("Get Started", "开始使用"),
                            onClick = { showConnectSheet = true },
                            size = PocketIonButtonSize.MEDIUM_56,
                            modifier = Modifier
                                .widthIn(min = 196.dp)
                                .testTag("btn-welcome-get-started"),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1.14f))
        }

        // Bottom-Left M3 Expressive Squircle Settings FAB (56×56dp, r16, Boards 012–015)
        Surface(
            onClick = onOpenSettings,
            interactionSource = settingsInteraction,
            shape = RoundedCornerShape(radii.fab),
            color = if (colors.isDark) colors.surfacePopover else colors.surfaceWell,
            shadowElevation = 0.dp,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = spacing.s20, bottom = spacing.s20)
                .size(metrics.buttonMediumHeight)
                .graphicsLayer { alpha = heroDimAlpha }
                .antigravityTactilePress(interactionSource = settingsInteraction)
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

        // Edge-to-Edge M3 "Connect to Remote Host" Bottom Sheet (Boards 013 & 014)
        if (showConnectSheet) {
            AntigravityMaterialSheetContainer(
                onDismiss = { showConnectSheet = false },
                scrimTestTag = "welcome-connect-scrim",
                sheetModifier = Modifier.testTag("sheet-connect-remote-host"),
                showBorder = false,
                shadowElevation = 0.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = spacing.s20,
                            end = spacing.s20,
                            bottom = spacing.s24,
                        ),
                    verticalArrangement = Arrangement.spacedBy(spacing.s14),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = tr("Connect to Remote Host", "连接远程主机"),
                        style = style.typography.titleLarge.copy(
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = colors.inkReading,
                        textAlign = TextAlign.Center,
                    )

                    val whatToDo = if (resolvedExpired) {
                        tr(
                            "Sign in with Google again, or scan a new QR code.",
                            "请重新登录 Google，或扫描新的配对二维码。",
                        )
                    } else {
                        RemoteControlPairingGuide.welcome(LocalAppLanguage.current)
                    }
                    Text(
                        text = whatToDo,
                        style = style.typography.bodyMedium.copy(
                            fontSize = 14.5.sp,
                            lineHeight = 21.sp,
                        ),
                        color = colors.inkSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .padding(horizontal = spacing.s8)
                            .semantics { contentDescription = RemoteControlPairingGuide.spoken(whatToDo) },
                    )

                    // Board 014: Collapsible coral error card inside the sheet for expired or error states
                    if (resolvedExpired || !errorText.isNullOrBlank()) {
                        WelcomeCollapsibleErrorCard(
                            title = errorBannerTitle,
                            technicalDetail = errorTechnicalDetail,
                            expanded = isErrorExpanded,
                            onToggleExpand = { isErrorExpanded = !isErrorExpanded },
                            onRetryConnection = onRetryConnection,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    if (resolvedExpired) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(spacing.s10),
                        ) {
                            PocketIonPrimaryButton(
                                text = tr("Sign in with Google", "使用 Google 登录"),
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
                                text = tr("Pair via QR Code", "扫描二维码配对"),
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
                                text = tr("Pair via QR Code", "扫描二维码配对"),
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
                                text = tr("Try Offline Demo", "体验离线演示模式"),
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

/**
 * Collapsible coral error/expiry diagnostic card (Board 014) with rotating disclosure chevron,
 * optional monospace technical detail (only real state — never fabricated timestamps), and
 * tonal `Retry Connection` pill when direct retry is available.
 */
@Composable
private fun WelcomeCollapsibleErrorCard(
    title: String,
    technicalDetail: String?,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onRetryConnection: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val reducedMotion = style.reducedMotion
    val hasExpandableContent = !technicalDetail.isNullOrBlank() || title.length > 48
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = AntigravityMotion.Disclosure.chevronSpec(reducedMotion),
        label = "welcomeErrorChevron",
    )

    Surface(
        shape = RoundedCornerShape(style.radii.lg16),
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
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (hasExpandableContent) {
                            Modifier.clickable(onClick = onToggleExpand)
                        } else {
                            Modifier
                        },
                    ),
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
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (hasExpandableContent) {
                    Icon(
                        imageVector = LineGlyphs.ChevronDown,
                        contentDescription = null,
                        tint = colors.destructiveForeground,
                        modifier = Modifier
                            .size(style.iconSizes.badge + 1.dp)
                            .graphicsLayer { rotationZ = chevronRotation },
                    )
                }
            }

            if (!technicalDetail.isNullOrBlank()) {
                AnimatedVisibility(
                    visible = expanded,
                    enter = AntigravityMotion.Disclosure.expandEnterTransition(style.profile, reducedMotion),
                    exit = AntigravityMotion.Disclosure.collapseExitTransition(reducedMotion),
                ) {
                    Text(
                        text = technicalDetail,
                        style = style.typography.mono12,
                        color = colors.inkSecondary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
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
                            text = tr("Retry Connection", "重试连接"),
                            style = style.typography.eyebrow,
                            color = colors.tonalButtonForeground,
                        )
                    }
                }
            }
        }
    }
}
