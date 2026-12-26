package dev.antigravity.android.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalDensity
import dev.antigravity.shared.model.UeSpec

private const val PERCENT = 100

/** Android has no "accessibility sizes" as iPhone does, the standard says from where on text is that large. */
@Composable
@ReadOnlyComposable
fun isAccessibilityTextSize(): Boolean = LocalDensity.current.fontScale * PERCENT >= UeSpec.Limit.LARGE_TEXT
