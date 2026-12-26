package dev.antigravity.android.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.domain.ApprovalCheckFailure
import dev.antigravity.shared.domain.ApprovalCheckProgress
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.model.AppLanguage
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
): String? = when {
    !isConnectionLost -> null
    !connection.isDeviceNetworkReachable -> UeWords.noNetwork(lang)
    connection.isSignInNeeded(health) -> UeWords.signInNeeded(lang)
    this == HostBusinessSyncState.RECONNECTING -> UeWords.reconnecting(lang)
    else -> lang.t("Host offline", "主机离线")
}

internal fun ApprovalCheckFailure.text(lang: AppLanguage): String = when (this) {
    ApprovalCheckFailure.HOST_UNREACHABLE -> lang.t("Couldn't check: host unreachable", "核对失败：主机连不上")
    ApprovalCheckFailure.SIGN_IN_REQUIRED -> lang.t("Couldn't check: sign in again", "核对失败：请重新登录")
    ApprovalCheckFailure.TIMED_OUT -> lang.t("Couldn't check: timed out", "核对失败：连接超时")
    ApprovalCheckFailure.NO_RESULT -> lang.t("Couldn't check: no answer yet", "核对失败：主机还没返回结果")
    ApprovalCheckFailure.OTHER -> lang.t("Couldn't check: try again", "核对失败，请重试")
}

/** One line about an approval whose outcome is not known yet. */
internal fun ApprovalCheckProgress?.text(lang: AppLanguage): String = when {
    this?.isChecking == true -> lang.t("Checking approval…", "正在核对审批结果…")
    else -> this?.failure?.text(lang) ?: lang.t("Approval unconfirmed", "审批结果待核对")
}

/** Takes the place of Allow and Deny in the chat until the outcome of the last decision is known. */
@Composable
internal fun ApprovalCheckButton(
    connectionLostText: String?,
    progress: ApprovalCheckProgress?,
    lang: AppLanguage,
    onCheck: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val isChecking = connectionLostText == null && progress?.isChecking == true
    TextButton(
        onClick = onCheck,
        enabled = connectionLostText == null && !isChecking,
        // Without an action this is still the line that says what is going on, so it stays readable.
        colors = ButtonDefaults.textButtonColors(disabledContentColor = style.colors.inkSecondary),
        contentPadding = PaddingValues(horizontal = style.spacing.s16, vertical = style.spacing.s8),
        modifier = modifier
            .fillMaxWidth()
            .testTag("btn-chat-check-approval")
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        if (isChecking) PocketIonBrandRingSpinner(size = UeSpec.Ring.INLINE.dp, modifier = Modifier.padding(end = style.spacing.s8))
        Text(
            when {
                connectionLostText != null ->
                    lang.t("$connectionLostText · Checks again once connected", "$connectionLostText · 恢复后自动核对")
                isChecking -> progress.text(lang)
                else -> progress.text(lang) + lang.t(" · Check status", " · 核对状态")
            },
        )
    }
}
