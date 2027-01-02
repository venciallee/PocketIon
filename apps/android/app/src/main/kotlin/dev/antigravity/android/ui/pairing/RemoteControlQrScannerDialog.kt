package dev.antigravity.android.ui.pairing

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.ZoomSuggestionOptions
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.PairingScan
import dev.antigravity.shared.model.UeSpec
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PAIRING_SCANNER_LOG_TAG = "PairingScanner"

/**
 * Pairs with the QR code Antigravity shows on the computer, from the camera (CameraX and ML Kit), a picture or a pasted
 * link. [PairingScannerPage] draws it, [PairingScan] decides what happens with what was read: a code of ours goes to
 * [onSubmitLink], or is kept until there is a network.
 */
@Composable
fun RemoteControlQrScannerDialog(
    isNetworkReachable: Boolean,
    initialValue: String = "",
    onSubmitLink: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberAntigravityHaptics()
    val scope = rememberCoroutineScope()
    val camera = rememberScannerCamera()

    var link by rememberSaveable { mutableStateOf(initialValue) }
    var isLinkExpanded by rememberSaveable(camera.isAvailable) { mutableStateOf(!camera.isAvailable) }
    var scan by remember { mutableStateOf(PairingScan()) }
    var hasTorch by remember { mutableStateOf(false) }
    var isTorchOn by remember { mutableStateOf(false) }

    // From callbacks that were made earlier: the picker and the camera.
    val latestReachable by rememberUpdatedState(isNetworkReachable)

    /** [isAct]: somebody asked for it with Retry, a link or a picture. The camera sees things by itself. */
    fun take(next: PairingScan, isAct: Boolean) {
        scan = next
        val code = next.codeToPair
        if (code != null) {
            // What is felt is how connecting with it ends.
            onSubmitLink(code)
        } else if (isAct && next.notice != null && next.notice != PairingScan.Notice.NO_NETWORK) {
            // Without a network it was no try: the line only says why it can't work now.
            haptics.failed()
        }
    }

    val picturePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val codes = readCodes(context, uri).getOrNull()
            take(scan.reading(codes, latestReachable), isAct = true)
        }
    }

    PairingScannerPage(
        state = PairingScannerState(
            scan = scan,
            hasCamera = camera.isAvailable,
            hasTorch = hasTorch,
            isTorchOn = isTorchOn,
            isLinkExpanded = isLinkExpanded,
            link = link,
        ),
        actions = PairingScannerActions(
            onClose = onDismiss,
            onRetry = { take(scan.retrying(isNetworkReachable), isAct = true) },
            onToggleTorch = {
                haptics.changed(!isTorchOn)
                isTorchOn = !isTorchOn
            },
            onPickPicture = {
                picturePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onToggleLink = { isLinkExpanded = !isLinkExpanded },
            onLinkChange = { text ->
                if (text != link) scan = scan.editingLink()
                link = text
            },
            onConnect = {
                if (link.isNotBlank()) {
                    take(scan.reading(link, PairingScan.Source.LINK, isNetworkReachable), isAct = true)
                }
            },
            onOpenSettings = { openAppSettings(context) },
        ),
    ) {
        if (camera.isAllowed) {
            CameraXQrPreviewView(
                isTorchEnabled = isTorchOn,
                isScanningActive = scan.code == null,
                onQrDetected = { raw ->
                    // While a code is kept the camera has nothing to add.
                    if (scan.code == null) {
                        take(scan.reading(raw, PairingScan.Source.CAMERA, latestReachable), isAct = false)
                    }
                    scan.code != null
                },
                onCameraUnavailable = { reason ->
                    Log.w(PAIRING_SCANNER_LOG_TAG, "No camera: $reason")
                    camera.onUnavailable()
                    isTorchOn = false
                    hasTorch = false
                },
                onCapabilitiesChanged = { _, _, flashAvailable -> hasTorch = flashAvailable },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Whether there is a camera and we may use it. Until the question is answered the page keeps room for the picture. */
private class ScannerCamera(
    val isAvailable: Boolean,
    val isAllowed: Boolean,
    val onUnavailable: () -> Unit,
)

@Composable
private fun rememberScannerCamera(): ScannerCamera {
    val context = LocalContext.current
    val exists = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    var isAllowed by remember { mutableStateOf(exists && isCameraAllowed(context)) }
    var isAsking by remember { mutableStateOf(exists && !isAllowed) }
    var hasFailed by remember { mutableStateOf(false) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        isAllowed = granted
        isAsking = false
    }
    LaunchedEffect(Unit) {
        if (isAsking) permission.launch(Manifest.permission.CAMERA)
    }
    // Back from the system settings, where it can have been allowed.
    LifecycleResumeEffect(exists) {
        if (exists && !isAsking) isAllowed = isCameraAllowed(context)
        onPauseOrDispose { }
    }
    return ScannerCamera(
        isAvailable = exists && !hasFailed && (isAllowed || isAsking),
        isAllowed = isAllowed && !hasFailed,
        onUnavailable = { hasFailed = true },
    )
}

private fun isCameraAllowed(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private fun openAppSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
        .onFailure { Log.w(PAIRING_SCANNER_LOG_TAG, "Settings didn't open", it) }
}

/** Behind the camera's picture, dark in both themes: the finder on it is white. */
internal val QrPictureShades = listOf(
    AntigravityDesignTokens.CameraGround,
    AntigravityDesignTokens.extendedColors(darkTheme = true).surfaceCodeBlock,
)

/** Four corners and a line that goes up and down while the camera looks. The line stands still with Reduce Motion. */
@Composable
internal fun QrViewfinderReticle(
    animated: Boolean,
    modifier: Modifier = Modifier,
) {
    val scanProgress = if (animated) {
        val transition = rememberInfiniteTransition(label = "qrReticleScanline")
        val value by transition.animateFloat(
            initialValue = 0.22f,
            targetValue = 0.78f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = 2200,
                    easing = AntigravityMotion.EaseInOutEasing,
                ),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "qrReticleScanlineY",
        )
        value
    } else {
        0.5f
    }

    val bracketColor = Color.White.copy(alpha = 0.96f)
    val glowColor = Color.White.copy(alpha = 0.28f)

    androidx.compose.foundation.Canvas(modifier = modifier) {
        val len = 38.dp.toPx()
        val r = 16.dp.toPx()
        val w = size.width
        val h = size.height
        val stroke = Stroke(
            width = UeSpec.Scanner.FINDER_LINE.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        val cornersPath = Path().apply {
            // Top-left
            moveTo(0f, len)
            lineTo(0f, r)
            arcTo(Rect(0f, 0f, r * 2f, r * 2f), 180f, 90f, false)
            lineTo(len, 0f)
            // Top-right
            moveTo(w - len, 0f)
            lineTo(w - r, 0f)
            arcTo(Rect(w - r * 2f, 0f, w, r * 2f), 270f, 90f, false)
            lineTo(w, len)
            // Bottom-right
            moveTo(w, h - len)
            lineTo(w, h - r)
            arcTo(Rect(w - r * 2f, h - r * 2f, w, h), 0f, 90f, false)
            lineTo(w - len, h)
            // Bottom-left
            moveTo(len, h)
            lineTo(r, h)
            arcTo(Rect(0f, h - r * 2f, r * 2f, h), 90f, 90f, false)
            lineTo(0f, h - len)
        }
        drawPath(path = cornersPath, color = bracketColor, style = stroke)

        val insetX = 26.dp.toPx()
        val scanY = h * scanProgress
        drawLine(
            color = glowColor,
            start = Offset(insetX, scanY),
            end = Offset(w - insetX, scanY),
            strokeWidth = 6.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawLine(
            color = bracketColor,
            start = Offset(insetX, scanY),
            end = Offset(w - insetX, scanY),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

/** As the round buttons of the picture pages. */
private val ScannerButtonSize = 44.dp

/** A round glass button on the camera's picture. The picture is dark in both themes, so the button is too. */
@Composable
internal fun QrViewfinderGlassButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = AntigravityDesignTokens.extendedColors(darkTheme = true)
    val glass = AntigravityDesignTokens.glassTokens(darkTheme = true)

    val backgroundModifier = if (active) {
        Modifier.background(colors.monochromeCtaBackground, CircleShape)
    } else {
        Modifier
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(glass.controlTopFill, glass.controlBottomFill),
                ),
                shape = CircleShape,
            )
            .border(style.metrics.dividerThickness, glass.controlBorder, CircleShape)
    }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(ScannerButtonSize)
            .clip(CircleShape)
            .then(backgroundModifier)
            .semantics {
                this.contentDescription = contentDescription
                this.role = Role.Button
            }
            .clickable(
                interactionSource = null,
                indication = ripple(),
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (active) colors.monochromeCtaForeground else Color.White,
            modifier = Modifier.size(style.iconSizes.row),
        )
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraXQrPreviewView(
    isTorchEnabled: Boolean,
    isScanningActive: Boolean,
    onQrDetected: (String) -> Boolean,
    onCameraUnavailable: (String) -> Unit,
    onCapabilitiesChanged: (currentZoom: Float, maxZoom: Float, hasFlashUnit: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current

    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var currentZoomRatio by remember { mutableFloatStateOf(1f) }
    var minZoomRatio by remember { mutableFloatStateOf(1f) }
    var maxZoomRatio by remember { mutableFloatStateOf(2f) }
    var focusRingCenter by remember { mutableStateOf<Offset?>(null) }
    var focusRingPulseNonce by remember { mutableIntStateOf(0) }
    val userManuallyAdjustedZoom = remember { AtomicBoolean(false) }
    val scanningActiveRef = remember { AtomicBoolean(isScanningActive) }
    val zoomCurrentRef = remember { AtomicReference(1f) }
    val zoomMinRef = remember { AtomicReference(1f) }
    val zoomMaxRef = remember { AtomicReference(2f) }
    val lastUserTapTimestampMs = remember { AtomicLong(-1L) }
    val lastAutoFocusTimestampMs = remember { AtomicLong(-1L) }

    scanningActiveRef.set(isScanningActive)

    val latestOnQrDetected by rememberUpdatedState(onQrDetected)
    val latestOnCameraUnavailable by rememberUpdatedState(onCameraUnavailable)
    val latestOnCapabilitiesChanged by rememberUpdatedState(onCapabilitiesChanged)

    fun triggerFocusAndExposure(x: Float, y: Float, showRing: Boolean): Boolean {
        val camera = boundCamera ?: return false
        if (previewView.width <= 0 || previewView.height <= 0) return false
        val point = previewView.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
        )
            .setAutoCancelDuration(QR_FOCUS_AUTO_CANCEL_MS, TimeUnit.MILLISECONDS)
            .build()
        runCatching { camera.cameraControl.startFocusAndMetering(action) }
        if (showRing) {
            lastUserTapTimestampMs.set(SystemClock.elapsedRealtime())
            focusRingCenter = Offset(x, y)
            focusRingPulseNonce += 1
        }
        return true
    }

    fun triggerCenterFocusAndExposure(): Boolean {
        val width = previewView.width
        val height = previewView.height
        if (width <= 0 || height <= 0) return false
        val triggered = triggerFocusAndExposure(width / 2f, height / 2f, showRing = false)
        if (triggered) {
            lastAutoFocusTimestampMs.set(SystemClock.elapsedRealtime())
        }
        return triggered
    }

    fun applyZoom(targetZoom: Float, isUserInitiated: Boolean = true) {
        val camera = boundCamera ?: return
        if (isUserInitiated) {
            userManuallyAdjustedZoom.set(true)
        }
        val minBound = if (isUserInitiated) minZoomRatio else maxOf(QR_AUTO_ZOOM_MIN_RATIO, minZoomRatio)
        val clamped = targetZoom.coerceIn(minBound, maxZoomRatio)
        currentZoomRatio = clamped
        zoomCurrentRef.set(clamped)
        runCatching { camera.cameraControl.setZoomRatio(clamped) }
        latestOnCapabilitiesChanged(clamped, maxZoomRatio, camera.cameraInfo.hasFlashUnit())
    }

    // Bind CameraX Preview + 4:3 high-res ImageAnalysis (with ViewPort) + ML Kit QR Scanner with bidirectional auto-zoom
    DisposableEffect(lifecycleOwner, previewView) {
        val executor = Executors.newSingleThreadExecutor()
        val isDisposed = AtomicBoolean(false)
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val zoomSuggestionOptions = ZoomSuggestionOptions.Builder { suggestedRatio ->
            if (isDisposed.get() || userManuallyAdjustedZoom.get() || !scanningActiveRef.get()) {
                false
            } else {
                val target = computeSuggestedQrZoomRatio(
                    suggestedZoom = suggestedRatio,
                    currentZoom = zoomCurrentRef.get(),
                    minZoom = zoomMinRef.get(),
                    maxZoom = zoomMaxRef.get(),
                )
                if (target != null) {
                    zoomCurrentRef.set(target)
                    mainExecutor.execute {
                        if (!isDisposed.get() && !userManuallyAdjustedZoom.get() && scanningActiveRef.get()) {
                            applyZoom(target, isUserInitiated = false)
                        }
                    }
                    true
                } else {
                    false
                }
            }
        }
            .setMaxSupportedZoomRatio(QR_AUTO_ZOOM_MAX_RATIO)
            .build()
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .setZoomSuggestionOptions(zoomSuggestionOptions)
                .build(),
        )
        // Dedicated scanner without auto-zoom so center-cropped frames never skew full-frame zoom suggestions.
        val roiScanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build(),
        )
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        var boundProvider: ProcessCameraProvider? = null
        var boundAnalysis: ImageAnalysis? = null

        cameraProviderFuture.addListener(
            {
                if (isDisposed.get()) return@addListener
                // Post onto previewView so its ViewPort and layout bounds are ready before binding UseCaseGroup.
                previewView.post {
                    if (isDisposed.get()) return@post
                    runCatching {
                        val provider = cameraProviderFuture.get()
                        boundProvider = provider
                        if (!provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                            latestOnCameraUnavailable("No back camera available on this device.")
                            return@post
                        }

                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }

                        val resolutionSelector = ResolutionSelector.Builder()
                            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(1920, 1440),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                ),
                            )
                            .build()

                        val analysis = ImageAnalysis.Builder()
                            .setResolutionSelector(resolutionSelector)
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                        boundAnalysis = analysis

                        var framesSinceLastRoi = 0
                        var lastRoiRunMs = -1L

                        analysis.setAnalyzer(executor) { imageProxy ->
                            try {
                                if (isDisposed.get() || !scanningActiveRef.get()) return@setAnalyzer
                                val mediaImage = imageProxy.image ?: return@setAnalyzer
                                val rotationDegrees = imageProxy.imageInfo.rotationDegrees
                                val inputImage = InputImage.fromMediaImage(mediaImage, rotationDegrees)
                                val fullBarcodes = awaitBarcodeScan(scanner, inputImage)
                                val fullValues = extractNonEmptyQrValues(fullBarcodes)
                                if (fullValues.isNotEmpty()) {
                                    framesSinceLastRoi = 0
                                    dispatchQrValues(mainExecutor, isDisposed, fullValues) { latestOnQrDetected(it) }
                                    return@setAnalyzer
                                }

                                framesSinceLastRoi += 1
                                val nowMs = SystemClock.elapsedRealtime()
                                if (
                                    !isDisposed.get() &&
                                    scanningActiveRef.get() &&
                                    shouldRunQrCenterRoiFallback(
                                        framesSinceLastRoi = framesSinceLastRoi,
                                        nowMs = nowMs,
                                        lastRoiRunMs = lastRoiRunMs,
                                    )
                                ) {
                                    framesSinceLastRoi = 0
                                    lastRoiRunMs = nowMs
                                    val roiValues = decodeCenterRoiQrValues(
                                        imageProxy = imageProxy,
                                        rotationDegrees = rotationDegrees,
                                        roiScanner = roiScanner,
                                        isDisposed = isDisposed,
                                    )
                                    if (roiValues.isNotEmpty()) {
                                        dispatchQrValues(mainExecutor, isDisposed, roiValues) { latestOnQrDetected(it) }
                                    }
                                }
                            } catch (error: OutOfMemoryError) {
                                Log.w(PAIRING_SCANNER_LOG_TAG, "QR frame analysis skipped: low memory", error)
                            } catch (error: Exception) {
                                Log.w(PAIRING_SCANNER_LOG_TAG, "QR frame analysis failed", error)
                            } finally {
                                imageProxy.close()
                            }
                        }

                        val useCaseGroupBuilder = UseCaseGroup.Builder()
                            .addUseCase(preview)
                            .addUseCase(analysis)
                        previewView.viewPort?.let { useCaseGroupBuilder.setViewPort(it) }

                        provider.unbindAll()
                        val camera = provider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            useCaseGroupBuilder.build(),
                        )
                        boundCamera = camera

                        val zoomState = camera.cameraInfo.zoomState.value
                        val hardwareMin = zoomState?.minZoomRatio?.takeIf { it.isFinite() && it > 0f } ?: 1f
                        val hardwareMax = zoomState?.maxZoomRatio?.takeIf { it.isFinite() && it >= hardwareMin }
                            ?: maxOf(2f, hardwareMin)
                        val autoMinZoom = maxOf(QR_AUTO_ZOOM_MIN_RATIO, hardwareMin)
                        val clampedMaxZoom = minOf(QR_AUTO_ZOOM_MAX_RATIO, maxOf(autoMinZoom, hardwareMax))
                        val initialZoom = (zoomState?.zoomRatio ?: autoMinZoom).coerceIn(autoMinZoom, clampedMaxZoom)
                        minZoomRatio = minOf(hardwareMin, autoMinZoom)
                        maxZoomRatio = clampedMaxZoom
                        currentZoomRatio = initialZoom
                        zoomMinRef.set(minZoomRatio)
                        zoomMaxRef.set(maxZoomRatio)
                        zoomCurrentRef.set(initialZoom)
                        runCatching { camera.cameraControl.setZoomRatio(initialZoom) }
                        latestOnCapabilitiesChanged(
                            currentZoomRatio,
                            maxZoomRatio,
                            camera.cameraInfo.hasFlashUnit(),
                        )

                        // Lock initial AF/AE metering onto the reticle center (helps against bright monitors).
                        if (scanningActiveRef.get() && !triggerCenterFocusAndExposure()) {
                            previewView.post {
                                if (!isDisposed.get() && scanningActiveRef.get()) {
                                    triggerCenterFocusAndExposure()
                                }
                            }
                        }
                    }.onFailure { err ->
                        latestOnCameraUnavailable(err.message ?: "Unable to start camera preview.")
                    }
                }
            },
            mainExecutor,
        )

        onDispose {
            isDisposed.set(true)
            runCatching { boundAnalysis?.clearAnalyzer() }
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
            runCatching { boundProvider?.unbindAll() }
            boundCamera = null
            runCatching {
                executor.execute {
                    runCatching { scanner.close() }
                    runCatching { roiScanner.close() }
                }
            }.onFailure {
                runCatching { scanner.close() }
                runCatching { roiScanner.close() }
            }
            executor.shutdown()
        }
    }

    // Periodic center AF/AE nudge while actively scanning without a recent user tap.
    LaunchedEffect(boundCamera, isScanningActive) {
        if (boundCamera == null || !isScanningActive) return@LaunchedEffect
        while (true) {
            delay(QR_CENTER_AF_POLL_INTERVAL_MS)
            val nowMs = SystemClock.elapsedRealtime()
            if (
                shouldTriggerPeriodicCenterAfAe(
                    isScanningActive = scanningActiveRef.get(),
                    nowMs = nowMs,
                    lastAutoMeteringMs = lastAutoFocusTimestampMs.get(),
                    lastUserTapMs = lastUserTapTimestampMs.get(),
                )
            ) {
                triggerCenterFocusAndExposure()
            }
        }
    }

    // Sync torch state
    LaunchedEffect(boundCamera, isTorchEnabled) {
        val camera = boundCamera ?: return@LaunchedEffect
        if (camera.cameraInfo.hasFlashUnit()) {
            runCatching { camera.cameraControl.enableTorch(isTorchEnabled) }
        }
    }

    // Focus ring scale + fade animation
    val ringScale = remember { Animatable(1.35f) }
    val ringAlpha = remember { Animatable(0f) }
    LaunchedEffect(focusRingPulseNonce) {
        if (focusRingPulseNonce > 0 && focusRingCenter != null) {
            ringScale.snapTo(1.35f)
            ringAlpha.snapTo(1f)
            ringScale.animateTo(1f, animationSpec = tween(durationMillis = 220))
            delay(650L)
            ringAlpha.animateTo(0f, animationSpec = tween(durationMillis = 320))
        }
    }

    Box(
        modifier = modifier
            .pointerInput(boundCamera) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.size >= 2) {
                            val zoomChange = event.calculateZoom()
                            if (zoomChange != 1f) {
                                applyZoom(currentZoomRatio * zoomChange)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(boundCamera) {
                detectTapGestures { offset ->
                    triggerFocusAndExposure(offset.x, offset.y, showRing = true)
                }
            },
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize(),
        )

        val center = focusRingCenter
        if (center != null && ringAlpha.value > 0.01f) {
            val ringSizePx = with(density) { 64.dp.toPx() }
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (center.x - ringSizePx / 2f).roundToInt(),
                            y = (center.y - ringSizePx / 2f).roundToInt(),
                        )
                    }
                    .size(64.dp)
                    .graphicsLayer {
                        scaleX = ringScale.value
                        scaleY = ringScale.value
                        alpha = ringAlpha.value
                    }
                    .border(
                        width = style.iconSizes.strokeWidth,
                        color = colors.slotIonBlue,
                        shape = RoundedCornerShape(style.radii.iconCapsule),
                    ),
            )
        }
    }
}

private suspend fun readCodes(context: Context, picture: Uri): Result<List<String>> = withContext(Dispatchers.IO) {
    try {
        val image = InputImage.fromFilePath(context, picture)
        val options = BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        BarcodeScanning.getClient(options).use { scanner ->
            Result.success(Tasks.await(scanner.process(image)).mapNotNull { it.rawValue })
        }
    } catch (error: IOException) {
        pictureNotRead(error)
    } catch (error: ExecutionException) {
        pictureNotRead(error)
    } catch (error: SecurityException) {
        pictureNotRead(error)
    }
}

private fun pictureNotRead(error: Exception): Result<List<String>> {
    Log.w(PAIRING_SCANNER_LOG_TAG, "Picture not read", error)
    return Result.failure(error)
}

internal const val QR_AUTO_ZOOM_MIN_RATIO = 1.0f
internal const val QR_AUTO_ZOOM_MAX_RATIO = 4.0f
internal const val QR_AUTO_ZOOM_DEADBAND = 0.12f
private const val QR_AUTO_ZOOM_RESET_EPSILON = 0.05f

internal const val QR_ROI_CROP_FRACTION = 0.55f
internal const val QR_ROI_MIN_EDGE_PX = 240
internal const val QR_ROI_FALLBACK_MIN_INTERVAL_MS = 250L
internal const val QR_ROI_FALLBACK_FRAME_STRIDE = 3

internal const val QR_FOCUS_AUTO_CANCEL_MS = 2500L
internal const val QR_CENTER_AF_PERIOD_MS = 3500L
internal const val QR_USER_TAP_AF_COOLDOWN_MS = 5000L
private const val QR_CENTER_AF_POLL_INTERVAL_MS = 500L
private const val QR_SCANNER_TASK_TIMEOUT_MS = 3000L

internal data class QrCropRect(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
) {
    val right: Int get() = left + width
    val bottom: Int get() = top + height
}

internal fun computeSuggestedQrZoomRatio(
    suggestedZoom: Float,
    currentZoom: Float,
    minZoom: Float,
    maxZoom: Float,
): Float? {
    if (!suggestedZoom.isFinite() || !currentZoom.isFinite()) return null
    val minAutoZoom = maxOf(QR_AUTO_ZOOM_MIN_RATIO, minZoom)
    val upperBound = minOf(QR_AUTO_ZOOM_MAX_RATIO, maxOf(minAutoZoom, maxZoom))
    val clamped = suggestedZoom.coerceIn(minAutoZoom, upperBound)
    val isResetRequest = suggestedZoom <= minAutoZoom + QR_AUTO_ZOOM_RESET_EPSILON &&
        currentZoom > minAutoZoom + QR_AUTO_ZOOM_RESET_EPSILON
    if (isResetRequest) return minAutoZoom
    return if (abs(clamped - currentZoom) >= QR_AUTO_ZOOM_DEADBAND) clamped else null
}

internal fun computeQrCenterRoiCropRect(
    imageWidth: Int,
    imageHeight: Int,
    cropLeft: Int = 0,
    cropTop: Int = 0,
    cropRight: Int = imageWidth,
    cropBottom: Int = imageHeight,
    roiFraction: Float = QR_ROI_CROP_FRACTION,
): QrCropRect? {
    if (imageWidth <= 0 || imageHeight <= 0) return null
    val fraction = roiFraction.takeIf { it.isFinite() }?.coerceIn(0.1f, 1.0f) ?: QR_ROI_CROP_FRACTION

    val safeLeft = cropLeft.coerceIn(0, imageWidth)
    val safeTop = cropTop.coerceIn(0, imageHeight)
    val safeRight = cropRight.coerceIn(0, imageWidth)
    val safeBottom = cropBottom.coerceIn(0, imageHeight)

    val baseLeft: Int
    val baseTop: Int
    val baseWidth: Int
    val baseHeight: Int
    if (safeRight > safeLeft && safeBottom > safeTop) {
        baseLeft = safeLeft
        baseTop = safeTop
        baseWidth = safeRight - safeLeft
        baseHeight = safeBottom - safeTop
    } else {
        baseLeft = 0
        baseTop = 0
        baseWidth = imageWidth
        baseHeight = imageHeight
    }

    val targetWidth = maxOf(
        (baseWidth * fraction).roundToInt(),
        minOf(baseWidth, QR_ROI_MIN_EDGE_PX),
    ).coerceIn(1, baseWidth)
    val targetHeight = maxOf(
        (baseHeight * fraction).roundToInt(),
        minOf(baseHeight, QR_ROI_MIN_EDGE_PX),
    ).coerceIn(1, baseHeight)

    val left = (baseLeft + (baseWidth - targetWidth) / 2).coerceIn(0, imageWidth - targetWidth)
    val top = (baseTop + (baseHeight - targetHeight) / 2).coerceIn(0, imageHeight - targetHeight)
    return QrCropRect(left = left, top = top, width = targetWidth, height = targetHeight)
}

internal fun shouldRunQrCenterRoiFallback(
    framesSinceLastRoi: Int,
    nowMs: Long,
    lastRoiRunMs: Long,
    frameStride: Int = QR_ROI_FALLBACK_FRAME_STRIDE,
    minIntervalMs: Long = QR_ROI_FALLBACK_MIN_INTERVAL_MS,
): Boolean {
    if (framesSinceLastRoi < frameStride.coerceAtLeast(1)) return false
    if (lastRoiRunMs < 0L) return true
    return (nowMs - lastRoiRunMs) >= minIntervalMs.coerceAtLeast(0L)
}

internal fun shouldTriggerPeriodicCenterAfAe(
    isScanningActive: Boolean,
    nowMs: Long,
    lastAutoMeteringMs: Long,
    lastUserTapMs: Long,
    periodMs: Long = QR_CENTER_AF_PERIOD_MS,
    userTapCooldownMs: Long = QR_USER_TAP_AF_COOLDOWN_MS,
): Boolean {
    if (!isScanningActive) return false
    if (lastUserTapMs >= 0L && (nowMs - lastUserTapMs) < userTapCooldownMs) return false
    if (lastAutoMeteringMs < 0L) return true
    return (nowMs - lastAutoMeteringMs) >= periodMs
}

private fun awaitBarcodeScan(scanner: BarcodeScanner, inputImage: InputImage): List<Barcode> = try {
    Tasks.await(scanner.process(inputImage), QR_SCANNER_TASK_TIMEOUT_MS, TimeUnit.MILLISECONDS)
} catch (_: InterruptedException) {
    Thread.currentThread().interrupt()
    emptyList()
} catch (_: TimeoutException) {
    Log.w(PAIRING_SCANNER_LOG_TAG, "QR scan timed out")
    emptyList()
} catch (error: ExecutionException) {
    Log.w(PAIRING_SCANNER_LOG_TAG, "QR scan failed", error)
    emptyList()
}

private fun extractNonEmptyQrValues(barcodes: List<Barcode>): List<String> =
    barcodes.mapNotNull { it.rawValue?.trim()?.takeIf(String::isNotEmpty) }

private fun dispatchQrValues(
    mainExecutor: java.util.concurrent.Executor,
    isDisposed: AtomicBoolean,
    values: List<String>,
    onQrDetected: (String) -> Boolean,
) {
    mainExecutor.execute {
        if (isDisposed.get()) return@execute
        for (raw in values) {
            if (onQrDetected(raw)) break
        }
    }
}

private fun decodeCenterRoiQrValues(
    imageProxy: ImageProxy,
    rotationDegrees: Int,
    roiScanner: BarcodeScanner,
    isDisposed: AtomicBoolean,
): List<String> {
    if (isDisposed.get()) return emptyList()
    val cropRect = imageProxy.cropRect
    computeQrCenterRoiCropRect(
        imageWidth = imageProxy.width,
        imageHeight = imageProxy.height,
        cropLeft = cropRect.left,
        cropTop = cropRect.top,
        cropRight = cropRect.right,
        cropBottom = cropRect.bottom,
    ) ?: return emptyList()

    var fullBitmap: Bitmap? = null
    var croppedBitmap: Bitmap? = null
    var taskTimedOut = false
    return try {
        fullBitmap = imageProxy.toBitmap()
        if (isDisposed.get()) return emptyList()
        val safeRoi = computeQrCenterRoiCropRect(
            imageWidth = fullBitmap.width,
            imageHeight = fullBitmap.height,
            cropLeft = cropRect.left,
            cropTop = cropRect.top,
            cropRight = cropRect.right,
            cropBottom = cropRect.bottom,
        ) ?: return emptyList()
        croppedBitmap = Bitmap.createBitmap(
            fullBitmap,
            safeRoi.left,
            safeRoi.top,
            safeRoi.width,
            safeRoi.height,
        )
        if (isDisposed.get()) return emptyList()
        val roiInput = InputImage.fromBitmap(croppedBitmap, rotationDegrees)
        val barcodes = Tasks.await(
            roiScanner.process(roiInput),
            QR_SCANNER_TASK_TIMEOUT_MS,
            TimeUnit.MILLISECONDS,
        )
        extractNonEmptyQrValues(barcodes)
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        emptyList()
    } catch (_: TimeoutException) {
        taskTimedOut = true
        Log.w(PAIRING_SCANNER_LOG_TAG, "QR center-crop scan timed out")
        emptyList()
    } catch (error: OutOfMemoryError) {
        Log.w(PAIRING_SCANNER_LOG_TAG, "Skipping QR center-crop fallback: low memory", error)
        emptyList()
    } catch (error: IllegalArgumentException) {
        Log.w(PAIRING_SCANNER_LOG_TAG, "Skipping QR center-crop fallback: invalid crop", error)
        emptyList()
    } catch (error: Exception) {
        Log.w(PAIRING_SCANNER_LOG_TAG, "QR center-crop fallback failed", error)
        emptyList()
    } finally {
        if (!taskTimedOut && croppedBitmap != null && croppedBitmap !== fullBitmap && !croppedBitmap.isRecycled) {
            croppedBitmap.recycle()
        }
        if (fullBitmap != null && !(taskTimedOut && fullBitmap === croppedBitmap) && !fullBitmap.isRecycled) {
            fullBitmap.recycle()
        }
    }
}
