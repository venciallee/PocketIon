package dev.antigravity.android.ui.pairing

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.util.Size
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.core.view.doOnLayout
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
                isScanningActive = scan.code == null,
                isTorchEnabled = isTorchOn,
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

/** Non-snapshot zoom bounds/state read in gestures and animations without triggering Compose recomposition. */
private class CameraZoomBounds {
    var currentZoom: Float = 1f
    var minZoom: Float = 1f
    var maxZoom: Float = 2f
    var isAnimating: Boolean = false
}

@OptIn(ExperimentalGetImage::class, ExperimentalCamera2Interop::class)
@Composable
private fun CameraXQrPreviewView(
    isScanningActive: Boolean,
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
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }

    val previewView = remember(context) {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    val zoomBounds = remember { CameraZoomBounds() }
    var focusRingCenter by remember { mutableStateOf<Offset?>(null) }
    var focusRingPulseNonce by remember { mutableIntStateOf(0) }
    val userManuallyAdjustedZoom = remember { AtomicBoolean(false) }
    val isScanningActiveRef = remember { AtomicBoolean(isScanningActive) }
    val isDisposedRef = remember { AtomicBoolean(false) }
    val latestAfState = remember { AtomicInteger(-1) }
    val opticsPolicy = remember { QrScannerFocusZoomPolicy(SystemClock.elapsedRealtime()) }
    var zoomAnimationJob by remember { mutableStateOf<Job?>(null) }

    val latestOnQrDetected by rememberUpdatedState(onQrDetected)
    val latestOnCameraUnavailable by rememberUpdatedState(onCameraUnavailable)
    val latestOnCapabilitiesChanged by rememberUpdatedState(onCapabilitiesChanged)

    LaunchedEffect(isScanningActive) {
        isScanningActiveRef.set(isScanningActive)
        if (isScanningActive) {
            opticsPolicy.reset(SystemClock.elapsedRealtime())
        }
    }

    fun triggerFocusAndExposure(
        x: Float,
        y: Float,
        showRing: Boolean,
        meteringSize: Float = if (showRing) 0.18f else 0.22f,
        autoCancelMs: Long = if (showRing) 2000L else 1500L,
        countFailureTowardBackoff: Boolean = false,
    ) {
        val camera = boundCamera ?: return
        if (previewView.width <= 0 || previewView.height <= 0) return
        if (showRing) {
            opticsPolicy.onManualFocus(SystemClock.elapsedRealtime())
        }
        val point = previewView.meteringPointFactory.createPoint(x, y, meteringSize)
        val action = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
        )
            .setAutoCancelDuration(autoCancelMs, TimeUnit.MILLISECONDS)
            .build()
        runCatching {
            val future = camera.cameraControl.startFocusAndMetering(action)
            future.addListener(
                {
                    if (isDisposedRef.get()) return@addListener
                    val focused = runCatching { future.get().isFocusSuccessful }.getOrDefault(false)
                    if (focused || countFailureTowardBackoff) {
                        opticsPolicy.onFocusCompleted(focused)
                    }
                },
                mainExecutor,
            )
        }
        if (showRing) {
            focusRingCenter = Offset(x, y)
            focusRingPulseNonce += 1
        }
    }

    fun applyZoomImmediate(targetZoom: Float, isUserInitiated: Boolean = true) {
        val camera = boundCamera ?: return
        if (isUserInitiated) {
            userManuallyAdjustedZoom.set(true)
            zoomAnimationJob?.cancel()
            zoomAnimationJob = null
            zoomBounds.isAnimating = false
        }
        val clamped = targetZoom.coerceIn(zoomBounds.minZoom, zoomBounds.maxZoom)
        zoomBounds.currentZoom = clamped
        runCatching { camera.cameraControl.setZoomRatio(clamped) }
        latestOnCapabilitiesChanged(clamped, zoomBounds.maxZoom, camera.cameraInfo.hasFlashUnit())
    }

    fun animateAutoZoomTo(targetZoom: Float) {
        val camera = boundCamera ?: return
        val clampedTarget = targetZoom.coerceIn(zoomBounds.minZoom, zoomBounds.maxZoom)
        val startZoom = zoomBounds.currentZoom
        if (abs(clampedTarget - startZoom) < 0.01f) return
        zoomAnimationJob?.cancel()
        zoomBounds.isAnimating = true
        zoomAnimationJob = scope.launch {
            try {
                var lastDispatched = startZoom
                val animatable = Animatable(startZoom)
                animatable.animateTo(
                    targetValue = clampedTarget,
                    animationSpec = tween(
                        durationMillis = QrScannerOptics.SMOOTH_ZOOM_DURATION_MS,
                        easing = AntigravityMotion.EaseInOutEasing,
                    ),
                ) {
                    if (isDisposedRef.get() || userManuallyAdjustedZoom.get()) {
                        return@animateTo
                    }
                    zoomBounds.currentZoom = value
                    val isFinal = abs(value - clampedTarget) < 0.005f
                    if (isFinal || abs(value - lastDispatched) >= QrScannerOptics.SMOOTH_ZOOM_MIN_DISPATCH_DELTA) {
                        lastDispatched = value
                        runCatching { camera.cameraControl.setZoomRatio(value) }
                    }
                }
                if (!isDisposedRef.get() && !userManuallyAdjustedZoom.get()) {
                    zoomBounds.currentZoom = clampedTarget
                    runCatching { camera.cameraControl.setZoomRatio(clampedTarget) }
                    latestOnCapabilitiesChanged(
                        clampedTarget,
                        zoomBounds.maxZoom,
                        camera.cameraInfo.hasFlashUnit(),
                    )
                }
            } finally {
                zoomBounds.isAnimating = false
            }
        }
    }

    // Bind CameraX Preview + matched 4:3 <=1080p ImageAnalysis + ML Kit QR Scanner with smooth size-aware auto-zoom
    DisposableEffect(lifecycleOwner, previewView) {
        val executor = Executors.newSingleThreadExecutor()
        val isDisposed = AtomicBoolean(false)
        isDisposedRef.set(false)
        latestAfState.set(-1)
        opticsPolicy.reset(SystemClock.elapsedRealtime())
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .enableAllPotentialBarcodes()
                .build(),
        )
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        var boundProvider: ProcessCameraProvider? = null
        var initialFocusRunnable: Runnable? = null
        var boundPreview: Preview? = null
        var boundAnalysis: ImageAnalysis? = null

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

                    previewView.doOnLayout {
                        if (isDisposed.get()) return@doOnLayout
                        runCatching {
                            val session = bindQrCameraSession(
                                provider = provider,
                                lifecycleOwner = lifecycleOwner,
                                previewView = previewView,
                                analysisExecutor = executor,
                                mainExecutor = mainExecutor,
                                scanner = scanner,
                                isDisposed = isDisposed,
                                isScanningActiveRef = isScanningActiveRef,
                                latestAfState = latestAfState,
                                onQrDetected = { raw ->
                                    opticsPolicy.onCodeDecoded()
                                    latestOnQrDetected(raw)
                                },
                                onUndecodedCandidates = { candidates ->
                                    val primary = selectPrimaryUndecodedCandidate(candidates)
                                    when (
                                        val decision = opticsPolicy.evaluateFrame(
                                            nowMs = SystemClock.elapsedRealtime(),
                                            currentZoom = zoomBounds.currentZoom,
                                            minZoom = zoomBounds.minZoom,
                                            maxZoom = zoomBounds.maxZoom,
                                            userManuallyAdjustedZoom = userManuallyAdjustedZoom.get(),
                                            isZoomAnimating = zoomBounds.isAnimating,
                                            afState = latestAfState.get(),
                                            undecodedCandidate = primary,
                                        )
                                    ) {
                                        QrScannerOpticsDecision.None -> Unit
                                        is QrScannerOpticsDecision.AutoZoom -> animateAutoZoomTo(decision.targetZoom)
                                        is QrScannerOpticsDecision.Refocus -> {
                                            if (previewView.width > 0 && previewView.height > 0) {
                                                triggerFocusAndExposure(
                                                    x = previewView.width * decision.normalizedX,
                                                    y = previewView.height * decision.normalizedY,
                                                    showRing = false,
                                                    countFailureTowardBackoff = true,
                                                )
                                            }
                                        }
                                    }
                                },
                            )
                            boundCamera = session.camera
                            boundPreview = session.preview
                            boundAnalysis = session.analysis
                            configureQrCameraOptics(
                                camera = session.camera,
                                zoomBounds = zoomBounds,
                                onCapabilitiesChanged = latestOnCapabilitiesChanged,
                            )
                            opticsPolicy.reset(SystemClock.elapsedRealtime())
                            val focusKickoff = Runnable {
                                if (!isDisposed.get() && isScanningActiveRef.get()) {
                                    triggerFocusAndExposure(
                                        x = previewView.width * 0.5f,
                                        y = previewView.height * 0.5f,
                                        showRing = false,
                                    )
                                }
                            }
                            initialFocusRunnable = focusKickoff
                            previewView.postDelayed(focusKickoff, 150L)
                        }.onFailure { err ->
                            latestOnCameraUnavailable(err.message ?: "Unable to start camera preview.")
                        }
                    }
                }.onFailure { err ->
                    latestOnCameraUnavailable(err.message ?: "Unable to start camera preview.")
                }
            },
            mainExecutor,
        )

        onDispose {
            isDisposed.set(true)
            isDisposedRef.set(true)
            initialFocusRunnable?.let(previewView::removeCallbacks)
            zoomAnimationJob?.cancel()
            zoomAnimationJob = null
            zoomBounds.isAnimating = false
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
            runCatching { boundAnalysis?.clearAnalyzer() }
            runCatching { boundPreview?.surfaceProvider = null }
            runCatching { boundProvider?.unbindAll() }
            boundCamera = null
            boundPreview = null
            boundAnalysis = null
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
                                applyZoomImmediate(zoomBounds.currentZoom * zoomChange, isUserInitiated = true)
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

private data class BoundQrCameraSession(
    val camera: Camera,
    val preview: Preview,
    val analysis: ImageAnalysis,
)

@OptIn(ExperimentalGetImage::class, ExperimentalCamera2Interop::class)
private fun bindQrCameraSession(
    provider: ProcessCameraProvider,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    previewView: PreviewView,
    analysisExecutor: java.util.concurrent.Executor,
    mainExecutor: java.util.concurrent.Executor,
    scanner: com.google.mlkit.vision.barcode.BarcodeScanner,
    isDisposed: AtomicBoolean,
    isScanningActiveRef: AtomicBoolean,
    latestAfState: AtomicInteger,
    onQrDetected: (String) -> Boolean,
    onUndecodedCandidates: (List<UndecodedQrCandidate>) -> Unit,
): BoundQrCameraSession {
    val previewSelector = ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        .build()
    val previewBuilder = Preview.Builder()
        .setResolutionSelector(previewSelector)
    Camera2Interop.Extender(previewBuilder)
        .setCaptureRequestOption(
            CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
            CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF,
        )
        .setSessionCaptureCallback(
            object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    result: TotalCaptureResult,
                ) {
                    result.get(CaptureResult.CONTROL_AF_STATE)?.let(latestAfState::set)
                }
            },
        )
    val preview = previewBuilder.build().also {
        it.surfaceProvider = previewView.surfaceProvider
    }

    val analysisSelector = ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        .setResolutionStrategy(
            ResolutionStrategy(
                Size(1440, 1080),
                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
            ),
        )
        .build()
    val analysis = ImageAnalysis.Builder()
        .setResolutionSelector(analysisSelector)
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .build()

    analysis.setAnalyzer(analysisExecutor) { imageProxy ->
        if (isDisposed.get() || !isScanningActiveRef.get()) {
            imageProxy.close()
            return@setAnalyzer
        }
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return@setAnalyzer
        }
        val rotationDegrees = imageProxy.imageInfo.rotationDegrees
        val sensorWidth = imageProxy.width
        val sensorHeight = imageProxy.height
        val crop = imageProxy.cropRect
        val cropLeft = crop.left
        val cropTop = crop.top
        val cropRight = crop.right
        val cropBottom = crop.bottom
        val inputImage = InputImage.fromMediaImage(mediaImage, rotationDegrees)
        scanner.process(inputImage)
            .addOnSuccessListener(mainExecutor) { barcodes ->
                if (isDisposed.get() || !isScanningActiveRef.get()) return@addOnSuccessListener
                var decodedAny = false
                val undecoded = ArrayList<UndecodedQrCandidate>(barcodes.size)
                for (barcode in barcodes) {
                    val raw = barcode.rawValue?.trim().orEmpty()
                    if (raw.isNotEmpty()) {
                        decodedAny = true
                        if (onQrDetected(raw)) {
                            break
                        }
                    } else {
                        val box = barcode.boundingBox ?: continue
                        mapRotatedBoundingBoxToViewport(
                            boxLeft = box.left,
                            boxTop = box.top,
                            boxRight = box.right,
                            boxBottom = box.bottom,
                            sensorWidth = sensorWidth,
                            sensorHeight = sensorHeight,
                            cropLeft = cropLeft,
                            cropTop = cropTop,
                            cropRight = cropRight,
                            cropBottom = cropBottom,
                            rotationDegrees = rotationDegrees,
                        )?.let(undecoded::add)
                    }
                }
                if (!decodedAny) {
                    onUndecodedCandidates(undecoded)
                }
            }
            .addOnCompleteListener {
                imageProxy.close()
            }
    }

    val useCaseGroup = UseCaseGroup.Builder()
        .addUseCase(preview)
        .addUseCase(analysis)
        .apply { previewView.viewPort?.let(::setViewPort) }
        .build()

    provider.unbindAll()
    val camera = provider.bindToLifecycle(
        lifecycleOwner,
        CameraSelector.DEFAULT_BACK_CAMERA,
        useCaseGroup,
    )
    return BoundQrCameraSession(
        camera = camera,
        preview = preview,
        analysis = analysis,
    )
}

@OptIn(ExperimentalCamera2Interop::class)
private fun configureQrCameraOptics(
    camera: Camera,
    zoomBounds: CameraZoomBounds,
    onCapabilitiesChanged: (currentZoom: Float, maxZoom: Float, hasFlashUnit: Boolean) -> Unit,
) {
    val zoomState = camera.cameraInfo.zoomState.value
    val hardwareMin = zoomState?.minZoomRatio ?: 1f
    val hardwareMax = zoomState?.maxZoomRatio ?: 2f
    zoomBounds.minZoom = maxOf(1f, hardwareMin)
    zoomBounds.maxZoom = minOf(4f, maxOf(zoomBounds.minZoom, hardwareMax))

    var minFocusDiopters: Float? = null
    var focusCalibration: Int? = null
    runCatching {
        val c2Info = Camera2CameraInfo.from(camera.cameraInfo)
        minFocusDiopters = c2Info.getCameraCharacteristic(
            CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE,
        )
        focusCalibration = c2Info.getCameraCharacteristic(
            CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION,
        )
        val oisModes = c2Info.getCameraCharacteristic(
            CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION,
        )
        if (oisModes != null && CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON in oisModes) {
            Camera2CameraControl.from(camera.cameraControl).addCaptureRequestOptions(
                CaptureRequestOptions.Builder()
                    .setCaptureRequestOption(
                        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON,
                    )
                    .build(),
            )
        }
    }

    val initialZoom = computeInitialQrZoomRatio(
        minZoom = zoomBounds.minZoom,
        maxZoom = zoomBounds.maxZoom,
        minimumFocusDistanceDiopters = minFocusDiopters,
        focusDistanceCalibration = focusCalibration,
    )
    zoomBounds.currentZoom = initialZoom
    runCatching { camera.cameraControl.setZoomRatio(initialZoom) }
    onCapabilitiesChanged(initialZoom, zoomBounds.maxZoom, camera.cameraInfo.hasFlashUnit())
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
