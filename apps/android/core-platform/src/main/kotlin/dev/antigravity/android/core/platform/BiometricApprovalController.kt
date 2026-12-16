package dev.antigravity.android.core.platform

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import dev.antigravity.shared.model.RequestedInteraction

/**
 * Policy classifying which [RequestedInteraction.MemberKind] gates execute privileged host actions.
 */
object BiometricApprovalPolicy {
    private val highRiskKinds: Set<RequestedInteraction.MemberKind> = setOf(
        RequestedInteraction.MemberKind.RUN_COMMAND,
        RequestedInteraction.MemberKind.WORKFLOW_SCRIPT,
        RequestedInteraction.MemberKind.DEPLOY,
        RequestedInteraction.MemberKind.RUN_EXTENSION_CODE,
        RequestedInteraction.MemberKind.APPROVAL_INTERACTION,
        RequestedInteraction.MemberKind.PERMISSION,
        RequestedInteraction.MemberKind.FILE_PERMISSION,
        RequestedInteraction.MemberKind.MCP,
        RequestedInteraction.MemberKind.EXECUTE_URL,
        RequestedInteraction.MemberKind.DOWNLOAD_URL,
        RequestedInteraction.MemberKind.BROWSER_UPLOAD,
    )

    fun requiresBiometric(kind: RequestedInteraction.MemberKind): Boolean = kind in highRiskKinds
}

/**
 * Platform [BiometricPrompt] helper (minSdk 29+) used once per batch approval in `ApproveAllSheet`.
 * Falls back cleanly on headless test devices or devices without biometrics/screen lock enrolled.
 */
class BatchBiometricAuthenticator {
    fun canAuthenticate(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val manager = context.getSystemService(BiometricManager::class.java) ?: return false
            val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
            manager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
        } else {
            val keyguard = context.getSystemService(KeyguardManager::class.java)
            keyguard?.isDeviceSecure == true
        }
    }

    fun authenticate(
        context: Context,
        title: String,
        subtitle: String? = null,
        onSuccess: () -> Unit,
        onCancel: () -> Unit = {},
    ) {
        if (!canAuthenticate(context)) {
            onSuccess()
            return
        }

        val builder = BiometricPrompt.Builder(context)
            .setTitle(title)
        if (!subtitle.isNullOrBlank()) {
            builder.setSubtitle(subtitle)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            )
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }

        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                onCancel()
            }

            override fun onAuthenticationFailed() {
                // System prompt stays open for retry.
            }
        }

        runCatching {
            builder.build().authenticate(
                CancellationSignal(),
                context.mainExecutor,
                callback,
            )
        }.onFailure {
            onCancel()
        }
    }
}
