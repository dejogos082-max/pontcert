package com.example.data

import android.content.Context
import android.util.Log
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.firestoreSettings
import com.google.firebase.firestore.persistentCacheSettings
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

data class PunchesSnapshotState(
    val records: List<PunchRecord>,
    val isFromCache: Boolean,
    val hasPendingWrites: Boolean
)

class PontoRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(createConfiguredFirestore(context))

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Usuário precisa estar autenticado com Google.")
    }

    fun observeSettings(): Flow<UserWorkSettings> = flow {
        val uid = requireUserId()
        val path = "users/$uid/settings/profile"
        val docRef = db.collection("users").document(uid)
            .collection("settings").document("profile")

        emitAll(
            docRef.snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            UserWorkSettings::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ) ?: defaultSettings(uid)
                    } else {
                        defaultSettings(uid)
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observePunches(): Flow<PunchesSnapshotState> = flow {
        val uid = requireUserId()
        val path = "users/$uid/punches"
        val query = db.collection("users").document(uid)
            .collection("punches")
            .orderBy("epochMillis", Query.Direction.DESCENDING)

        emitAll(
            query.snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    val items = snapshot.documents.mapNotNull { doc ->
                        val punch = doc.toObject(
                            TimePunch::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ) ?: return@mapNotNull null
                        PunchRecord(
                            punch = punch,
                            pendingSync = doc.metadata.hasPendingWrites()
                        )
                    }
                    PunchesSnapshotState(
                        records = items,
                        isFromCache = snapshot.metadata.isFromCache,
                        hasPendingWrites = snapshot.metadata.hasPendingWrites()
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveSettings(settings: UserWorkSettings): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/settings/profile"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("settings").document("profile")
            docPath = docRef.path

            val sanitizedShift = settings.dailyShiftMinutes.coerceIn(60, 1440)
            val sanitizedBreak = settings.mealBreakMinutes.coerceIn(0, 360)
            val sanitizedReset = settings.cycleResetDay.coerceIn(1, 28)
            val sanitizedName = settings.employeeName?.trim()?.take(80)?.ifEmpty { null }
            val sanitizedUsername = settings.username
                ?.trim()
                ?.lowercase()
                ?.takeIf { it.matches(Regex("^[a-z0-9._]{3,30}$")) }

            val existingSnap = try {
                docRef.get().await()
            } catch (_: Exception) {
                null
            }

            if (existingSnap != null && existingSnap.exists()) {
                val updateMap = mutableMapOf<String, Any?>(
                    "dailyShiftMinutes" to sanitizedShift,
                    "mealBreakMinutes" to sanitizedBreak,
                    "cycleResetDay" to sanitizedReset,
                    "overtimeMode" to settings.parsedOvertimeMode().name,
                    "requireBiometrics" to settings.requireBiometrics,
                    "themeMode" to settings.parsedThemeMode().name,
                    "remindersEnabled" to settings.remindersEnabled,
                    "reminderEntryMinute" to settings.reminderEntryMinute.coerceIn(0, 1439),
                    "reminderBreakStartMinute" to settings.reminderBreakStartMinute.coerceIn(0, 1439),
                    "reminderBreakEndMinute" to settings.reminderBreakEndMinute.coerceIn(0, 1439),
                    "reminderExitMinute" to settings.reminderExitMinute.coerceIn(0, 1439),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (sanitizedName != null) {
                    updateMap["employeeName"] = sanitizedName
                }
                if (sanitizedUsername != null) {
                    updateMap["username"] = sanitizedUsername
                }
                docRef.update(updateMap.filterValues { it != null }).await()
            } else {
                val createMap = mutableMapOf<String, Any?>(
                    "userId" to uid,
                    "employeeName" to sanitizedName,
                    "username" to sanitizedUsername,
                    "dailyShiftMinutes" to sanitizedShift,
                    "mealBreakMinutes" to sanitizedBreak,
                    "cycleResetDay" to sanitizedReset,
                    "overtimeMode" to settings.parsedOvertimeMode().name,
                    "requireBiometrics" to settings.requireBiometrics,
                    "themeMode" to settings.parsedThemeMode().name,
                    "remindersEnabled" to settings.remindersEnabled,
                    "reminderEntryMinute" to settings.reminderEntryMinute.coerceIn(0, 1439),
                    "reminderBreakStartMinute" to settings.reminderBreakStartMinute.coerceIn(0, 1439),
                    "reminderBreakEndMinute" to settings.reminderBreakEndMinute.coerceIn(0, 1439),
                    "reminderExitMinute" to settings.reminderExitMinute.coerceIn(0, 1439),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(createMap).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addPunch(
        epochMillis: Long,
        dateKey: String,
        punchType: PunchType,
        latitude: Double?,
        longitude: Double?,
        addressLabel: String,
        biometricVerified: Boolean,
        manualEntry: Boolean,
        note: String?
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/punches"
        return try {
            val uid = requireUserId()
            require(dateKey.matches(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))) {
                "Data inválida para registro de ponto."
            }
            val safeEpoch = epochMillis.coerceIn(946684800000L, 4102444800000L)
            val safeAddress = addressLabel.trim().take(200)
            val safeNote = note?.trim()?.take(200)?.ifEmpty { null }
            val safeLat = latitude?.takeIf { it in -90.0..90.0 }
            val safeLng = longitude?.takeIf { it in -180.0..180.0 }

            val docRef = db.collection("users").document(uid)
                .collection("punches").document()
            docPath = docRef.path

            val payload = mapOf(
                "userId" to uid,
                "epochMillis" to safeEpoch,
                "dateKey" to dateKey,
                "punchType" to punchType.name,
                "latitude" to safeLat,
                "longitude" to safeLng,
                "addressLabel" to safeAddress,
                "biometricVerified" to biometricVerified,
                "manualEntry" to manualEntry,
                "note" to safeNote,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updatePunch(
        punchId: String,
        epochMillis: Long,
        dateKey: String,
        punchType: PunchType,
        note: String?
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/punches/$punchId"
        return try {
            val uid = requireUserId()
            require(punchId.isNotBlank()) { "ID do ponto inválido." }
            require(dateKey.matches(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))) {
                "Data inválida."
            }
            val docRef = db.collection("users").document(uid)
                .collection("punches").document(punchId)
            docPath = docRef.path

            val safeEpoch = epochMillis.coerceIn(946684800000L, 4102444800000L)
            val safeNote = note?.trim()?.take(200) ?: ""

            val updatePayload = mapOf(
                "epochMillis" to safeEpoch,
                "dateKey" to dateKey,
                "punchType" to punchType.name,
                "manualEntry" to true,
                "note" to safeNote,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.update(updatePayload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deletePunch(punchId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/punches/$punchId"
        return try {
            val uid = requireUserId()
            require(punchId.isNotBlank()) { "ID do ponto inválido." }
            val docRef = db.collection("users").document(uid)
                .collection("punches").document(punchId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    private fun defaultSettings(uid: String): UserWorkSettings {
        return UserWorkSettings(
            userId = uid,
            employeeName = auth.currentUser?.displayName
        )
    }

    companion object {
        private fun createConfiguredFirestore(context: Context): FirebaseFirestore {
            val databaseId = context.applicationContext.getString(R.string.firestore_database_id)
            val instance = FirebaseFirestore.getInstance(databaseId)
            try {
                instance.firestoreSettings = firestoreSettings {
                    setLocalCacheSettings(
                        persistentCacheSettings {
                            setSizeBytes(100L * 1024L * 1024L)
                        }
                    )
                }
            } catch (e: IllegalStateException) {
                Log.d("PontoRepository", "Firestore settings already initialized: ${e.message}")
            }
            return instance
        }
    }
}
