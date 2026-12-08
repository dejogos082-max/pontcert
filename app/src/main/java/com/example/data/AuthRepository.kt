package com.example.data

import android.content.Context
import android.util.Patterns
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.auth
import com.google.firebase.auth.userProfileChangeRequest
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class AuthRepository(
    private val context: Context,
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(
        context.applicationContext.getString(R.string.firestore_database_id)
    )
) {
    private val auth = Firebase.auth
    private val usernameRegex = Regex("^[a-z0-9._]{3,30}$")

    fun normalizeUsername(raw: String): String =
        raw.trim().removePrefix("@").lowercase()

    fun isValidUsernameFormat(raw: String): Boolean =
        usernameRegex.matches(normalizeUsername(raw))

    fun isValidEmailFormat(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.length in 5..254 && Patterns.EMAIL_ADDRESS.matcher(trimmed).matches()
    }

    /**
     * Signs in using either an Email or a registered Username + Password via Firebase Auth.
     * Uses unified error messages to prevent account enumeration.
     */
    suspend fun signInWithIdentifier(identifier: String, password: String): Result<Unit> {
        val cleanId = identifier.trim()
        if (cleanId.isBlank() || password.isEmpty()) {
            return Result.failure(IllegalArgumentException("Preencha usuário ou e-mail e senha."))
        }

        return try {
            val emailToUse = if (cleanId.contains("@") && !cleanId.startsWith("@")) {
                cleanId.lowercase()
            } else {
                val username = normalizeUsername(cleanId)
                if (!usernameRegex.matches(username)) {
                    return Result.failure(IllegalArgumentException("Usuário, e-mail ou senha inválidos."))
                }
                val docPath = "usernames/$username"
                val snap = try {
                    db.collection("usernames").document(username).get().await()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleFirestoreError(e, OperationType.GET, docPath)
                    return Result.failure(IllegalStateException("Não foi possível consultar o servidor. Verifique sua conexão."))
                }
                val resolvedEmail = snap.getString("email")?.trim()?.lowercase()
                if (!snap.exists() || resolvedEmail.isNullOrBlank()) {
                    return Result.failure(IllegalArgumentException("Usuário, e-mail ou senha inválidos."))
                }
                resolvedEmail
            }

            auth.signInWithEmailAndPassword(emailToUse, password).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapAuthError(e)))
        }
    }

    /**
     * Creates a new cloud account in Firebase Auth, reserves the unique username in Firestore,
     * and initializes the user's CLT work profile.
     */
    suspend fun registerAccount(
        fullName: String,
        rawUsername: String,
        rawEmail: String,
        password: String
    ): Result<Unit> {
        val cleanName = fullName.trim().take(80)
        val username = normalizeUsername(rawUsername)
        val email = rawEmail.trim().lowercase()

        if (cleanName.length < 2) {
            return Result.failure(IllegalArgumentException("Informe seu nome completo (mínimo 2 caracteres)."))
        }
        if (!usernameRegex.matches(username)) {
            return Result.failure(
                IllegalArgumentException("Usuário deve ter de 3 a 30 caracteres (letras minúsculas, números, ponto ou underline).")
            )
        }
        if (!isValidEmailFormat(email)) {
            return Result.failure(IllegalArgumentException("Informe um e-mail válido."))
        }
        if (password.length < 6) {
            return Result.failure(IllegalArgumentException("A senha deve ter pelo menos 6 caracteres."))
        }

        // Pre-check username availability before creating Firebase Auth account
        val usernameDocRef = db.collection("usernames").document(username)
        val usernamePath = usernameDocRef.path
        try {
            val existing = usernameDocRef.get().await()
            if (existing.exists()) {
                return Result.failure(IllegalStateException("Este nome de usuário já está em uso. Escolha outro."))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, usernamePath)
            return Result.failure(IllegalStateException("Verifique sua conexão com a internet para criar a conta."))
        }

        return try {
            val authResult = auth.createUserWithEmailAndPassword(email, password).await()
            val firebaseUser = authResult.user
                ?: return Result.failure(IllegalStateException("Não foi possível criar a conta."))
            val uid = firebaseUser.uid

            // Update Auth displayName
            try {
                firebaseUser.updateProfile(
                    userProfileChangeRequest { displayName = cleanName }
                ).await()
            } catch (_: Exception) {
                // Non-fatal: employeeName is also persisted in Firestore settings
            }

            // Reserve unique username mapping
            val lookupPayload = mapOf(
                "userId" to uid,
                "email" to email,
                "createdAt" to FieldValue.serverTimestamp()
            )
            try {
                usernameDocRef.set(lookupPayload).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.CREATE, usernamePath)
                // Roll back orphan Auth account if username claim lost a race
                try {
                    firebaseUser.delete().await()
                } catch (_: Exception) {
                    auth.signOut()
                }
                return Result.failure(
                    IllegalStateException("Este nome de usuário já foi reservado. Tente escolher outro nome de usuário.")
                )
            }

            // Initialize default CLT profile in Firestore
            val pontoRepo = PontoRepository(db)
            pontoRepo.saveSettings(
                UserWorkSettings(
                    userId = uid,
                    employeeName = cleanName,
                    username = username
                )
            )

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapAuthError(e)))
        }
    }

    suspend fun sendPasswordReset(identifier: String): Result<String> {
        val cleanId = identifier.trim()
        if (cleanId.isBlank()) {
            return Result.failure(IllegalArgumentException("Informe seu e-mail ou nome de usuário."))
        }
        return try {
            val emailToReset = if (cleanId.contains("@") && !cleanId.startsWith("@")) {
                if (!isValidEmailFormat(cleanId)) {
                    return Result.failure(IllegalArgumentException("Informe um e-mail válido."))
                }
                cleanId.lowercase()
            } else {
                val username = normalizeUsername(cleanId)
                if (!usernameRegex.matches(username)) {
                    return Result.failure(IllegalArgumentException("Nome de usuário inválido."))
                }
                val snap = db.collection("usernames").document(username).get().await()
                val resolved = snap.getString("email")?.trim()?.lowercase()
                if (!snap.exists() || resolved.isNullOrBlank()) {
                    // Return generic success message to avoid enumerating accounts
                    return Result.success("Se a conta existir, enviaremos um link de recuperação para o e-mail cadastrado.")
                }
                resolved
            }

            auth.sendPasswordResetEmail(emailToReset).await()
            Result.success("Link de redefinição enviado para o e-mail cadastrado. Verifique sua caixa de entrada e spam.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapAuthError(e)))
        }
    }

    suspend fun signOut() {
        withContext(NonCancellable) {
            auth.signOut()
        }
    }

    private fun mapAuthError(e: Exception): String {
        val rawMsg = e.message.orEmpty()
        return when {
            e is FirebaseNetworkException ->
                "Sem conexão com a internet. Conecte-se para autenticar sua conta."
            e is FirebaseAuthWeakPasswordException ->
                "Senha fraca. Utilize pelo menos 6 caracteres."
            e is FirebaseAuthUserCollisionException ->
                "Já existe uma conta cadastrada com este e-mail."
            e is FirebaseAuthInvalidCredentialsException || e is FirebaseAuthInvalidUserException ->
                "Usuário, e-mail ou senha inválidos."
            rawMsg.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) ->
                "O login por E-mail e Senha ainda não está ativado no Firebase Console."
            rawMsg.contains("TOO_MANY_REQUESTS", ignoreCase = true) ->
                "Muitas tentativas seguidas. Aguarde alguns instantes e tente novamente."
            else ->
                e.localizedMessage ?: "Não foi possível concluir a autenticação."
        }
    }
}
