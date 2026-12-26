package dev.antigravity.android.ui.pairing

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Help
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.WrapText
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.BuildConfig
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.AntigravityThinSpinner
import dev.antigravity.android.core.ui.components.PocketIonBrandTile
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonStatusPill
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.components.pocketIonSegmentedShape
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.links.openOrTell
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppDistributionChannel
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AppUpdateCheckResult
import dev.antigravity.shared.model.AppUpdateStatus
import dev.antigravity.shared.model.OpenSourceLicenseNotice
import dev.antigravity.shared.model.OpenSourceLicensePlatform
import dev.antigravity.shared.model.PocketIonAppMetadata
import dev.antigravity.shared.model.PocketIonFeatureCatalog
import dev.antigravity.shared.model.PocketIonLicenseCatalog
import dev.antigravity.shared.model.UeSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val GOOGLE_PLAY_INSTALLER_PACKAGE = "com.android.vending"

internal fun detectAndroidDistributionChannel(context: Context): AppDistributionChannel {
    val installer = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getInstallerPackageName(context.packageName)
        }
    }.getOrNull()
    return if (installer == GOOGLE_PLAY_INSTALLER_PACKAGE) {
        AppDistributionChannel.ANDROID_GOOGLE_PLAY
    } else {
        AppDistributionChannel.ANDROID_GITHUB_APK
    }
}

internal fun openPlayStoreListing(context: Context, openWebFallback: (String) -> Unit) {
    val marketIntent = Intent(
        Intent.ACTION_VIEW,
        Uri.parse(PocketIonAppMetadata.GOOGLE_PLAY_MARKET_URI),
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val openedMarket = runCatching {
        context.startActivity(marketIntent)
        true
    }.getOrDefault(false)
    if (!openedMarket) {
        openWebFallback(PocketIonAppMetadata.GOOGLE_PLAY_STORE_URL)
    }
}

/**
 * Reusable PocketIon wordmark with custom geometric serif capital `I` (distinct from `l`)
 * and unified screen-reader/UI-test text semantics.
 */
@Composable
fun PocketIonWordmark(
    fontSize: TextUnit = LocalPocketIonStyle.current.typography.titleLarge.fontSize,
    fontWeight: FontWeight = FontWeight.Bold,
    color: Color = LocalPocketIonStyle.current.colors.inkReading,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val stemWidthDp = (fontSize.value * 0.46f).coerceAtLeast(6.8f).dp
    val stemHeightDp = (fontSize.value * 0.72f).coerceAtLeast(10.5f).dp
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.clearAndSetSemantics {
            text = AnnotatedString(PocketIonAppMetadata.DISPLAY_NAME)
        },
    ) {
        Text(
            text = "Pocket",
            style = style.typography.titleLarge.copy(
                fontSize = fontSize,
                fontWeight = fontWeight,
            ),
            color = color,
        )
        Canvas(
            modifier = Modifier
                .padding(horizontal = 0.8.dp)
                .size(width = stemWidthDp, height = stemHeightDp),
        ) {
            val barH = (size.height * 0.145f).coerceAtLeast(1.6f)
            val stemW = (size.width * 0.27f).coerceAtLeast(1.8f)
            val barW = size.width * 0.88f
            val barX = (size.width - barW) / 2f
            val stemX = (size.width - stemW) / 2f
            drawRoundRect(
                color = color,
                topLeft = Offset(barX, 0f),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(1f, 1f),
            )
            drawRect(
                color = color,
                topLeft = Offset(stemX, 0f),
                size = Size(stemW, size.height),
            )
            drawRoundRect(
                color = color,
                topLeft = Offset(barX, size.height - barH),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(1f, 1f),
            )
        }
        Text(
            text = "on",
            style = style.typography.titleLarge.copy(
                fontSize = fontSize,
                fontWeight = fontWeight,
            ),
            color = color,
        )
    }
}

private enum class AboutActiveSheet {
    NONE,
    UPDATE_AVAILABLE,
}

/**
 * PocketIon v2 Android "About" screen (Board `140_Android_关于.html`):
 * - Standard 64dp TopAppBar (`About` / `关于`)
 * - Centered 72×72 r16 brand icon tile, PocketIon wordmark, and dynamic Android OS version line
 * - Android 16 M3 Expressive segmented cards (`2dp` gap, `20/4dp` corners, `40×40dp r12` neutral icon boxes)
 *   for Acknowledgements (MIT Material Icon Theme), Privacy policy, Source on GitHub, Help & support,
 *   plus channel-aware Check for Updates and Features & What's New
 * - App Store 5.2.2 trademark & independence compliance footer (`card-about-copyright`).
 */
@Composable
fun AboutPocketIonScreen(
    coordinator: AntigravityCoreCoordinator,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val latestUpdate by coordinator.latestAppUpdateResult.collectAsStateWithLifecycle()
    val distributionChannel = remember(context) { detectAndroidDistributionChannel(context) }

    var showFeaturesSubpage by rememberSaveable { mutableStateOf(false) }
    var showLicensesSubpage by rememberSaveable { mutableStateOf(false) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var didPerformManualCheck by remember { mutableStateOf(false) }
    var activeSheet by remember { mutableStateOf(AboutActiveSheet.NONE) }
    var sheetUpdateResult by remember { mutableStateOf<AppUpdateCheckResult?>(null) }

    val androidRelease = remember {
        Build.VERSION.RELEASE?.takeIf { it.isNotBlank() } ?: "${Build.VERSION.SDK_INT}"
    }
    val versionSummaryLine = tr(
        "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · Android $androidRelease",
        "版本 ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · Android $androidRelease",
    )
    val versionCopiedMessage = tr(
        "Copied PocketIon v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
        "已复制：PocketIon v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
    )
    val checkFailedMessage = tr(
        "Unable to check for updates. Check your connection.",
        "检查更新失败，请检查网络连接后重试",
    )
    val lang = LocalAppLanguage.current
    val privacyPolicy = tr("the privacy policy", "隐私政策")
    fun openLink(url: String, name: String) = uriHandler.openOrTell(url, name, coordinator)

    if (showFeaturesSubpage) {
        AboutFeaturesScreen(
            openLink = ::openLink,
            onBack = { showFeaturesSubpage = false },
            modifier = modifier,
        )
        return
    }

    if (showLicensesSubpage) {
        OpenSourceLicensesScreen(
            openLink = ::openLink,
            onBack = { showLicensesSubpage = false },
            modifier = modifier,
        )
        return
    }

    BackHandler {
        if (activeSheet != AboutActiveSheet.NONE) {
            activeSheet = AboutActiveSheet.NONE
        } else {
            onBack()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .testTag("screen-about-pocketion"),
            containerColor = colors.canvasObsidian,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                PocketIonTopAppBar(
                    title = tr("About", "关于"),
                    navigationIcon = {
                        AntigravityBackButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("btn-about-back"),
                        )
                    },
                    modifier = Modifier.statusBarsPadding(),
                )
            },
        ) { innerPadding ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .navigationBarsPadding(),
            ) {
                val minViewportHeight = maxHeight
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = minViewportHeight)
                            .padding(horizontal = spacing.s12)
                            .padding(top = spacing.s8, bottom = spacing.s24),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(spacing.s14),
                        ) {
                            // 1. Centered Brand Hero (Board 140: 72×72 r16 icon tile + 22sp bold wordmark + version)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = spacing.s8, bottom = spacing.s6),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(spacing.s10),
                            ) {
                                PocketIonBrandTile(size = UeSpec.Tile.ABOUT.dp, cornerRadius = radii.lg16)
                                PocketIonWordmark(
                                    fontSize = style.typography.titleLarge.fontSize,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.inkReading,
                                )
                                Text(
                                    text = versionSummaryLine,
                                    style = style.typography.bodyMedium,
                                    color = colors.inkSecondary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(radii.sm8))
                                        .clickable {
                                            clipboardManager.setText(
                                                AnnotatedString("PocketIon v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"),
                                            )
                                            scope.launch {
                                                snackbarHostState.currentSnackbarData?.dismiss()
                                                snackbarHostState.showSnackbar(versionCopiedMessage)
                                            }
                                        }
                                        .padding(horizontal = spacing.s10, vertical = spacing.s4)
                                        .testTag("btn-about-copy-version"),
                                )
                            }

                            // 2. Legal, Open-Source Acknowledgements & Links (Board 140 1:1 segmented group)
                            PocketIonSegmentedGroup {
                                PocketIonListRow(
                                    title = tr("Acknowledgements", "开源许可与致谢"),
                                    subtitle = PocketIonLicenseCatalog.summarySubtitle(
                                        platform = OpenSourceLicensePlatform.ANDROID,
                                        lang = lang,
                                    ),
                                    segmentPosition = PocketIonSegmentedPosition.TOP,
                                    showChevron = true,
                                    leadingContent = {
                                        PocketIonLeadingIconBox(
                                            icon = Icons.Rounded.Description,
                                            slot = PocketIonAccentSlot.NEUTRAL,
                                        )
                                    },
                                    onClick = { showLicensesSubpage = true },
                                    modifier = Modifier.testTag("row-about-acknowledgements"),
                                )
                                PocketIonListRow(
                                    title = tr("Privacy policy", "隐私政策"),
                                    segmentPosition = PocketIonSegmentedPosition.MIDDLE,
                                    showChevron = true,
                                    leadingContent = {
                                        PocketIonLeadingIconBox(
                                            icon = Icons.Rounded.Lock,
                                            slot = PocketIonAccentSlot.NEUTRAL,
                                        )
                                    },
                                    onClick = {
                                        openLink(PocketIonAppMetadata.PRIVACY_POLICY_URL, privacyPolicy)
                                    },
                                    modifier = Modifier.testTag("btn-privacy-policy"),
                                )
                                PocketIonListRow(
                                    title = tr("Source on GitHub", "GitHub 开源仓库"),
                                    subtitle = "${PocketIonAppMetadata.GITHUB_OWNER}/${PocketIonAppMetadata.GITHUB_REPO}",
                                    segmentPosition = PocketIonSegmentedPosition.MIDDLE,
                                    showChevron = true,
                                    leadingContent = {
                                        PocketIonLeadingIconBox(
                                            icon = Icons.Rounded.Code,
                                            slot = PocketIonAccentSlot.NEUTRAL,
                                        )
                                    },
                                    onClick = {
                                        openLink(PocketIonAppMetadata.GITHUB_REPO_URL, "GitHub")
                                    },
                                    modifier = Modifier.testTag("btn-github-repo"),
                                )
                                PocketIonListRow(
                                    title = tr("Help & support", "帮助与支持"),
                                    segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                                    showChevron = true,
                                    leadingContent = {
                                        PocketIonLeadingIconBox(
                                            icon = Icons.AutoMirrored.Rounded.Help,
                                            slot = PocketIonAccentSlot.NEUTRAL,
                                        )
                                    },
                                    onClick = {
                                        openLink(PocketIonAppMetadata.SUPPORT_URL, "GitHub")
                                    },
                                    modifier = Modifier.testTag("row-about-support"),
                                )
                            }

                            // 3. App Updates & Features (preserves channel-aware update flow & E2E tags)
                            PocketIonSegmentedGroup {
                                PocketIonListRow(
                                    title = tr("Check for Updates", "版本更新"),
                                    segmentPosition = PocketIonSegmentedPosition.TOP,
                                    showChevron = !isCheckingUpdate,
                                    leadingContent = {
                                        PocketIonLeadingIconBox(
                                            icon = Icons.Rounded.Refresh,
                                            slot = PocketIonAccentSlot.NEUTRAL,
                                        )
                                    },
                                    onClick = {
                                        val cached = latestUpdate
                                        if (cached?.isUpdateAvailable == true && !isCheckingUpdate) {
                                            sheetUpdateResult = cached
                                            activeSheet = AboutActiveSheet.UPDATE_AVAILABLE
                                        } else if (!isCheckingUpdate) {
                                            didPerformManualCheck = true
                                            isCheckingUpdate = true
                                            scope.launch {
                                                try {
                                                    val result = coordinator.checkForAppUpdate(
                                                        currentVersion = BuildConfig.VERSION_NAME,
                                                        channel = distributionChannel,
                                                        forceRefresh = true,
                                                    )
                                                    when (result.status) {
                                                        AppUpdateStatus.UPDATE_AVAILABLE -> {
                                                            sheetUpdateResult = result
                                                            activeSheet = AboutActiveSheet.UPDATE_AVAILABLE
                                                        }
                                                        AppUpdateStatus.UP_TO_DATE -> {
                                                            val msg = if (lang == AppLanguage.ZH_HANS) {
                                                                "当前已是最新版本 v${result.currentVersion}"
                                                            } else {
                                                                "PocketIon v${result.currentVersion} is up to date"
                                                            }
                                                            snackbarHostState.currentSnackbarData?.dismiss()
                                                            snackbarHostState.showSnackbar(msg)
                                                        }
                                                        AppUpdateStatus.FAILED -> {
                                                            snackbarHostState.currentSnackbarData?.dismiss()
                                                            snackbarHostState.showSnackbar(checkFailedMessage)
                                                        }
                                                    }
                                                } catch (c: CancellationException) {
                                                    throw c
                                                } catch (_: Throwable) {
                                                    snackbarHostState.currentSnackbarData?.dismiss()
                                                    snackbarHostState.showSnackbar(checkFailedMessage)
                                                } finally {
                                                    isCheckingUpdate = false
                                                }
                                            }
                                        }
                                    },
                                    trailingContent = {
                                        when {
                                            isCheckingUpdate -> {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                                                ) {
                                                    AntigravityThinSpinner(
                                                        size = style.metrics.progressRingInlineSize,
                                                        strokeWidth = style.metrics.progressRingStrokeWidth,
                                                        tint = colors.slotIonBlue,
                                                    )
                                                    Text(
                                                        text = tr("Checking…", "检查中…"),
                                                        style = style.typography.secondary,
                                                        color = colors.inkSecondary,
                                                    )
                                                }
                                            }
                                            latestUpdate?.isUpdateAvailable == true -> {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(spacing.s6),
                                                ) {
                                                    PocketIonStatusPill(
                                                        text = tr(
                                                            "v${latestUpdate?.latestVersion.orEmpty()}",
                                                            "新版本 v${latestUpdate?.latestVersion.orEmpty()}",
                                                        ),
                                                        slot = PocketIonAccentSlot.ION_BLUE,
                                                    )
                                                    Box(
                                                        modifier = Modifier
                                                            .size(spacing.s6)
                                                            .clip(CircleShape)
                                                            .background(colors.slotIonBlue),
                                                    )
                                                }
                                            }
                                            didPerformManualCheck && latestUpdate?.status == AppUpdateStatus.UP_TO_DATE -> {
                                                Text(
                                                    text = tr("Up to date", "已是最新版本"),
                                                    style = style.typography.secondary,
                                                    color = colors.inkSecondary,
                                                )
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("row-about-check-update"),
                                )
                                PocketIonListRow(
                                    title = tr("Features & What's New", "功能介绍"),
                                    segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                                    showChevron = true,
                                    leadingContent = {
                                        PocketIonLeadingIconBox(
                                            icon = SolidGlyphs.Sparkle,
                                            slot = PocketIonAccentSlot.NEUTRAL,
                                        )
                                    },
                                    onClick = { showFeaturesSubpage = true },
                                    modifier = Modifier.testTag("row-about-features"),
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(spacing.s24))

                        // 4. App Store 5.2.2 Trademark Compliance & Legal Footer (NON-NEGOTIABLE)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = spacing.s8)
                                .testTag("card-about-copyright"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(spacing.s6),
                        ) {
                            Text(
                                text = tr(
                                    "PocketIon is an independent, unofficial third-party companion client and is not affiliated with, endorsed by, or sponsored by Google LLC. \"Google\" and \"Antigravity\" are trademarks of Google LLC.",
                                    "PocketIon 为独立第三方 Antigravity 伴侣客户端，与 Google LLC 无隶属、背书或赞助关系。“Google” 与 “Antigravity” 为 Google LLC 的商标。",
                                ),
                                style = style.typography.secondary,
                                color = colors.inkSecondary,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = PocketIonAppMetadata.COPYRIGHT_NOTICE,
                                style = style.typography.bodySmall,
                                color = colors.inkMuted,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }

        if (activeSheet == AboutActiveSheet.UPDATE_AVAILABLE) {
            (sheetUpdateResult ?: latestUpdate)?.let { result ->
                UpdateAvailableSheet(
                    result = result,
                    channel = distributionChannel,
                    onDismiss = { activeSheet = AboutActiveSheet.NONE },
                )
            }
        }
    }
}

/**
 * Hybrid "Features & What's New" (`功能介绍`) subpage:
 * offline bundled current release highlights + core capabilities overview + full GitHub Releases link.
 */
@Composable
fun AboutFeaturesScreen(
    onBack: () -> Unit,
    openLink: (url: String, name: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val lang = LocalAppLanguage.current

    BackHandler(onBack = onBack)

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen-about-features"),
        containerColor = colors.canvasObsidian,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            PocketIonTopAppBar(
                title = tr("Features & What's New", "功能介绍"),
                navigationIcon = {
                    AntigravityBackButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("btn-features-back"),
                    )
                },
                modifier = Modifier.statusBarsPadding(),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.s12)
                .padding(top = spacing.s8, bottom = spacing.s28),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionGap),
        ) {
            // 1. Current Release Highlights
            PocketIonFeatureCatalog.latestReleases.forEach { release ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(radii.card),
                    color = colors.surfaceElevated,
                ) {
                    Column(
                        modifier = Modifier.padding(spacing.s16),
                        verticalArrangement = Arrangement.spacedBy(spacing.s10),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = release.localizedTitle(lang),
                                style = style.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.inkReading,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = release.date,
                                style = style.typography.mono12,
                                color = colors.inkMuted,
                            )
                        }
                        release.localizedHighlights(lang).forEach { bullet ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Text(
                                    text = "•",
                                    style = style.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                    color = colors.slotIonBlueText,
                                )
                                Text(
                                    text = bullet,
                                    style = style.typography.bodyMedium,
                                    color = colors.inkSecondary,
                                )
                            }
                        }
                    }
                }
            }

            // 2. Core Capabilities Overview
            Column(verticalArrangement = Arrangement.spacedBy(spacing.s8)) {
                Text(
                    text = tr("Key capabilities", "核心能力"),
                    style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(horizontal = spacing.s16),
                )
                PocketIonSegmentedGroup {
                    val capabilities = PocketIonFeatureCatalog.coreCapabilities
                    capabilities.forEachIndexed { index, item ->
                        val pos = PocketIonSegmentedPosition.forIndex(index, capabilities.size)
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = pocketIonSegmentedShape(pos),
                            color = colors.surfaceElevated,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = spacing.s16, vertical = spacing.s14),
                                horizontalArrangement = Arrangement.spacedBy(spacing.s16),
                                verticalAlignment = Alignment.Top,
                            ) {
                                PocketIonLeadingIconBox(
                                    icon = featureIconForKey(item.iconKey),
                                    slot = featureSlotForKey(item.iconKey),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(spacing.s2),
                                ) {
                                    Text(
                                        text = item.localizedTitle(lang),
                                        style = style.typography.rowTitle.copy(fontWeight = FontWeight.Medium),
                                        color = colors.inkReading,
                                    )
                                    Text(
                                        text = item.localizedDescription(lang),
                                        style = style.typography.rowSubtitle,
                                        color = colors.inkSecondary,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Full Release Notes Link
            PocketIonSecondaryButton(
                text = tr("View Full Release Notes on GitHub", "在 GitHub 查看完整更新日志"),
                leadingIcon = Icons.Rounded.OpenInNew,
                onClick = {
                    openLink(PocketIonAppMetadata.GITHUB_RELEASES_URL, "GitHub")
                },
                size = PocketIonButtonSize.REGULAR_48,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("btn-features-github-releases"),
            )
        }
    }
}

private fun featureIconForKey(key: String): ImageVector = when (key) {
    "pairing" -> Icons.Rounded.QrCodeScanner
    "chat" -> Icons.Rounded.VerifiedUser
    "live_activity" -> Icons.Rounded.NotificationsActive
    "diff" -> Icons.Rounded.Code
    "automations" -> SolidGlyphs.Clock
    else -> Icons.Rounded.Star
}

private fun featureSlotForKey(key: String): PocketIonAccentSlot = when (key) {
    "pairing" -> PocketIonAccentSlot.EMERALD
    "chat" -> PocketIonAccentSlot.ION_BLUE
    "live_activity" -> PocketIonAccentSlot.CORAL
    "diff" -> PocketIonAccentSlot.CYAN
    "automations" -> PocketIonAccentSlot.VIOLET
    else -> PocketIonAccentSlot.AMBER
}

/**
 * Categorized "Acknowledgements / Open-Source Licenses" (`开源许可与致谢`) subpage
 * backed by [PocketIonLicenseCatalog] with tap-to-inspect full offline license texts.
 */
@Composable
fun OpenSourceLicensesScreen(
    onBack: () -> Unit,
    openLink: (url: String, name: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val lang = LocalAppLanguage.current

    val sections = remember { PocketIonLicenseCatalog.sectionsFor(OpenSourceLicensePlatform.ANDROID) }
    var selectedNotice by remember { mutableStateOf<OpenSourceLicenseNotice?>(null) }

    BackHandler {
        if (selectedNotice != null) {
            selectedNotice = null
        } else {
            onBack()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .testTag("screen-about-licenses"),
            containerColor = colors.canvasObsidian,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                PocketIonTopAppBar(
                    title = tr("Acknowledgements", "开源许可与致谢"),
                    navigationIcon = {
                        AntigravityBackButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("btn-licenses-back"),
                        )
                    },
                    modifier = Modifier.statusBarsPadding(),
                )
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.s12)
                    .padding(top = spacing.s8, bottom = spacing.s28),
                verticalArrangement = Arrangement.spacedBy(spacing.sectionGap),
            ) {
                Text(
                    text = tr(
                        "PocketIon is built with the open-source projects below. Tap any item to view its copyright notice and full license text.",
                        "PocketIon 基于以下开源项目构建。点击任意条目可查看版权声明与完整许可证文本。",
                    ),
                    style = style.typography.secondary,
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(horizontal = spacing.s4),
                )

                sections.forEach { section ->
                    Column(verticalArrangement = Arrangement.spacedBy(spacing.s8)) {
                        Text(
                            text = section.category.localizedTitle(lang),
                            style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.inkSecondary,
                            modifier = Modifier.padding(horizontal = spacing.s16),
                        )

                        PocketIonSegmentedGroup {
                            section.notices.forEachIndexed { index, notice ->
                                PocketIonListRow(
                                    title = notice.name,
                                    subtitle = notice.localizedSummary(lang),
                                    trailingValue = notice.licenseKind.shortLabel,
                                    segmentPosition = PocketIonSegmentedPosition.forIndex(index, section.notices.size),
                                    showChevron = true,
                                    leadingContent = {
                                        PocketIonLeadingIconBox(
                                            icon = licenseIconForKey(notice.iconKey),
                                            slot = PocketIonAccentSlot.NEUTRAL,
                                        )
                                    },
                                    onClick = { selectedNotice = notice },
                                    modifier = Modifier.testTag("row-license-${notice.id}"),
                                )
                            }
                        }
                    }
                }

                PocketIonSecondaryButton(
                    text = tr("View Full NOTICE on GitHub", "在 GitHub 查看完整 NOTICE"),
                    leadingIcon = Icons.Rounded.OpenInNew,
                    onClick = {
                        openLink(PocketIonAppMetadata.GITHUB_NOTICE_URL, "GitHub")
                    },
                    size = PocketIonButtonSize.REGULAR_48,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("btn-licenses-github-notice"),
                )
            }
        }

        selectedNotice?.let { notice -> LicenseSheet(notice = notice, onDismiss = { selectedNotice = null }) }
    }
}

private fun licenseIconForKey(key: String): ImageVector = when (key) {
    "core" -> Icons.Rounded.Memory
    "async" -> Icons.Rounded.Bolt
    "serialization" -> Icons.Rounded.Code
    "network" -> Icons.Rounded.Public
    "io" -> Icons.Rounded.Storage
    "bridge" -> Icons.Rounded.SyncAlt
    "icons" -> Icons.Rounded.Description
    "diagram" -> Icons.Rounded.AccountTree
    "security" -> Icons.Rounded.VerifiedUser
    "parser" -> Icons.Rounded.WrapText
    "ui" -> Icons.Rounded.Widgets
    "platform" -> Icons.Rounded.Layers
    "camera" -> Icons.Rounded.Videocam
    "crypto" -> Icons.Rounded.Lock
    "qr" -> Icons.Rounded.QrCodeScanner
    "project" -> Icons.Rounded.Gavel
    else -> Icons.Rounded.Description
}
