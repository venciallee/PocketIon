package dev.antigravity.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.domain.ApprovalCheckFailure
import dev.antigravity.shared.domain.ApprovalCheckProgress
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.protocol.HostBusinessSyncState
import dev.antigravity.shared.protocol.HostSyncHealth

/** The sign-in belongs to the relay: a computer on the local network is reached without it. */
internal fun ConnectionState.isSignInNeeded(health: HostSyncHealth?): Boolean =
    (requiresCloudSignIn && activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY) || health?.authInvalidated == true

/** Says that the device of this conversation cannot be reached, in the words of the header. Null while it can. */
internal fun HostBusinessSyncState.connectionLostText(
    lang: AppLanguage,
    connection: ConnectionState,
    health: HostSyncHealth?,
    computer: String?,
): String? = when {
    !isConnectionLost -> null
    !connection.isDeviceNetworkReachable -> UeWords.noNetwork(lang)
    connection.isSignInNeeded(health) -> UeWords.signInNeeded(lang)
    this == HostBusinessSyncState.RECONNECTING -> UeWords.reconnecting(lang)
    else -> ComputerWords.isOffline(computer, lang)
}

internal fun ApprovalCheckFailure.text(lang: AppLanguage, computer: String?): String {
    val why = when (this) {
        ApprovalCheckFailure.HOST_UNREACHABLE -> ComputerWords.fill(lang.t("{name} can’t be reached", "连不上 {name}"), computer, lang)
        ApprovalCheckFailure.SIGN_IN_REQUIRED -> UeWords.signInNeeded(lang)
        ApprovalCheckFailure.TIMED_OUT -> lang.t("It took too long", "等待时间过长")
        ApprovalCheckFailure.NO_RESULT -> ComputerWords.fill(lang.t("No answer from {name} yet", "{name} 还没有返回结果"), computer, lang)
        ApprovalCheckFailure.OTHER -> null
    }
    return listOfNotNull(UeWords.couldnt(lang.t("check", "核对"), lang), why).joinToString(" · ")
}

/** One line about an approval whose outcome is not known yet. */
internal fun ApprovalCheckProgress?.text(lang: AppLanguage, computer: String?): String = when {
    this?.isChecking == true -> lang.t("Checking approval…", "正在核对审批结果…")
    else -> this?.failure?.text(lang, computer) ?: lang.t("Approval unconfirmed", "审批结果待核对")
}

/** Takes the place of Allow and Deny in the chat until the outcome of the last decision is known. */
@Composable
internal fun ApprovalCheckButton(
    connectionLostText: String?,
    progress: ApprovalCheckProgress?,
    lang: AppLanguage,
    computer: String?,
    onCheck: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val isChecking = connectionLostText == null && progress?.isChecking == true
    val canCheck = connectionLostText == null && !isChecking
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = style.metrics.minTouchTarget)
            .clip(RoundedCornerShape(style.radii.capsule))
            .clickable(enabled = canCheck, role = Role.Button, onClick = onCheck)
            .testTag("btn-chat-check-approval")
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = style.spacing.s16, vertical = style.spacing.s8),
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s8, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The words are the information here, so the ring stands beside them.
        if (isChecking) PocketIonBrandRingSpinner(size = UeSpec.Ring.INLINE.dp)
        Text(
            text = when {
                connectionLostText != null ->
                    lang.t("$connectionLostText · Checks again once connected", "$connectionLostText · 恢复后自动核对")
                isChecking -> progress.text(lang, computer)
                else -> progress.text(lang, computer) + lang.t(" · Check status", " · 核对状态")
            },
            style = style.typography.labelLarge,
            // Without an action this is still the line that says what is going on, so it stays readable.
            color = if (canCheck) style.colors.accentPeriwinkle else style.colors.inkSecondary,
            textAlign = TextAlign.Center,
        )
    }
}
