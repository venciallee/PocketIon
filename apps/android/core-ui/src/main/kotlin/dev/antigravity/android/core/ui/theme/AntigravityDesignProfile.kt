package dev.antigravity.android.core.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.shared.model.UeSpec

/**
 * Supported Android OS design language generations resolved from `Build.VERSION.SDK_INT`.
 * Adding future Material / Android generations only requires adding an enum value and
 * configuring its profile properties without modifying feature screens.
 */
enum class AndroidDesignLanguage {
    /** Android 16+ (API 36+): Material 3 Expressive with spring physics and richer depth. */
    ANDROID_16_EXPRESSIVE,

    /** Android 12–15 (API 31–35): Material 3 / Material You with Dynamic Color and tonal surfaces. */
    ANDROID_12_MATERIAL_YOU,

    /** Android 10–11 (API 29–30): Material 2 fallback running inside the M3 Compose theme. */
    ANDROID_10_LEGACY_FALLBACK,
}

/**
 * Version-adaptive Android UI & motion capability profile injected via [LocalAntigravityDesignProfile].
 */
@Immutable
data class AntigravityDesignProfile(
    val designLanguage: AndroidDesignLanguage,
    val supportsDynamicColor: Boolean,
    val usesExpressiveMotion: Boolean,
    val supportsPredictiveBack: Boolean,
    val drawerCornerRadius: Dp,
    val sheetCornerRadius: Dp,
    val drawerBackgroundParallax: Dp,
    /** Android 16+ M3 Expressive wavy progress indicator (Board 154: 2dp amplitude, 20dp wavelength). */
    val usesWavyProgressIndicator: Boolean = usesExpressiveMotion,
    /** Android 16+ M3 Expressive button shape morph (Board 158: send↔stop 48dp square r16 → r12). */
    val supportsShapeMorph: Boolean = usesExpressiveMotion,
    /** Android 10–11 M2 fallback avoids expensive RenderEffect blur and uses crisp 1dp hairline surfaces. */
    val supportsSurfaceBlur: Boolean = designLanguage != AndroidDesignLanguage.ANDROID_10_LEGACY_FALLBACK,
    /** The corner of a box, a little less on Android 10 and 11. */
    val cardCornerRadius: Dp = UeSpec.Corner.BOX.dp,
    /** Segmented M3 list row corner radius (Board 005: 16dp). */
    val segmentedRowCornerRadius: Dp = 16.dp,
    /** Predictive back gesture corner radius (Board 155: 28dp). */
    val predictiveBackCornerRadius: Dp = 28.dp,
    /** Predictive back gesture minimum scale (Board 155: 0.90f). */
    val predictiveBackMinScale: Float = 0.90f,
) {
    companion object {
        fun forSdkInt(sdkInt: Int = Build.VERSION.SDK_INT): AntigravityDesignProfile = when {
            sdkInt >= 36 -> AntigravityDesignProfile(
                designLanguage = AndroidDesignLanguage.ANDROID_16_EXPRESSIVE,
                supportsDynamicColor = true,
                usesExpressiveMotion = true,
                supportsPredictiveBack = true,
                drawerCornerRadius = 24.dp,
                sheetCornerRadius = UeSpec.Corner.SHEET.dp,
                drawerBackgroundParallax = 20.dp,
                usesWavyProgressIndicator = true,
                supportsShapeMorph = true,
                supportsSurfaceBlur = true,
                cardCornerRadius = UeSpec.Corner.BOX.dp,
                segmentedRowCornerRadius = 16.dp,
                predictiveBackCornerRadius = 28.dp,
                predictiveBackMinScale = 0.90f,
            )

            sdkInt >= Build.VERSION_CODES.S -> AntigravityDesignProfile(
                designLanguage = AndroidDesignLanguage.ANDROID_12_MATERIAL_YOU,
                supportsDynamicColor = true,
                usesExpressiveMotion = false,
                supportsPredictiveBack = sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                drawerCornerRadius = 20.dp,
                sheetCornerRadius = UeSpec.Corner.SHEET.dp,
                drawerBackgroundParallax = 16.dp,
                usesWavyProgressIndicator = false,
                supportsShapeMorph = false,
                supportsSurfaceBlur = true,
                cardCornerRadius = UeSpec.Corner.BOX.dp,
                segmentedRowCornerRadius = 16.dp,
                predictiveBackCornerRadius = 28.dp,
                predictiveBackMinScale = 0.90f,
            )

            else -> AntigravityDesignProfile(
                designLanguage = AndroidDesignLanguage.ANDROID_10_LEGACY_FALLBACK,
                supportsDynamicColor = false,
                usesExpressiveMotion = false,
                supportsPredictiveBack = false,
                drawerCornerRadius = 16.dp,
                sheetCornerRadius = UeSpec.Corner.SHEET.dp - 4.dp,
                drawerBackgroundParallax = 12.dp,
                usesWavyProgressIndicator = false,
                supportsShapeMorph = false,
                supportsSurfaceBlur = false,
                cardCornerRadius = UeSpec.Corner.BOX.dp - 2.dp,
                segmentedRowCornerRadius = 14.dp,
                predictiveBackCornerRadius = 24.dp,
                predictiveBackMinScale = 0.94f,
            )
        }
    }
}

val LocalAntigravityDesignProfile = staticCompositionLocalOf {
    AntigravityDesignProfile.forSdkInt()
}

val MaterialTheme.antigravityDesignProfile: AntigravityDesignProfile
    @Composable
    @ReadOnlyComposable
    get() = LocalAntigravityDesignProfile.current
