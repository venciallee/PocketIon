package dev.antigravity.android.ui.pairing

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.BuildConfig
import dev.antigravity.android.R
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.AntigravityBrandIconBadge
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.antigravityColors
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppDistributionChannel
import dev.antigravity.shared.model.AppUpdateCheckResult
import dev.antigravity.shared.model.AppUpdateStatus
import dev.antigravity.shared.model.PocketIonAppMetadata
import dev.antigravity.shared.model.PocketIonFeatureCatalog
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

private fun openPlayStoreListing(context: Context, openWebFallback: (String) -> Unit) {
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
    fontSize: TextUnit = 22.sp,
    fontWeight: FontWeight = FontWeight.Bold,
    color: Color = MaterialTheme.antigravityColors.inkReading,
    modifier: Modifier = Modifier,
) {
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
            style = MaterialTheme.typography.titleLarge.copy(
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
            style = MaterialTheme.typography.titleLarge.copy(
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
    RATE_FALLBACK,
}

/**
 * WeChat-inspired "About PocketIon" screen (`关于 PocketIon`):
 * centered brand hero + Rate PocketIon / Features & What's New / Check for Updates
 * + bottom-aligned Privacy Policy, GitHub, and independent third-party disclaimer footer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutPocketIonScreen(
    coordinator: AntigravityCoreCoordinator,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val latestUpdate by coordinator.latestAppUpdateResult.collectAsStateWithLifecycle()
    val distributionChannel = remember(context) { detectAndroidDistributionChannel(context) }

    var showFeaturesSubpage by rememberSaveable { mutableStateOf(false) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var didPerformManualCheck by remember { mutableStateOf(false) }
    var activeSheet by remember { mutableStateOf(AboutActiveSheet.NONE) }
    var sheetUpdateResult by remember { mutableStateOf<AppUpdateCheckResult?>(null) }

    val versionCopiedMessage = tr(
        "Copied PocketIon v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
        "已复制：PocketIon v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
    )
    val checkFailedMessage = tr(
        "Unable to check for updates. Check your connection.",
        "检查更新失败，请检查网络连接后重试",
    )
    val lang = LocalAppLanguage.current

    if (showFeaturesSubpage) {
        AboutFeaturesScreen(
            onBack = { showFeaturesSubpage = false },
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
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {},
                    navigationIcon = {
                        AntigravityBackButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("btn-about-back"),
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = colors.canvasObsidian,
                        scrolledContainerColor = colors.surfaceObsidian,
                        navigationIconContentColor = colors.inkReading,
                    ),
                )
            },
        ) { innerPadding ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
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
                            .padding(horizontal = 20.dp)
                            .padding(top = 12.dp, bottom = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                // 1. Centered Brand Hero
                Spacer(modifier = Modifier.height(10.dp))
                AntigravityBrandIconBadge(
                    iconResId = R.drawable.ic_brand_badge,
                    size = 76.dp,
                    cornerRadius = 18.dp,
                    surfaceColor = colors.surfaceCard,
                    borderColor = colors.cardBorder,
                )
                Spacer(modifier = Modifier.height(14.dp))
                PocketIonWordmark(
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.inkReading,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = colors.inkSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            clipboardManager.setText(
                                AnnotatedString("PocketIon v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"),
                            )
                            scope.launch {
                                snackbarHostState.currentSnackbarData?.dismiss()
                                snackbarHostState.showSnackbar(versionCopiedMessage)
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("btn-about-copy-version"),
                )

                Spacer(modifier = Modifier.height(28.dp))

                // 2. Grouped Action List (Rate / Features / Check for Updates)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = colors.surfaceCard,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        AboutActionRow(
                            title = tr("Rate PocketIon", "去评分"),
                            testTag = "row-about-rate",
                            onClick = {
                                if (distributionChannel == AppDistributionChannel.ANDROID_GOOGLE_PLAY) {
                                    openPlayStoreListing(context) { url ->
                                        runCatching { uriHandler.openUri(url) }
                                    }
                                } else {
                                    activeSheet = AboutActiveSheet.RATE_FALLBACK
                                }
                            },
                            trailing = {
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.inkMuted,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(start = 16.dp),
                            color = colors.subtleDivider,
                        )

                        AboutActionRow(
                            title = tr("Features & What's New", "功能介绍"),
                            testTag = "row-about-features",
                            onClick = { showFeaturesSubpage = true },
                            trailing = {
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.inkMuted,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(start = 16.dp),
                            color = colors.subtleDivider,
                        )

                        AboutActionRow(
                            title = tr("Check for Updates", "版本更新"),
                            testTag = "row-about-check-update",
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
                                                    val msg = if (lang == dev.antigravity.shared.model.AppLanguage.ZH_HANS) {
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
                            trailing = {
                                when {
                                    isCheckingUpdate -> {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(15.dp),
                                                strokeWidth = 2.dp,
                                                color = colors.accentPeriwinkle,
                                            )
                                            Text(
                                                text = tr("Checking…", "检查中…"),
                                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                                color = colors.inkSecondary,
                                            )
                                        }
                                    }
                                    latestUpdate?.isUpdateAvailable == true -> {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = colors.accentPeriwinkle.copy(alpha = 0.14f),
                                            ) {
                                                Text(
                                                    text = tr(
                                                        "v${latestUpdate?.latestVersion.orEmpty()}",
                                                        "新版本 v${latestUpdate?.latestVersion.orEmpty()}",
                                                    ),
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                    color = colors.accentPeriwinkle,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .size(7.dp)
                                                    .clip(CircleShape)
                                                    .background(colors.accentPeriwinkle),
                                            )
                                            Icon(
                                                imageVector = Icons.Rounded.ChevronRight,
                                                contentDescription = null,
                                                tint = colors.inkMuted,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                    didPerformManualCheck && latestUpdate?.status == AppUpdateStatus.UP_TO_DATE -> {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = tr("Up to date", "已是最新版本"),
                                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                                color = colors.inkSecondary,
                                            )
                                            Icon(
                                                imageVector = Icons.Rounded.ChevronRight,
                                                contentDescription = null,
                                                tint = colors.inkMuted,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                    else -> {
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = colors.inkMuted,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
                        }

                        Spacer(modifier = Modifier.height(32.dp))

                        // 3. Bottom Compliance & Legal Footer
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("card-about-copyright"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = tr("Privacy Policy", "隐私政策"),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.accentPeriwinkle,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    runCatching { uriHandler.openUri(PocketIonAppMetadata.PRIVACY_POLICY_URL) }
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                .testTag("btn-privacy-policy"),
                        )
                        Text(
                            text = "|",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.subtleDivider,
                        )
                        Text(
                            text = tr("Open Source (MIT)", "GitHub 开源仓库"),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.accentPeriwinkle,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    runCatching { uriHandler.openUri(PocketIonAppMetadata.GITHUB_REPO_URL) }
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                .testTag("btn-github-repo"),
                        )
                    }

                    Text(
                        text = tr(
                            "PocketIon is an independent, unofficial third-party companion client and is not affiliated with, endorsed by, or sponsored by Google LLC. \"Google\" and \"Antigravity\" are trademarks of Google LLC.",
                            "PocketIon 为独立第三方 Antigravity 伴侣客户端，与 Google LLC 无隶属、背书或赞助关系。“Google” 与 “Antigravity” 为 Google LLC 的商标。",
                        ),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                        color = colors.inkMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )

                    Text(
                        text = PocketIonAppMetadata.COPYRIGHT_NOTICE,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = colors.inkMuted.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center,
                    )
                }
                    }
                }
            }
        }

        // Bottom Sheet: Update Available
        if (activeSheet == AboutActiveSheet.UPDATE_AVAILABLE) {
            val result = sheetUpdateResult ?: latestUpdate
            if (result != null) {
                AntigravityMaterialSheetContainer(
                    onDismiss = { activeSheet = AboutActiveSheet.NONE },
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .padding(top = 6.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            AntigravityBrandIconBadge(
                                iconResId = R.drawable.ic_brand_badge,
                                size = 48.dp,
                                cornerRadius = 12.dp,
                                surfaceColor = colors.surfaceCard,
                                borderColor = colors.cardBorder,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = tr(
                                        "Update Available · v${result.latestVersion.orEmpty()}",
                                        "发现新版本 v${result.latestVersion.orEmpty()}",
                                    ),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = 17.5.sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = colors.inkReading,
                                )
                                val datePart = result.releaseDate?.let { " · $it" }.orEmpty()
                                Text(
                                    text = tr(
                                        "Current v${result.currentVersion}$datePart",
                                        "当前版本 v${result.currentVersion}$datePart",
                                    ),
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                    color = colors.inkSecondary,
                                )
                            }
                        }

                        if (result.releaseHighlights.isNotEmpty()) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = colors.surfaceElevated,
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = tr("RELEASE HIGHLIGHTS", "本次更新内容"),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = colors.inkMuted,
                                    )
                                    result.releaseHighlights.forEach { bullet ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(
                                                text = "•",
                                                color = colors.accentPeriwinkle,
                                                fontWeight = FontWeight.Bold,
                                            )
                                            Text(
                                                text = bullet,
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontSize = 13.5.sp,
                                                    lineHeight = 19.sp,
                                                ),
                                                color = colors.inkReading,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        val isPlayChannel = distributionChannel == AppDistributionChannel.ANDROID_GOOGLE_PLAY
                        val targetUrl = result.downloadUrl
                            ?: result.releasePageUrl
                            ?: PocketIonAppMetadata.GITHUB_RELEASES_URL

                        Button(
                            onClick = {
                                activeSheet = AboutActiveSheet.NONE
                                if (isPlayChannel) {
                                    openPlayStoreListing(context) { url ->
                                        runCatching { uriHandler.openUri(url) }
                                    }
                                } else {
                                    runCatching { uriHandler.openUri(targetUrl) }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("btn-about-open-update"),
                            shape = RoundedCornerShape(100.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accentCobaltCta,
                                contentColor = Color.White,
                            ),
                        ) {
                            Text(
                                text = if (isPlayChannel) {
                                    tr("Update on Google Play", "前往 Google Play 更新")
                                } else if (targetUrl.endsWith(".apk", ignoreCase = true)) {
                                    tr("Download Signed APK", "下载新版签名 APK")
                                } else {
                                    tr("Open Release on GitHub", "前往 GitHub 查看新版")
                                },
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }

                        TextButton(
                            onClick = { activeSheet = AboutActiveSheet.NONE },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn-about-dismiss-update"),
                        ) {
                            Text(
                                text = tr("Later", "暂不更新"),
                                color = colors.inkSecondary,
                            )
                        }
                    }
                }
            }
        }

        // Bottom Sheet: Rate Fallback for Sideload APK builds
        if (activeSheet == AboutActiveSheet.RATE_FALLBACK) {
            AntigravityMaterialSheetContainer(
                onDismiss = { activeSheet = AboutActiveSheet.NONE },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(top = 8.dp, bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AntigravityBrandIconBadge(
                        iconResId = R.drawable.ic_brand_badge,
                        size = 52.dp,
                        cornerRadius = 13.dp,
                        surfaceColor = colors.surfaceCard,
                        borderColor = colors.cardBorder,
                    )
                    Text(
                        text = tr("Enjoying PocketIon?", "喜欢 PocketIon 吗？"),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = colors.inkReading,
                    )
                    Text(
                        text = tr(
                            "This build was installed outside Google Play. You can support PocketIon with a Star on GitHub or open the Google Play listing.",
                            "当前安装包来自开源渠道（非 Google Play）。欢迎前往 GitHub 点亮 Star 支持项目，或直接打开 Google Play 商店页面。",
                        ),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
                        color = colors.inkSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Button(
                        onClick = {
                            activeSheet = AboutActiveSheet.NONE
                            runCatching { uriHandler.openUri(PocketIonAppMetadata.GITHUB_REPO_URL) }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("btn-about-rate-github"),
                        shape = RoundedCornerShape(100.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentCobaltCta,
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = tr("Star PocketIon on GitHub", "前往 GitHub 点亮 Star"),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            activeSheet = AboutActiveSheet.NONE
                            openPlayStoreListing(context) { url ->
                                runCatching { uriHandler.openUri(url) }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .testTag("btn-about-rate-play"),
                        shape = RoundedCornerShape(100.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colors.accentPeriwinkle.copy(alpha = 0.14f),
                            contentColor = colors.accentPeriwinkle,
                        ),
                    ) {
                        Text(
                            text = tr("Open Google Play Listing", "打开 Google Play 商店"),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutActionRow(
    title: String,
    testTag: String,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit,
) {
    val colors = MaterialTheme.antigravityColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 54.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = colors.inkReading,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

/**
 * Hybrid "Features & What's New" (`功能介绍`) subpage:
 * offline bundled current release highlights + core capabilities overview + full GitHub Releases link.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutFeaturesScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val lang = LocalAppLanguage.current
    val uriHandler = LocalUriHandler.current
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    BackHandler(onBack = onBack)

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .testTag("screen-about-features"),
        containerColor = colors.canvasObsidian,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = tr("Features & What's New", "功能介绍"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    AntigravityBackButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("btn-features-back"),
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.canvasObsidian,
                    scrolledContainerColor = colors.surfaceObsidian,
                    navigationIconContentColor = colors.inkReading,
                    titleContentColor = colors.inkReading,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. Current Release Highlights
            PocketIonFeatureCatalog.latestReleases.forEach { release ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = colors.surfaceCard,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = release.localizedTitle(lang),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = colors.inkReading,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = release.date,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 12.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = colors.inkMuted,
                            )
                        }
                        release.localizedHighlights(lang).forEach { bullet ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Text(
                                    text = "•",
                                    color = colors.accentPeriwinkle,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = bullet,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 14.sp,
                                        lineHeight = 20.sp,
                                    ),
                                    color = colors.inkSecondary,
                                )
                            }
                        }
                    }
                }
            }

            // 2. Core Capabilities Overview
            Text(
                text = tr("KEY CAPABILITIES", "核心能力"),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                ),
                color = colors.inkMuted,
                modifier = Modifier.padding(top = 4.dp, start = 2.dp),
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = colors.surfaceCard,
                border = BorderStroke(1.dp, colors.cardBorder),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    PocketIonFeatureCatalog.coreCapabilities.forEachIndexed { index, item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.accentPeriwinkle.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = featureIconForKey(item.iconKey),
                                    contentDescription = null,
                                    tint = colors.accentPeriwinkle,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = item.localizedTitle(lang),
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = colors.inkReading,
                                )
                                Text(
                                    text = item.localizedDescription(lang),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 13.5.sp,
                                        lineHeight = 19.sp,
                                    ),
                                    color = colors.inkSecondary,
                                )
                            }
                        }
                        if (index < PocketIonFeatureCatalog.coreCapabilities.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 62.dp),
                                color = colors.subtleDivider,
                            )
                        }
                    }
                }
            }

            // 3. Full Release Notes Link
            FilledTonalButton(
                onClick = {
                    runCatching { uriHandler.openUri(PocketIonAppMetadata.GITHUB_RELEASES_URL) }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("btn-features-github-releases"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = colors.accentPeriwinkle.copy(alpha = 0.13f),
                    contentColor = colors.accentPeriwinkle,
                ),
            ) {
                Text(
                    text = tr("View Full Release Notes on GitHub", "在 GitHub 查看完整更新日志"),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Rounded.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

private fun featureIconForKey(key: String): ImageVector = when (key) {
    "pairing" -> Icons.Rounded.QrCodeScanner
    "chat" -> Icons.Rounded.VerifiedUser
    "live_activity" -> Icons.Rounded.NotificationsActive
    "diff" -> Icons.Rounded.Code
    "automations" -> Icons.Rounded.Schedule
    else -> Icons.Rounded.Star
}
