package com.example.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class LocalBackupPayload(
    val settings: UserWorkSettings,
    val punches: List<TimePunch>,
    val exportedAtMillis: Long
)

/**
 * Manages PontoCert's local rolling JSON reserve (app-private filesDir)
 * and user-triggered JSON export/restore via Android Storage Access Framework (SAF).
 */
object LocalBackupManager {

    private const val AUTO_RESERVE_FILE = "pontocert_auto_backup.json"
    private const val CACHE_MIRROR_FILE = "pontocert_cache_reserve.json"
    private const val BACKUP_SCHEMA_VERSION = 2

    suspend fun writeAutoReserve(
        context: Context,
        settings: UserWorkSettings,
        punches: List<TimePunch>
    ): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val json = serializeToJson(settings, punches, now)
        runCatching {
            val primaryFile = File(context.filesDir, AUTO_RESERVE_FILE)
            val tmpFile = File(context.filesDir, "$AUTO_RESERVE_FILE.tmp")
            tmpFile.writeText(json, Charsets.UTF_8)
            if (!tmpFile.renameTo(primaryFile)) {
                primaryFile.writeText(json, Charsets.UTF_8)
                tmpFile.delete()
            }
        }
        // Secondary local cache reserve for extra resilience
        runCatching {
            val cacheFile = File(context.cacheDir, CACHE_MIRROR_FILE)
            cacheFile.writeText(json, Charsets.UTF_8)
        }
        now
    }

    fun getLastAutoReserveMillis(context: Context): Long? {
        val primary = File(context.filesDir, AUTO_RESERVE_FILE)
        if (primary.exists() && primary.length() > 0L) return primary.lastModified()
        val mirror = File(context.cacheDir, CACHE_MIRROR_FILE)
        if (mirror.exists() && mirror.length() > 0L) return mirror.lastModified()
        return null
    }

    suspend fun readAutoReserveIfAvailable(context: Context): LocalBackupPayload? =
        withContext(Dispatchers.IO) {
            val candidates = listOf(
                File(context.filesDir, AUTO_RESERVE_FILE),
                File(context.cacheDir, CACHE_MIRROR_FILE)
            )
            for (file in candidates) {
                if (file.exists() && file.length() > 0L) {
                    val parsed = runCatching {
                        deserializeFromJson(file.readText(Charsets.UTF_8))
                    }.getOrNull()
                    if (parsed != null) return@withContext parsed
                }
            }
            null
        }

    suspend fun exportToUri(
        context: Context,
        uri: Uri,
        settings: UserWorkSettings,
        punches: List<TimePunch>
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val json = serializeToJson(settings, punches, System.currentTimeMillis())
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("Não foi possível gravar o arquivo de backup selecionado.")
            punches.size
        }
    }

    suspend fun importFromUri(
        context: Context,
        uri: Uri
    ): Result<LocalBackupPayload> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use { input ->
                input.bufferedReader(Charsets.UTF_8).readText()
            } ?: error("Não foi possível ler o arquivo selecionado.")
            deserializeFromJson(raw)
        }
    }

    fun buildBackupFileName(): String {
        val today = com.example.domain.LocalYmd.today().toDateKey()
        return "PontoCert_Backup_$today.json"
    }

    private fun serializeToJson(
        settings: UserWorkSettings,
        punches: List<TimePunch>,
        exportedAtMillis: Long
    ): String {
        val root = JSONObject().apply {
            put("app", "PontoCert")
            put("schemaVersion", BACKUP_SCHEMA_VERSION)
            put("exportedAtMillis", exportedAtMillis)
            put("settings", JSONObject().apply {
                put("employeeName", settings.employeeName ?: JSONObject.NULL)
                put("dailyShiftMinutes", settings.dailyShiftMinutes)
                put("mealBreakMinutes", settings.mealBreakMinutes)
                put("cycleResetDay", settings.cycleResetDay)
                put("overtimeMode", settings.overtimeMode)
                put("requireBiometrics", settings.requireBiometrics)
                put("themeMode", settings.themeMode)
                put("remindersEnabled", settings.remindersEnabled)
                put("reminderEntryMinute", settings.reminderEntryMinute)
                put("reminderBreakStartMinute", settings.reminderBreakStartMinute)
                put("reminderBreakEndMinute", settings.reminderBreakEndMinute)
                put("reminderExitMinute", settings.reminderExitMinute)
                put("scheduledShiftEnabled", settings.scheduledShiftEnabled)
                put("scheduledStartMinute", settings.scheduledStartMinute)
                put("scheduledEndMinute", settings.scheduledEndMinute)
                put("onboardingCompleted", settings.onboardingCompleted)
            })
            val punchArray = JSONArray()
            for (p in punches) {
                punchArray.put(JSONObject().apply {
                    put("id", p.id)
                    put("epochMillis", p.epochMillis)
                    put("dateKey", p.dateKey)
                    put("punchType", p.punchType)
                    put("latitude", p.latitude ?: JSONObject.NULL)
                    put("longitude", p.longitude ?: JSONObject.NULL)
                    put("addressLabel", p.addressLabel)
                    put("biometricVerified", p.biometricVerified)
                    put("manualEntry", p.manualEntry)
                    put("note", p.note ?: JSONObject.NULL)
                })
            }
            put("punches", punchArray)
        }
        return root.toString(2)
    }

    private fun deserializeFromJson(raw: String): LocalBackupPayload {
        val root = JSONObject(raw)
        val settingsObj = root.optJSONObject("settings")
            ?: throw IllegalArgumentException("Arquivo de backup inválido: configurações ausentes.")

        val empName = settingsObj.optString("employeeName", "")
            .takeIf { it.isNotBlank() && it != "null" }
            ?.take(80)

        val settings = UserWorkSettings(
            employeeName = empName,
            dailyShiftMinutes = settingsObj.optInt("dailyShiftMinutes", 480).coerceIn(240, 720),
            mealBreakMinutes = settingsObj.optInt("mealBreakMinutes", 60).coerceIn(15, 180),
            cycleResetDay = settingsObj.optInt("cycleResetDay", 10).coerceIn(1, 28),
            overtimeMode = OvertimeMode.fromRaw(settingsObj.optString("overtimeMode")).name,
            requireBiometrics = settingsObj.optBoolean("requireBiometrics", false),
            themeMode = ThemeMode.fromRaw(settingsObj.optString("themeMode")).name,
            remindersEnabled = settingsObj.optBoolean("remindersEnabled", true),
            reminderEntryMinute = settingsObj.optInt("reminderEntryMinute", 480).coerceIn(0, 1439),
            reminderBreakStartMinute = settingsObj.optInt("reminderBreakStartMinute", 720).coerceIn(0, 1439),
            reminderBreakEndMinute = settingsObj.optInt("reminderBreakEndMinute", 780).coerceIn(0, 1439),
            reminderExitMinute = settingsObj.optInt("reminderExitMinute", 1020).coerceIn(0, 1439),
            scheduledShiftEnabled = settingsObj.optBoolean("scheduledShiftEnabled", false),
            scheduledStartMinute = settingsObj.optInt("scheduledStartMinute", 480).coerceIn(0, 1439),
            scheduledEndMinute = settingsObj.optInt("scheduledEndMinute", 1020).coerceIn(0, 1439),
            onboardingCompleted = settingsObj.optBoolean("onboardingCompleted", true)
        )

        val punchArray = root.optJSONArray("punches") ?: JSONArray()
        val punches = mutableListOf<TimePunch>()
        for (i in 0 until punchArray.length()) {
            val obj = punchArray.optJSONObject(i) ?: continue
            val epoch = obj.optLong("epochMillis", 0L)
            if (epoch <= 0L) continue
            val dateKey = obj.optString("dateKey", "").ifBlank {
                com.example.domain.LocalYmd.fromEpochMillis(epoch).toDateKey()
            }
            val id = obj.optString("id", "").ifBlank { UUID.randomUUID().toString() }
            val lat = if (obj.isNull("latitude")) null else obj.optDouble("latitude").takeIf { !it.isNaN() }
            val lng = if (obj.isNull("longitude")) null else obj.optDouble("longitude").takeIf { !it.isNaN() }
            val note = if (obj.isNull("note")) null else obj.optString("note").takeIf { it.isNotBlank() }?.take(200)
            punches.add(
                TimePunch(
                    id = id,
                    epochMillis = epoch,
                    dateKey = dateKey,
                    punchType = PunchType.fromRaw(obj.optString("punchType")).name,
                    latitude = lat,
                    longitude = lng,
                    addressLabel = obj.optString("addressLabel", "").take(180),
                    biometricVerified = obj.optBoolean("biometricVerified", false),
                    manualEntry = obj.optBoolean("manualEntry", false),
                    note = note
                )
            )
        }

        val exportedAt = root.optLong("exportedAtMillis", System.currentTimeMillis())
        return LocalBackupPayload(
            settings = settings,
            punches = punches,
            exportedAtMillis = exportedAt
        )
    }
}
