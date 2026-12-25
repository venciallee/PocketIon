package dev.antigravity.android.ui.pairing

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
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
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.ZoomSuggestionOptions
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonRowRhythm
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.RemoteHostInstance
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * PocketIon v2 Android QR Scanner Bottom Sheet (UE Board 016):
 * - Tall M3 edge-to-edge modal sheet (`Pair via QR Code` + trailing `48dp` Close)
 * - `330dp r28` CameraX + ML Kit viewfinder with crisp `200dp` 4-corner white brackets,
 *   animated horizontal scanline (Reduce Motion aware), native tap-to-focus & pinch-to-zoom,
 *   and bottom floating `40dp` glass Torch (BL) & Choose from Photos (BR) controls
 * - Left-aligned instruction copy, `72dp r20` Android 16 `"Paste link instead"` action card
 *   (expanding inline manual URL entry on tap, auto-expanded when camera is unavailable), and
 *   honest device-only credentials footer
 * - Gallery QR bitmap loading dispatched off the Main Thread (`Dispatchers.IO`).
 */
@Composable
fun RemoteControlQrScannerDialog(
    initialValue: String = "",
    onSubmitLink: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val reducedMotion = style.reducedMotion
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val isChinese = LocalAppLanguage.current.isChinese

    var linkText by rememberSaveable { mutableStateOf(initialValue) }
    var scannerErrorMessage by remember { mutableStateOf<String?>(null) }

    val hasCameraFeature = remember(context) {
        runCatching {
            context.packageManager?.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) == true
        }.getOrDefault(false)
    }
    var cameraPermissionGranted by remember {
        mutableStateOf(
            hasCameraFeature && ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var cameraUnavailableReason by remember { mutableStateOf<String?>(null) }
    var didRequestCameraPermission by remember { mutableStateOf(false) }

    var hasFlashUnit by remember { mutableStateOf(false) }
    var isTorchEnabled by remember { mutableStateOf(false) }

    var lastRejectedValue by remember { mutableStateOf<String?>(null) }
    var lastRejectedAtMs by remember { mutableLongStateOf(0L) }
    var didEmitQr by remember { mutableStateOf(false) }

    fun handleDetectedQr(rawValue: String): Boolean {
        if (didEmitQr) return true
        val trimmed = rawValue.trim()
        if (trimmed.isEmpty()) return false
        val now = System.currentTimeMillis()
        if (lastRejectedValue == trimmed && now - lastRejectedAtMs < 1500L) {
            return false
        }
        return if (isRecognizedAntigravityQrPayload(trimmed)) {
            didEmitQr = true
            scannerErrorMessage = null
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onSubmitLink(trimmed)
            true
        } else {
            lastRejectedValue = trimmed
            lastRejectedAtMs = now
            val singleLine = trimmed.replace('\n', ' ')
            val preview = if (singleLine.length <= 44) singleLine else "${singleLine.take(41)}..."
            scannerErrorMessage = if (isChinese) {
                "无法识别二维码内容（\"$preview\"）。请对准 Antigravity 桌面端的远程控制二维码或粘贴链接。"
            } else {
                "Unrecognized QR content (\"$preview\"). Point at Antigravity Desktop's Remote Control QR or paste the link."
            }
            false
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        cameraPermissionGranted = granted
        if (!granted) {
            cameraUnavailableReason = if (isChinese) {
                "未授予相机权限，请从相册选择二维码截图或粘贴链接。"
            } else {
                "Camera permission denied. Choose a QR screenshot from Photos or paste the link below."
            }
        } else {
            cameraUnavailableReason = null
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val inputImage = withContext(Dispatchers.IO) {
                runCatching { InputImage.fromFilePath(context, uri) }.getOrNull()
            }
            if (inputImage == null) {
                scannerErrorMessage = if (isChinese) {
                    "无法读取所选图片中的二维码。"
                } else {
                    "Could not decode QR code from the selected image."
                }
                return@launch
            }
            decodeQrFromInputImage(
                inputImage = inputImage,
                onDecoded = { payloads ->
                    val matching = payloads.firstOrNull(::isRecognizedAntigravityQrPayload)
                    val target = matching ?: payloads.firstOrNull()
                    if (target != null) {
                        handleDetectedQr(target)
                    } else {
                        scannerErrorMessage = if (isChinese) {
                            "所选图片中未检测到二维码。"
                        } else {
                            "No QR code found in the selected image."
                        }
                    }
                },
                onError = {
                    scannerErrorMessage = if (isChinese) {
                        "无法读取所选图片中的二维码。"
                    } else {
                        "Could not decode QR code from the selected image."
                    }
                },
            )
        }
    }

    LaunchedEffect(hasCameraFeature, cameraPermissionGranted) {
        if (hasCameraFeature && !cameraPermissionGranted && !didRequestCameraPermission) {
            didRequestCameraPermission = true
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val isCameraActive = hasCameraFeature && cameraPermissionGranted && cameraUnavailableReason == null
    var showManualLinkInput by rememberSaveable(isCameraActive) { mutableStateOf(!isCameraActive) }

    val instructionCopy = if (isChinese) {
        buildAnnotatedString {
            append("在电脑上打开 Antigravity → ")
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.inkReading)) {
                append("远程控制")
            }
            append("，将相机对准二维码。")
        }
    } else {
        buildAnnotatedString {
            append("On your computer, open Antigravity → ")
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.inkReading)) {
                append("Remote Control")
            }
            append(" and point the camera at its QR code.")
        }
    }

    PocketIonModalSheet(
        title = tr("Pair via QR Code", "扫码配对"),
        onDismiss = onDismiss,
        isDirty = linkText.isNotBlank() && linkText != initialValue,
        sheetModifier = Modifier
            .fillMaxHeight(0.93f)
            .testTag("dialog-remote-control-link"),
        showCloseButton = true,
        contentPadding = PaddingValues(
            start = spacing.s12,
            end = spacing.s12,
            bottom = spacing.s24,
        ),
        footer = {
            Text(
                text = tr(
                    "Pairing stores credentials on this device only. You can revoke access from Remote Control.",
                    "配对凭据仅保存在本机，可随时在电脑端远程控制中撤销。",
                ),
                style = style.typography.secondary,
                color = colors.inkSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.s8),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(spacing.s14),
        ) {
            // Board 016: 330dp r28 Viewfinder Card (live CameraX OR clean radial fallback)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isCameraActive) 330.dp else 210.dp)
                    .clip(RoundedCornerShape(radii.xxl28))
                    .background(
                        Brush.radialGradient(
                            colors = listOf(colors.surfacePopover, colors.surfaceCodeBlock),
                        ),
                    )
                    .testTag("qr-camera-viewfinder"),
                contentAlignment = Alignment.Center,
            ) {
                if (isCameraActive) {
                    CameraXQrPreviewView(
                        isTorchEnabled = isTorchEnabled,
                        onQrDetected = { raw -> handleDetectedQr(raw) },
                        onCameraUnavailable = { reason ->
                            cameraUnavailableReason = reason
                            isTorchEnabled = false
                            hasFlashUnit = false
                        },
                        onCapabilitiesChanged = { _, _, flashAvailable ->
                            hasFlashUnit = flashAvailable
                        },
                        modifier = Modifier.fillMaxSize(),
                    )

                    QrViewfinderReticle(
                        animated = !reducedMotion,
                        modifier = Modifier.size(200.dp),
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .padding(horizontal = spacing.s20)
                            .padding(bottom = spacing.s24),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(spacing.s6),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QrCodeScanner,
                            contentDescription = null,
                            tint = colors.inkReading,
                            modifier = Modifier.size(spacing.s32),
                        )
                        Text(
                            text = tr("Camera preview unavailable", "相机预览不可用"),
                            style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.inkReading,
                        )
                        Text(
                            text = cameraUnavailableReason ?: tr(
                                "Grant camera access to scan directly, pick a QR screenshot from Photos, or paste the link below.",
                                "授予相机权限即可直接扫码，或从相册选择二维码截图、在下方粘贴链接。",
                            ),
                            style = style.typography.bodySmall,
                            color = colors.inkSecondary,
                            textAlign = TextAlign.Center,
                        )
                        if (hasCameraFeature && !cameraPermissionGranted) {
                            PocketIonTextActionButton(
                                text = tr("Enable Camera", "启用相机"),
                                onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                                tint = colors.slotIonBlueText,
                                modifier = Modifier.testTag("btn-enable-qr-camera"),
                            )
                        }
                    }
                }

                // Floating Bottom-Left Torch & Bottom-Right Photos Glass Controls (Board 016)
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(spacing.s12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (isCameraActive && hasFlashUnit) {
                        QrViewfinderGlassButton(
                            icon = if (isTorchEnabled) Icons.Rounded.FlashlightOn else Icons.Rounded.Bolt,
                            contentDescription = tr("Toggle flashlight", "开关手电筒"),
                            active = isTorchEnabled,
                            onClick = { isTorchEnabled = !isTorchEnabled },
                            modifier = Modifier.testTag("btn-qr-torch-toggle"),
                        )
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }

                    QrViewfinderGlassButton(
                        icon = Icons.Rounded.PhotoLibrary,
                        contentDescription = tr("Choose from Photos", "从相册选择"),
                        active = false,
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        modifier = Modifier.testTag("btn-qr-pick-photo"),
                    )
                }
            }

            // Board 016: Left-aligned instructional copy with bold Remote Control
            Text(
                text = instructionCopy,
                style = style.typography.bodyMedium.copy(
                    fontSize = 14.5.sp,
                    lineHeight = 21.sp,
                ),
                color = colors.inkBody,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.s4),
            )

            val displayError = scannerErrorMessage
            if (!displayError.isNullOrBlank()) {
                Text(
                    text = displayError,
                    style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = colors.slotAmberText,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.s4),
                )
            }

            // Board 016 + Board 005: 72dp r20 M3 "Paste link instead" action card
            PocketIonListRow(
                title = tr("Paste link instead", "改为粘贴链接"),
                subtitle = "antigravity.google/r/…",
                rhythm = PocketIonRowRhythm.ANDROID_M3,
                segmentPosition = PocketIonSegmentedPosition.SINGLE,
                containerColor = if (colors.isDark) colors.surfacePopover else colors.surfaceCard,
                showChevron = !showManualLinkInput,
                onClick = { showManualLinkInput = !showManualLinkInput },
                leadingContent = {
                    PocketIonLeadingIconBox(
                        icon = Icons.Rounded.Link,
                        slot = PocketIonAccentSlot.NEUTRAL,
                    )
                },
            )

            // Expandable inline link entry (auto-expanded when camera is unavailable)
            AnimatedVisibility(
                visible = showManualLinkInput,
                enter = AntigravityMotion.Disclosure.expandEnterTransition(style.profile, reducedMotion),
                exit = AntigravityMotion.Disclosure.collapseExitTransition(reducedMotion),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.s2),
                    verticalArrangement = Arrangement.spacedBy(spacing.s10),
                ) {
                    OutlinedTextField(
                        value = linkText,
                        onValueChange = { linkText = it },
                        label = { Text(tr("Remote Control URL or Pairing URI", "远程控制 URL 或配对链接")) },
                        placeholder = { Text("https://antigravity.google.com/r/...") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input-remote-control-link"),
                        textStyle = style.typography.mono.copy(color = colors.inkReading),
                        shape = RoundedCornerShape(radii.lg16),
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
                        text = tr("Connect", "连接"),
                        onClick = { onSubmitLink(linkText.trim()) },
                        enabled = linkText.trim().isNotEmpty(),
                        size = PocketIonButtonSize.REGULAR_48,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn-submit-remote-link"),
                    )
                }
            }
        }
    }
}

/**
 * Crisp 4-corner white reticle (`200dp`, `38dp` arms, `4dp` stroke, `r16`) with subtle horizontal
 * scanline sweep matching Board 016 (static centered line under Reduce Motion).
 */
@Composable
private fun QrViewfinderReticle(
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
            width = 4.dp.toPx(),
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

/**
 * `40dp` circular floating glass viewfinder button (`48dp` interactive target) for Torch & Photos
 * matching Board 016.
 */
@Composable
private fun QrViewfinderGlassButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val glass = style.glass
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

private fun decodeQrFromInputImage(
    inputImage: InputImage,
    onDecoded: (List<String>) -> Unit,
    onError: () -> Unit,
) {
    val scanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build(),
    )
    scanner.process(inputImage)
        .addOnSuccessListener { barcodes ->
            val payloads = barcodes.mapNotNull { it.rawValue?.trim() }.filter { it.isNotEmpty() }
            onDecoded(payloads)
        }
        .addOnFailureListener {
            onError()
        }
        .addOnCompleteListener {
            runCatching { scanner.close() }
        }
}

internal fun isRecognizedAntigravityQrPayload(raw: String): Boolean {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return false
    return RemoteHostInstance.parseRemoteControlTarget(trimmed) != null ||
        RemoteHostInstance.isDirectLanPairingUri(trimmed)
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
