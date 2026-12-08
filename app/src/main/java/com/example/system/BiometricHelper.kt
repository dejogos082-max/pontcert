package com.example.system

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

enum class BiometricAvailability {
    READY_BIOMETRIC,
    READY_DEVICE_CREDENTIAL,
    NOT_ENROLLED,
    NO_HARDWARE,
    UNAVAILABLE
}

data class BiometricStatusInfo(
    val availability: BiometricAvailability,
    val canUseBiometric: Boolean,
    val canUseDeviceCredential: Boolean,
    val title: String,
    val description: String
)

object BiometricHelper {

    fun checkStatus(context: Context): BiometricStatusInfo {
        val biometricManager = BiometricManager.from(context)

        val bioResult = runCatching {
            biometricManager.canAuthenticate(BIOMETRIC_STRONG or BIOMETRIC_WEAK)
        }.getOrDefault(BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED)

        val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isDeviceSecure = runCatching { keyguardManager?.isDeviceSecure == true }.getOrDefault(false)

        val credentialSupported = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                biometricManager.canAuthenticate(DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS
            }.getOrDefault(isDeviceSecure)
        } else {
            isDeviceSecure
        }

        return when (bioResult) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricStatusInfo(
                availability = BiometricAvailability.READY_BIOMETRIC,
                canUseBiometric = true,
                canUseDeviceCredential = credentialSupported,
                title = "Digital ou biometria facial pronta",
                description = "Seu aparelho possui biometria configurada e pronta para validar suas batidas."
            )

            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricStatusInfo(
                availability = if (credentialSupported) {
                    BiometricAvailability.NOT_ENROLLED
                } else {
                    BiometricAvailability.NOT_ENROLLED
                },
                canUseBiometric = false,
                canUseDeviceCredential = credentialSupported,
                title = "Biometria ainda não cadastrada",
                description = if (credentialSupported) {
                    "Cadastre sua digital ou rosto nas configurações do Android (ou use o bloqueio de tela como alternativa)."
                } else {
                    "Cadastre uma impressão digital, biometria facial ou senha de bloqueio nas configurações do Android."
                }
            )

            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> BiometricStatusInfo(
                availability = if (credentialSupported) {
                    BiometricAvailability.READY_DEVICE_CREDENTIAL
                } else {
                    BiometricAvailability.NO_HARDWARE
                },
                canUseBiometric = false,
                canUseDeviceCredential = credentialSupported,
                title = if (credentialSupported) {
                    "Bloqueio de tela disponível"
                } else {
                    "Sensor biométrico indisponível"
                },
                description = if (credentialSupported) {
                    "Sem sensor biométrico ativo; você pode confirmar suas batidas com PIN, padrão ou senha do aparelho."
                } else {
                    "Este aparelho não possui sensor de digital/rosto ativo. Você pode bater o ponto sem biometria."
                }
            )

            else -> BiometricStatusInfo(
                availability = if (credentialSupported) {
                    BiometricAvailability.READY_DEVICE_CREDENTIAL
                } else {
                    BiometricAvailability.UNAVAILABLE
                },
                canUseBiometric = false,
                canUseDeviceCredential = credentialSupported,
                title = if (credentialSupported) {
                    "Autenticação do aparelho pronta"
                } else {
                    "Biometria indisponível neste momento"
                },
                description = if (credentialSupported) {
                    "Use a senha ou padrão do aparelho para proteger suas batidas."
                } else {
                    "Verifique as configurações de segurança do Android ou desative a exigência de biometria."
                }
            )
        }
    }

    fun isBiometricAvailable(context: Context): Boolean {
        val status = checkStatus(context)
        return status.canUseBiometric || status.canUseDeviceCredential
    }

    fun openBiometricEnrollment(context: Context) {
        val intents = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(
                    Intent(Settings.ACTION_BIOMETRIC_ENROLL).apply {
                        putExtra(
                            Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
                            BIOMETRIC_STRONG or BIOMETRIC_WEAK
                        )
                    }
                )
            }
            add(Intent(Settings.ACTION_SECURITY_SETTINGS))
            add(Intent(Settings.ACTION_SETTINGS))
        }

        for (intent in intents) {
            val launched = runCatching {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (launched) return
        }
    }

    fun authenticateForPunch(
        activity: FragmentActivity,
        title: String = "Confirmar batida de ponto",
        subtitle: String = "Use sua digital ou biometria facial para validar o registro",
        allowDeviceCredentialFallback: Boolean = true,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) {
            onError("Tela indisponível para autenticação.")
            return
        }

        val status = checkStatus(activity)
        val useBiometric = status.canUseBiometric
        val useDeviceCredentialOnly = !useBiometric && allowDeviceCredentialFallback && status.canUseDeviceCredential

        if (!useBiometric && !useDeviceCredentialOnly) {
            onError("Nenhuma digital, biometria facial ou senha de bloqueio configurada neste aparelho.")
            return
        }

        try {
            val executor = ContextCompat.getMainExecutor(activity)
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    val message = when (errorCode) {
                        BiometricPrompt.ERROR_USER_CANCELED,
                        BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                        BiometricPrompt.ERROR_CANCELED -> "Autenticação cancelada."
                        BiometricPrompt.ERROR_LOCKOUT,
                        BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> "Muitas tentativas incorretas. Aguarde ou desbloqueie a tela."
                        BiometricPrompt.ERROR_NO_BIOMETRICS -> "Cadastre sua digital ou biometria facial nas configurações do Android."
                        else -> errString.toString().ifBlank { "Não foi possível validar sua biometria." }
                    }
                    onError(message)
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    // Android system dialog stays open and lets the user retry.
                }
            }

            val prompt = BiometricPrompt(activity, executor, callback)
            val builder = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setConfirmationRequired(false)

            if (useBiometric) {
                // Safe across API 24-36: BIOMETRIC_STRONG | BIOMETRIC_WEAK with negative button.
                builder
                    .setAllowedAuthenticators(BIOMETRIC_STRONG or BIOMETRIC_WEAK)
                    .setNegativeButtonText("Cancelar")
            } else {
                // Fallback to device screen lock PIN/pattern/password (no negative button allowed).
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    builder.setAllowedAuthenticators(DEVICE_CREDENTIAL)
                } else {
                    builder.setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
                }
            }

            prompt.authenticate(builder.build())
        } catch (t: Throwable) {
            onError("Falha ao abrir a biometria neste aparelho (${t.javaClass.simpleName}). Tente reconfigurar ou desative a biometria em Configurações.")
        }
    }
}
