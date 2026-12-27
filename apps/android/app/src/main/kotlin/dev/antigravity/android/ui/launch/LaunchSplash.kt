package dev.antigravity.android.ui.launch

import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.window.SplashScreenView
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.core.splashscreen.SplashScreenViewProvider
import androidx.core.view.children

/** Since Android 12 the system draws the launch screen, puts the words on it, and may leave out its icon. */
internal val isLaunchScreenOfSystem: Boolean
    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** The mark and the words of the launch screen that goes, on [page]. Null: it had no icon. */
internal fun SplashScreenViewProvider.launchPicture(page: View): LaunchPicture? {
    // `iconView` of core-splashscreen fails on Android 12 and later when the system showed no icon.
    val icon = if (isLaunchScreenOfSystem) (view as? SplashScreenView)?.iconView else iconView
    return launchPictureOf(
        launchScreen = view as? ViewGroup,
        icon = icon,
        // The system's icon view is the disc. Before Android 12 the disc is two thirds of it, the rest is empty.
        discShare = if (isLaunchScreenOfSystem) 1f else 2f / 3f,
        page = page,
    )
}

/** The words are the view of [launchScreen] that has a size and isn't its [icon]. */
internal fun launchPictureOf(launchScreen: ViewGroup?, icon: View?, discShare: Float, page: View): LaunchPicture? {
    val place = icon?.placeOn(page) ?: return null
    return LaunchPicture(
        middle = place.center,
        disc = place.width * discShare,
        words = launchScreen?.children
            ?.filter { it !== icon && it.visibility == View.VISIBLE }
            ?.firstNotNullOfOrNull { it.placeOn(page) },
    )
}

/** In dp from the top left corner of [page]; null without a size. */
private fun View.placeOn(page: View): Rect? {
    if (width <= 0 || height <= 0) return null
    val here = IntArray(2).also(::getLocationInWindow)
    val there = IntArray(2).also(page::getLocationInWindow)
    val density = resources.displayMetrics.density
    return Rect(
        offset = Offset((here[0] - there[0]).toFloat(), (here[1] - there[1]).toFloat()) / density,
        size = Size(width.toFloat(), height.toFloat()) / density,
    )
}
