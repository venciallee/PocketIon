package dev.antigravity.android.ui.pairing

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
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
import androidx.camera.core.Preview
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
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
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
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.ZoomSuggestionOptions
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.PairingScan
import dev.antigravity.shared.model.UeSpec
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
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
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val camera = rememberScannerCamera()

    var link by rememberSaveable { mutableStateOf(initialValue) }
    var isLinkExpanded by rememberSaveable(camera.isAvailable) { mutableStateOf(!camera.isAvailable) }
    var scan by remember { mutableStateOf(PairingScan()) }
    var isAboutLink by remember { mutableStateOf(false) }
    var hasTorch by remember { mutableStateOf(false) }
    var isTorchOn by remember { mutableStateOf(false) }

    // From callbacks that were made earlier: the picker and the camera.
    val latestReachable by rememberUpdatedState(isNetworkReachable)

    fun take(next: PairingScan, fromLink: Boolean) {
        isAboutLink = fromLink
        scan = next
        next.codeToPair?.let { code ->
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onSubmitLink(code)
        }
    }

    val picturePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val next = readCodes(context, uri).fold(
                onSuccess = { scan.reading(it, latestReachable) },
                onFailure = { PairingScan(notice = PairingScan.Notice.PICTURE_UNREADABLE) },
            )
            take(next, fromLink = false)
        }
    }

    PairingScannerPage(
        state = PairingScannerState(
            scan = scan,
            isAboutLink = isAboutLink,
            hasCamera = camera.isAvailable,
            hasTorch = hasTorch,
            isTorchOn = isTorchOn,
            isLinkExpanded = isLinkExpanded,
            link = link,
        ),
        actions = PairingScannerActions(
            onClose = onDismiss,
            onRetry = { take(scan.retrying(isNetworkReachable), isAboutLink) },
            onToggleTorch = { isTorchOn = !isTorchOn },
            onPickPicture = {
                picturePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onToggleLink = { isLinkExpanded = !isLinkExpanded },
            onLinkChange = { link = it },
            onConnect = { take(scan.reading(link, isNetworkReachable), fromLink = true) },
            onOpenSettings = { openAppSettings(context) },
        ),
    ) {
        if (camera.isAllowed) {
            CameraXQrPreviewView(
                isTorchEnabled = isTorchOn,
                onQrDetected = { raw ->
                    // While a code is kept the camera has nothing to add.
                    if (scan.code == null) take(scan.reading(raw, latestReachable), fromLink = false)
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
internal val QrPictureShades = AntigravityDesignTokens.extendedColors(darkTheme = true)
    .let { listOf(it.surfacePopover, it.surfaceCodeBlock) }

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
    val interactionSource = remember { MutableInteractionSource() }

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
            .size(style.metrics.buttonSmallHeight)
            .clip(CircleShape)
            .then(backgroundModifier)
            .antigravityTactilePress(interactionSource = interactionSource)
            .semantics {
                this.contentDescription = contentDescription
                this.role = Role.Button
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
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
    onQrDetected: (String) -> Boolean,
    onCameraUnavailable: (String) -> Unit,
    onCapabilitiesChanged: (currentZoom: Float, maxZoom: Float, hasFlashUnit: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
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

    val latestOnQrDetected by rememberUpdatedState(onQrDetected)
    val latestOnCameraUnavailable by rememberUpdatedState(onCameraUnavailable)
    val latestOnCapabilitiesChanged by rememberUpdatedState(onCapabilitiesChanged)

    fun triggerFocusAndExposure(x: Float, y: Float, showRing: Boolean) {
        val camera = boundCamera ?: return
        if (previewView.width <= 0 || previewView.height <= 0) return
        val point = previewView.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
        )
            .setAutoCancelDuration(1500, TimeUnit.MILLISECONDS)
            .build()
        runCatching { camera.cameraControl.startFocusAndMetering(action) }
        if (showRing) {
            focusRingCenter = Offset(x, y)
            focusRingPulseNonce += 1
        }
    }

    fun applyZoom(targetZoom: Float, isUserInitiated: Boolean = true) {
        val camera = boundCamera ?: return
        if (isUserInitiated) {
            userManuallyAdjustedZoom.set(true)
        }
        val clamped = targetZoom.coerceIn(minZoomRatio, maxZoomRatio)
        currentZoomRatio = clamped
        runCatching { camera.cameraControl.setZoomRatio(clamped) }
        latestOnCapabilitiesChanged(clamped, maxZoomRatio, camera.cameraInfo.hasFlashUnit())
    }

    // Bind CameraX Preview + 1920x1080 ImageAnalysis + ML Kit QR Scanner with Auto-Zoom
    DisposableEffect(lifecycleOwner, previewView) {
        val executor = Executors.newSingleThreadExecutor()
        val isDisposed = AtomicBoolean(false)
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val zoomSuggestionOptions = ZoomSuggestionOptions.Builder { suggestedRatio ->
            if (isDisposed.get() || userManuallyAdjustedZoom.get()) {
                false
            } else {
                val target = computeSuggestedQrZoomRatio(
                    suggestedZoom = suggestedRatio,
                    currentZoom = currentZoomRatio,
                    minZoom = minZoomRatio,
                    maxZoom = maxZoomRatio,
                )
                if (target != null) {
                    mainExecutor.execute {
                        if (!isDisposed.get() && !userManuallyAdjustedZoom.get()) {
                            applyZoom(target, isUserInitiated = false)
                        }
                    }
                    true
                } else {
                    false
                }
            }
        }
            .setMaxSupportedZoomRatio(2.5f)
            .build()
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .setZoomSuggestionOptions(zoomSuggestionOptions)
                .build(),
        )
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        var boundProvider: ProcessCameraProvider? = null

        cameraProviderFuture.addListener(
            {
                if (isDisposed.get()) return@addListener
                runCatching {
                    val provider = cameraProviderFuture.get()
                    boundProvider = provider
                    if (!provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                        latestOnCameraUnavailable("No back camera available on this device.")
                        return@addListener
                    }

                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }

                    val resolutionSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(1920, 1080),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                            ),
                        )
                        .build()

                    val analysis = ImageAnalysis.Builder()
                        .setResolutionSelector(resolutionSelector)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    analysis.setAnalyzer(executor) { imageProxy ->
                        if (isDisposed.get()) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        val mediaImage = imageProxy.image
                        if (mediaImage == null) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        val inputImage = InputImage.fromMediaImage(
                            mediaImage,
                            imageProxy.imageInfo.rotationDegrees,
                        )
                        scanner.process(inputImage)
                            .addOnSuccessListener(mainExecutor) { barcodes ->
                                if (isDisposed.get()) return@addOnSuccessListener
                                for (barcode in barcodes) {
                                    val raw = barcode.rawValue?.trim().orEmpty()
                                    if (raw.isNotEmpty() && latestOnQrDetected(raw)) {
                                        break
                                    }
                                }
                            }
                            .addOnCompleteListener {
                                imageProxy.close()
                            }
                    }

                    provider.unbindAll()
                    val camera = provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis,
                    )
                    boundCamera = camera

                    val zoomState = camera.cameraInfo.zoomState.value
                    val hardwareMin = zoomState?.minZoomRatio ?: 1f
                    val hardwareMax = zoomState?.maxZoomRatio ?: 2f
                    minZoomRatio = maxOf(1f, hardwareMin)
                    maxZoomRatio = minOf(4f, maxOf(minZoomRatio, hardwareMax))
                    currentZoomRatio = (zoomState?.zoomRatio ?: 1f).coerceIn(minZoomRatio, maxZoomRatio)
                    runCatching { camera.cameraControl.setZoomRatio(currentZoomRatio) }
                    latestOnCapabilitiesChanged(
                        currentZoomRatio,
                        maxZoomRatio,
                        camera.cameraInfo.hasFlashUnit(),
                    )
                }.onFailure { err ->
                    latestOnCameraUnavailable(err.message ?: "Unable to start camera preview.")
                }
            },
            mainExecutor,
        )

        onDispose {
            isDisposed.set(true)
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
            runCatching { boundProvider?.unbindAll() }
            boundCamera = null
            runCatching { scanner.close() }
            executor.shutdown()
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
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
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

internal fun computeSuggestedQrZoomRatio(
    suggestedZoom: Float,
    currentZoom: Float,
    minZoom: Float,
    maxZoom: Float,
): Float? {
    val upperBound = minOf(2.5f, maxOf(minZoom, maxZoom))
    val clamped = suggestedZoom.coerceIn(minZoom, upperBound)
    return if (clamped - currentZoom >= 0.12f) clamped else null
}

internal fun nextQuickZoomRatio(currentZoom: Float, maxZoom: Float): Float {
    val safeMax = maxOf(1f, maxZoom)
    return if (currentZoom < 1.75f) minOf(2f, safeMax) else 1f
}

internal fun formatQrZoomLabel(zoom: Float): String {
    val rounded = (zoom * 10f).roundToInt() / 10f
    val nearestInt = rounded.roundToInt()
    return if (abs(rounded - nearestInt.toFloat()) < 0.05f) {
        "${nearestInt}x"
    } else {
        String.format(Locale.US, "%.1fx", rounded)
    }
}
