package com.example.system

import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

sealed interface BiometricCheckResult {
    data class Authenticated(val usedBiometrics: Boolean) : BiometricCheckResult
    data class Cancelled(val reason: String) : BiometricCheckResult
    data class Unavailable(val reason: String) : BiometricCheckResult
}

object BiometricHelper {

    fun isBiometricAvailable(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        val authenticators = allowedAuthenticators()
        return manager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun authenticateForPunch(
        activity: FragmentActivity,
        title: String = "Confirmar PontoCert",
        subtitle: String = "Valide com impressão digital ou biometria facial",
        onResult: (BiometricCheckResult) -> Unit
    ) {
        val manager = BiometricManager.from(activity)
        val authenticators = allowedAuthenticators()
        val status = manager.canAuthenticate(authenticators)

        if (status != BiometricManager.BIOMETRIC_SUCCESS) {
            val msg = when (status) {
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED ->
                    "Nenhuma biometria cadastrada neste aparelho."
                BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE ->
                    "Sensor biométrico indisponível neste aparelho."
                else -> "Biometria temporariamente indisponível."
            }
            onResult(BiometricCheckResult.Unavailable(msg))
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val usedBio = result.authenticationType == BiometricPrompt.AUTHENTICATION_RESULT_TYPE_BIOMETRIC
                    onResult(BiometricCheckResult.Authenticated(usedBiometrics = usedBio))
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                        errorCode == BiometricPrompt.ERROR_CANCELED
                    ) {
                        onResult(BiometricCheckResult.Cancelled("Autenticação biométrica cancelada."))
                    } else {
                        onResult(BiometricCheckResult.Unavailable(errString.toString()))
                    }
                }

                override fun onAuthenticationFailed() {
                    // System prompt remains open for retry
                }
            }
        )

        val promptBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            promptBuilder.setAllowedAuthenticators(authenticators)
        } else {
            @Suppress("DEPRECATION")
            promptBuilder.setDeviceCredentialAllowed(true)
        }

        try {
            prompt.authenticate(promptBuilder.build())
        } catch (e: Exception) {
            onResult(BiometricCheckResult.Unavailable(e.localizedMessage ?: "Erro ao abrir biometria."))
        }
    }

    private fun allowedAuthenticators(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }
    }
}
