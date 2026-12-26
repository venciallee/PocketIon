package dev.antigravity.android.ui.launch

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.toSize
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.model.LaunchMark
import dev.antigravity.shared.model.LaunchMarkKind
import dev.antigravity.shared.protocol.ConnectionLifecyclePhase

/**
 * A mark of Home that an ion of the launch turns into, in its [color]. It says where it is, and it is hidden until its ion
 * has arrived. [order]: 0 for the computer, then the rows of Home from the top; null for a row that is listed elsewhere.
 * Without a launch this is no modifier at all.
 */
@Composable
internal fun Modifier.launchMark(color: Color, order: Int?, kind: LaunchMarkKind): Modifier {
    val motion = LocalLaunchMotion.current
    return if (motion == null || order == null) this else then(LaunchMarkElement(motion, color, order, kind))
}

/**
 * The ion of a computer that is still tried. It turns on the launch picture, which has the phone's appearance: in the
 * colour of a page that has the other one it couldn't be seen there.
 */
@Composable
internal fun launchRingColor(): Color {
    val isPhoneDark = isSystemInDarkTheme()
    return remember(isPhoneDark) { AntigravityDesignTokens.extendedColors(darkTheme = isPhoneDark).brandRingStroke }
}

/**
 * The first try of this start is on or still to come: it waits for the stored computers and then for the sign-in. The capsule
 * takes such a computer for online and then for offline, and hears of the try a moment late. [isStoreRead]: from then on,
 * without a computer, there is none to try.
 */
internal fun ConnectionState.isFirstTryOpen(isStoreRead: Boolean): Boolean {
    val isOpen = lifecyclePhase == ConnectionLifecyclePhase.Disconnected || lifecyclePhase == ConnectionLifecyclePhase.Connecting
    return isOpen && isDeviceNetworkReachable && !isCloudOnline && (hasPairedBackend || !isStoreRead)
}

private data class LaunchMarkElement(
    val motion: LaunchMotion,
    val color: Color,
    val order: Int,
    val kind: LaunchMarkKind,
) : ModifierNodeElement<LaunchMarkNode>() {
    override fun create() = LaunchMarkNode(motion, color, order, kind)

    override fun update(node: LaunchMarkNode) {
        node.motion = motion
        node.color = color
        node.order = order
        node.kind = kind
        node.report()
    }
}

private class LaunchMarkNode(
    var motion: LaunchMotion,
    var color: Color,
    var order: Int,
    var kind: LaunchMarkKind,
) : Modifier.Node(), LayoutModifierNode, GlobalPositionAwareModifierNode {
    /** In dp of the page. Null while it can't be seen. */
    private var middle: Offset? = null

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            if (motion.hasIon(this@LaunchMarkNode, order)) {
                placeable.placeWithLayer(0, 0) {
                    val scale = motion.markScale(this@LaunchMarkNode, order)
                    scaleX = scale
                    scaleY = scale
                }
            } else {
                placeable.place(0, 0)
            }
        }
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        // From go on Home is scaled, and the way of the ion is fixed.
        if (!motion.isCovering) return
        val size = coordinates.size.toSize()
        val inRoot = coordinates.localToRoot(Offset(size.width / 2f, size.height / 2f))
        // The bounds end where the list does.
        middle = if (coordinates.boundsInRoot().contains(inRoot)) inRoot / requireDensity().density else null
        report()
    }

    fun report() {
        val middle = middle
        if (middle == null) {
            motion.forget(this)
        } else {
            motion.report(this, LaunchMark(order, middle.x, middle.y, kind), color)
        }
    }

    override fun onDetach() {
        motion.forget(this)
        middle = null
    }
}
